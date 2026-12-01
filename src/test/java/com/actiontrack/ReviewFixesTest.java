package com.actiontrack;

import static com.actiontrack.TestSupport.cli;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.actiontrack.TestSupport.Run;
import com.actiontrack.dates.DueDateResolver;
import com.actiontrack.error.ActionTrackException;
import com.actiontrack.error.DraftFailedException;
import com.actiontrack.model.Mention;
import com.actiontrack.dedupe.Normalizer;
import com.actiontrack.service.ActionTrackService;
import com.actiontrack.store.JsonStore;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Regression tests for the code-review findings (docs/code-review.md, spec TD-13..TD-16). */
class ReviewFixesTest {
    @TempDir
    Path tmp;

    private Path note(String folder, String name, String content) throws Exception {
        Path dir = tmp.resolve(folder);
        Files.createDirectories(dir);
        return Files.writeString(dir.resolve(name), content);
    }

    private JsonNode items() throws Exception {
        Run r = cli(tmp, "list", "--json");
        assertEquals(0, r.code(), r.err());
        return JsonStore.MAPPER.readTree(r.out()).get("items");
    }

    @Test
    void h1_manualDoneSurvivesOwnerReResolution() throws Exception {
        note("n", "1.md", "# Meeting: B\nDate: 2026-09-23\n\n## Action items\n- [ ] Sam to rotate the staging credentials\n");
        cli(tmp, "ingest", tmp.resolve("n").toString());
        String id = items().get(0).get("id").asText();
        assertEquals(0, cli(tmp, "done", id).code());

        note("n", "2.md", "# Meeting: C\nDate: 2026-09-24\nAttendees: Sam Smith\n\nNo actions.\n");
        Run again = cli(tmp, "ingest", tmp.resolve("n").toString());
        assertEquals(0, again.code(), again.err());

        JsonNode all = items();
        assertEquals(1, all.size(), "no orphaned duplicate");
        assertEquals(id, all.get(0).get("id").asText(), "ID kept");
        assertEquals("done", all.get(0).get("status").asText(), "manual done kept");
        assertEquals("Sam Smith", all.get(0).get("owners").get(0).asText());
    }

    @Test
    void h2_laterDateLineDoesNotOverrideHeader() throws Exception {
        note("n", "a.md", "# Meeting: A\nDate: 2026-10-01\nAttendees: Sam Okafor\n"
                + "- [ ] Sam to ship the build by Friday please\nDate: 2025-01-01 was the old plan\n");
        Run r = cli(tmp, "ingest", tmp.resolve("n").toString());
        assertTrue(r.out().contains("notes ingested : 1"), r.out());
        JsonNode item = items().get(0);
        assertEquals("2026-10-02", item.get("due").asText()); // M-1 as well: "by Friday please"
        assertEquals("ship the build please", item.get("task").asText());
    }

    @Test
    void h3_failedDraftPrintsComposedEmailAndExits1() throws Exception {
        Path notes = TestSupport.copyNotes(tmp);
        cli(tmp, "ingest", notes.toString());
        Files.writeString(tmp.resolve("people.json"), "{\"people\":[{\"name\":\"Karan Joshi\",\"email\":\"k@example.com\"}]}");
        Files.writeString(tmp.resolve("outbox"), "a file where the outbox folder should be");
        Run r = cli(tmp, "followup", "Karan Joshi");
        assertEquals(1, r.code());
        assertTrue(r.out().contains("Subject: Follow-up: 9 open action items (5 overdue)"), r.out());
        assertTrue(r.err().contains("Draft was NOT created"), r.err());
    }

    @Test
    void h3_serviceWrapsSenderFailureWithDraft() throws Exception {
        Path notes = TestSupport.copyNotes(tmp);
        cli(tmp, "ingest", notes.toString());
        ActionTrackService svc = new ActionTrackService(new ActionTrackService.Config(
                tmp.resolve("store.json"), tmp.resolve("people.json"), LocalDate.parse(TestSupport.TODAY)));
        DraftFailedException e = assertThrows(DraftFailedException.class, () -> svc.followup("Karan Joshi", "k@example.com",
                d -> { throw ActionTrackException.connector("auth failed"); }));
        assertNotNull(e.draft());
        assertEquals(5, e.draft().overdueCount());
    }

    @Test
    void m1_trailingWordsAfterDueDate() {
        DueDateResolver.Result r = DueDateResolver.extract("ship it by Friday (tentative)", LocalDate.parse("2026-10-01"));
        assertEquals(LocalDate.parse("2026-10-02"), r.due());
        assertEquals("ship it (tentative)", r.task());
        assertEquals(null, DueDateResolver.extract("follow up on the demo", LocalDate.parse("2026-10-01")).due());
    }

    @Test
    void m2_outboxNeverOverwrites() throws Exception {
        Path notes = TestSupport.copyNotes(tmp);
        cli(tmp, "ingest", notes.toString());
        Files.writeString(tmp.resolve("people.json"), "{\"people\":[{\"name\":\"Karan Joshi\",\"email\":\"k@example.com\"}]}");
        assertEquals(0, cli(tmp, "followup", "Karan Joshi").code());
        assertEquals(0, cli(tmp, "followup", "Karan Joshi").code());
        assertTrue(Files.exists(tmp.resolve("outbox/20261015-karan-joshi.json")));
        assertTrue(Files.exists(tmp.resolve("outbox/20261015-karan-joshi-2.json")));
    }

    @Test
    void m3_saveLeavesNoTempFiles() throws Exception {
        Path notes = TestSupport.copyNotes(tmp);
        cli(tmp, "ingest", notes.toString());
        try (Stream<Path> s = Files.list(tmp)) {
            assertFalse(s.anyMatch(p -> p.getFileName().toString().endsWith(".tmp")));
        }
    }

    @Test
    void m4_ambiguousKeyKeepsResolvedCoOwner() {
        Mention a = ambiguous("Anita Desai");
        Mention b = ambiguous("Sam Okafor");
        assertFalse(Normalizer.key(a).equals(Normalizer.key(b)));
    }

    private static Mention ambiguous(String coOwner) {
        Mention m = new Mention();
        m.ownerState = "ambiguous";
        m.owners = new java.util.ArrayList<>(List.of(coOwner));
        m.ownerCandidates = new java.util.ArrayList<>(List.of("Priya Nair", "Priya Shah"));
        m.task = "sync";
        return m;
    }

    @Test
    void m5_inlineCodeCommentDoesNotSwallowItemsAndUnclosedIsWarned() throws Exception {
        note("n", "a.md", "# Meeting: A\nDate: 2026-10-01\nAttendees: Sam Okafor\n\n"
                + "Use `<!--` for comments.\n- [ ] Sam to send x\n<!-- never closed\n- [ ] Sam to send y\n");
        Run r = cli(tmp, "-v", "ingest", tmp.resolve("n").toString());
        assertEquals(1, items().size());
        assertTrue(r.out().contains("unclosed <!-- comment"), r.out());
    }

    @Test
    void l11_fileIsNotAFolder() throws Exception {
        Path f = note("n", "a.md", "x");
        Run r = cli(tmp, "ingest", f.toString());
        assertEquals(2, r.code());
        assertTrue(r.err().contains("not a folder"), r.err());
    }
}
