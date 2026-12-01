package com.actiontrack.service;

import com.actiontrack.dates.DueDateResolver;
import com.actiontrack.dedupe.Merger;
import com.actiontrack.dedupe.StatusRules;
import com.actiontrack.error.ActionTrackException;
import com.actiontrack.error.DraftFailedException;
import com.actiontrack.error.MalformedNoteException;
import com.actiontrack.followup.DraftSender;
import com.actiontrack.followup.EmailComposer;
import com.actiontrack.model.IngestReport;
import com.actiontrack.model.Item;
import com.actiontrack.model.Mention;
import com.actiontrack.model.Records.Draft;
import com.actiontrack.model.Records.DraftResult;
import com.actiontrack.model.Records.Note;
import com.actiontrack.model.Records.RawItem;
import com.actiontrack.model.Records.Warning;
import com.actiontrack.model.StoreData;
import com.actiontrack.owners.OwnerParser;
import com.actiontrack.owners.PeopleDirectory;
import com.actiontrack.parser.NoteParser;
import com.actiontrack.parser.NoteReader;
import com.actiontrack.store.JsonStore;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Use-cases shared by the CLI (and later the API): ingest, list, done, followup (spec §2). */
public final class ActionTrackService {
    private static final String EMAIL = "^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$";

    /** Paths and the injected "today" (FR-40, FR-41). */
    public record Config(Path store, Path people, LocalDate today) { }

    public record DoneResult(Item item, boolean alreadyDone) { }

    public record FollowupResult(String owner, Draft draft, DraftResult result) {
        public boolean nothingToDo() { return draft == null; }
    }

    private final Config cfg;
    private final JsonStore store;

    public ActionTrackService(Config cfg) {
        this.cfg = cfg;
        this.store = new JsonStore(cfg.store());
    }

    // ---------------------------------------------------------------- ingest (FR-01..FR-16)

    public IngestReport ingest(Path folder) {
        if (!Files.exists(folder)) {
            throw ActionTrackException.usage("folder not found: " + folder);
        }
        if (!Files.isDirectory(folder)) {
            throw ActionTrackException.usage("not a folder: " + folder);
        }
        List<Path> files;
        try (Stream<Path> s = Files.list(folder)) {
            files = s.sorted(Comparator.comparing(p -> p.getFileName().toString())).collect(Collectors.toList());
        } catch (IOException e) {
            throw ActionTrackException.runtime("IO_ERROR", "cannot read folder " + folder + ": " + e.getMessage());
        }
        IngestReport report = new IngestReport();
        report.folder = folder.toString();
        List<Note> notes = new ArrayList<>();
        for (Path f : files) {
            if (Files.isDirectory(f, LinkOption.NOFOLLOW_LINKS)) {
                continue; // D-10: not recursive
            }
            String name = f.getFileName().toString();
            report.filesScanned++;
            if (!Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS)) { // review L-12: never follow links out of the folder
                report.ignored.add(new IngestReport.FileIssue(name, "not a regular file", null));
                continue;
            }
            if (!NoteReader.isMarkdown(f)) {
                report.ignored.add(new IngestReport.FileIssue(name, "not a .md file", null));
                continue;
            }
            try {
                notes.add(NoteParser.parse(name, NoteReader.readText(f)));
            } catch (MalformedNoteException e) {
                report.skipped.add(new IngestReport.FileIssue(name, e.reason(), e.detail()));
            } catch (RuntimeException e) { // TD-08: never let one file abort the run
                report.skipped.add(new IngestReport.FileIssue(name, "internal parse error: " + e.getClass().getSimpleName(), null));
            }
        }

        StoreData data = store.load();
        TreeSet<String> people = new TreeSet<>(data.people);
        notes.forEach(n -> people.addAll(n.attendees()));
        PeopleDirectory dir = new PeopleDirectory(people);
        notes.sort(Comparator.comparing(Note::date).thenComparing(Note::file));

        Map<String, String> before = new HashMap<>();
        data.items.values().forEach(i -> before.put(i.id, StatusRules.storedStatus(i)));
        Merger merger = new Merger(data.items);
        Set<String> processed = new HashSet<>();
        notes.forEach(n -> processed.add(n.file()));
        merger.dropMentionsFrom(processed);

        for (Note note : notes) {
            report.notesIngested++;
            report.warnings.addAll(note.warnings());
            for (RawItem raw : note.items()) {
                try {
                    merger.add(toMention(note, raw, dir, report.warnings));
                } catch (RuntimeException e) {
                    report.warnings.add(new Warning(note.file(), raw.line(), "line_parse_error",
                            "could not parse action item: " + e.getClass().getSimpleName()));
                }
            }
        }
        merger.reconcile();
        merger.deriveAll();
        for (Map.Entry<String, String> e : before.entrySet()) {
            Item i = data.items.get(e.getKey());
            if (i != null && !e.getValue().equals(StatusRules.storedStatus(i))) {
                report.statusChanges++;
            }
        }
        report.itemsCreated = merger.created();
        report.itemsMerged = merger.merged();
        report.itemsRekeyed = merger.rekeyed();
        report.itemsTotal = data.items.size();
        data.people = new ArrayList<>(people);
        data.updatedAt = cfg.today().toString();
        store.save(data);
        return report;
    }

    static Mention toMention(Note note, RawItem raw, PeopleDirectory dir, List<Warning> warnings) {
        OwnerParser.Parsed p = OwnerParser.parse(raw.text());
        Mention m = new Mention();
        m.file = note.file();
        m.line = raw.line();
        m.meetingDate = note.date().toString();
        m.meetingTitle = note.title();
        m.rawText = raw.text();
        m.checked = raw.checked();
        m.ownerRaw = p.rawOwner();
        m.collaborators = new ArrayList<>(p.collaborators());
        if (p.unowned()) {
            m.ownerState = Item.UNOWNED;
            warnings.add(new Warning(note.file(), raw.line(), "unowned_item",
                    "unowned item" + (p.placeholder() == null ? "" : " (" + p.placeholder() + ")")));
        } else {
            boolean ambiguous = false;
            boolean unknown = false;
            for (OwnerParser.Token t : p.tokens()) {
                PeopleDirectory.TokenResult r = dir.resolve(t, note.attendees());
                switch (r.state()) {
                    case Item.RESOLVED:
                        if (!m.owners.contains(r.name())) {
                            m.owners.add(r.name());
                        }
                        if (r.warning() != null) {
                            warnings.add(new Warning(note.file(), raw.line(), r.warning(),
                                    "owner \"" + t.raw() + "\" resolved to " + r.name() + " (not in attendee list)"));
                        }
                        break;
                    case Item.AMBIGUOUS:
                        ambiguous = true;
                        r.candidates().stream().filter(c -> !m.ownerCandidates.contains(c)).forEach(m.ownerCandidates::add);
                        warnings.add(new Warning(note.file(), raw.line(), "ambiguous_owner",
                                "ambiguous owner \"" + t.raw() + "\" (" + String.join(", ", r.candidates()) + ")"));
                        break;
                    default:
                        unknown = true;
                        warnings.add(new Warning(note.file(), raw.line(), "unknown_owner", "unknown owner \"" + t.raw() + "\""));
                }
            }
            m.ownerState = ambiguous ? Item.AMBIGUOUS : unknown ? Item.UNKNOWN : Item.RESOLVED;
        }
        DueDateResolver.Result d = DueDateResolver.extract(p.remainder(), note.date());
        m.task = d.task().isBlank() ? p.remainder() : d.task();
        m.due = d.due() == null ? null : d.due().toString();
        m.dueRaw = d.dueRaw();
        m.dueNote = d.dueNote();
        if (d.unresolved()) {
            warnings.add(new Warning(note.file(), raw.line(), "unresolved_due", "unresolved due phrase \"" + d.dueRaw() + "\""));
        }
        return m;
    }

    // ---------------------------------------------------------------- list (FR-17..FR-25)

    public List<Item> list(String owner, String status, LocalDate dueBefore) {
        StoreData data = store.load();
        String person = owner == null ? null : new PeopleDirectory(data.people).lookup(owner);
        List<Item> out = new ArrayList<>();
        for (Item i : data.items.values()) {
            if (person != null && !(i.owners.contains(person) // review M-4: resolved co-owners of ambiguous items match
                    && (Item.RESOLVED.equals(i.ownerState) || Item.AMBIGUOUS.equals(i.ownerState)))) {
                continue;
            }
            if (!StatusRules.matches(status, StatusRules.effectiveStatus(i, cfg.today()))) {
                continue;
            }
            if (dueBefore != null && (i.due == null || !LocalDate.parse(i.due).isBefore(dueBefore))) {
                continue;
            }
            out.add(i);
        }
        out.sort(Comparator.comparing((Item i) -> i.due == null ? "9999-99-99" : i.due)
                .thenComparing(i -> String.join(" & ", i.owners).toLowerCase(Locale.ROOT))
                .thenComparing(i -> i.id));
        return out;
    }

    // ---------------------------------------------------------------- done (FR-26..FR-29)

    public DoneResult markDone(String rawId) {
        String q = rawId.trim().toLowerCase(Locale.ROOT);
        if (q.length() < 4) {
            throw ActionTrackException.usage("id must be at least 4 characters (got \"" + rawId + "\")");
        }
        StoreData data = store.load();
        Item item = data.items.get(q);
        if (item == null) {
            List<Item> matches = data.items.values().stream().filter(i -> i.id.startsWith(q)).collect(Collectors.toList());
            if (matches.isEmpty()) {
                throw ActionTrackException.notFound("ITEM_NOT_FOUND", "no item with id " + rawId);
            }
            if (matches.size() > 1) {
                throw ActionTrackException.usage("id " + rawId + " matches several items: "
                        + matches.stream().map(i -> i.id).collect(Collectors.joining(", ")));
            }
            item = matches.get(0);
        }
        if (Item.DONE.equals(StatusRules.storedStatus(item))) {
            return new DoneResult(item, true);
        }
        item.manualDoneOn = cfg.today().toString();
        store.save(data);
        return new DoneResult(item, false);
    }

    // ---------------------------------------------------------------- followup (FR-30..FR-38)

    public FollowupResult followup(String owner, String to, DraftSender sender) {
        if (to != null && (to.length() > 254 || to.contains("\n") || to.contains("\r") || !to.matches(EMAIL))) {
            throw ActionTrackException.usage("--to must be a valid email address (got \"" + to.replaceAll("[\\r\\n]", " ") + "\")");
        }
        StoreData data = store.load();
        String person = new PeopleDirectory(data.people).lookup(owner);
        List<Item> mine = new ArrayList<>();
        for (Item i : data.items.values()) {
            if (Item.RESOLVED.equals(i.ownerState) && i.owners.contains(person) && !i.orphaned
                    && !Item.DONE.equals(StatusRules.effectiveStatus(i, cfg.today()))) {
                mine.add(i);
            }
        }
        if (mine.isEmpty()) {
            return new FollowupResult(person, null, null);
        }
        String recipient = to != null ? to : emails().get(person);
        if (recipient == null) {
            throw ActionTrackException.notFound("NO_EMAIL_FOR_OWNER",
                    "no email address for " + person + ". Add it to people.json or pass --to.");
        }
        Draft draft = EmailComposer.compose(person, recipient, mine, cfg.today());
        try {
            return new FollowupResult(person, draft, sender.createDraft(draft));
        } catch (ActionTrackException e) {
            throw new DraftFailedException(e, draft);
        }
    }

    /** Records a Gmail draft id created from an outbox file (TD-02). Returns the number of items updated. */
    public int confirm(Path outboxFile, String draftId) {
        if (!Files.isRegularFile(outboxFile)) {
            throw ActionTrackException.notFound("OUTBOX_NOT_FOUND", "no outbox file " + outboxFile);
        }
        JsonNode root;
        try {
            root = JsonStore.MAPPER.readTree(Files.readString(outboxFile, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw ActionTrackException.runtime("OUTBOX_INVALID", "outbox file is invalid: " + outboxFile);
        }
        StoreData data = store.load();
        int n = 0;
        for (JsonNode id : root.path("item_ids")) {
            Item i = data.items.get(id.asText());
            if (i != null) {
                Item.DraftRef ref = new Item.DraftRef();
                ref.ref = draftId;
                ref.createdOn = cfg.today().toString();
                i.drafts.add(ref);
                n++;
            }
        }
        store.save(data);
        return n;
    }

    public Path outboxDir() {
        Path parent = cfg.store().toAbsolutePath().getParent();
        return (parent == null ? Path.of(".actiontrack") : parent).resolve("outbox");
    }

    /** people.json: {"people":[{"name":..,"email":..}]} (spec §3.2). Invalid file is exit 1 (G-03). */
    Map<String, String> emails() {
        Map<String, String> out = new HashMap<>();
        if (!Files.exists(cfg.people())) {
            return out;
        }
        try {
            JsonNode root = JsonStore.MAPPER.readTree(Files.readString(cfg.people(), StandardCharsets.UTF_8));
            for (JsonNode p : root.path("people")) {
                if (p.hasNonNull("name") && p.hasNonNull("email")) {
                    out.put(p.get("name").asText().trim(), p.get("email").asText().trim());
                }
            }
        } catch (IOException e) {
            throw ActionTrackException.runtime("PEOPLE_INVALID", cfg.people() + " is invalid: " + String.valueOf(e.getMessage()).split("\n")[0]);
        }
        return out;
    }
}
