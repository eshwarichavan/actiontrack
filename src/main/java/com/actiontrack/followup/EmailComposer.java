package com.actiontrack.followup;

import com.actiontrack.dedupe.StatusRules;
import com.actiontrack.model.Item;
import com.actiontrack.model.Mention;
import com.actiontrack.model.Records.Draft;
import com.actiontrack.owners.PeopleDirectory;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Composes one plain-text follow-up email per owner (spec §13.4; FR-32, BR-20). */
public final class EmailComposer {
    private static final DateTimeFormatter LONG = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);
    private static final Comparator<Item> BY_DUE = Comparator.comparing((Item i) -> i.due == null ? "9999-99-99" : i.due)
            .thenComparing(i -> i.id);

    private EmailComposer() { }

    public static Draft compose(String owner, String to, List<Item> items, LocalDate today) {
        List<Item> overdue = new ArrayList<>();
        List<Item> open = new ArrayList<>();
        for (Item i : items) {
            (Item.OVERDUE.equals(StatusRules.effectiveStatus(i, today)) ? overdue : open).add(i);
        }
        overdue.sort(BY_DUE);
        open.sort(BY_DUE);
        int n = items.size();
        String subject = "Follow-up: " + n + " open action item" + (n == 1 ? "" : "s")
                + (overdue.isEmpty() ? "" : " (" + overdue.size() + " overdue)");
        StringBuilder body = new StringBuilder();
        body.append("Hi ").append(PeopleDirectory.first(owner)).append(",\n\n");
        body.append("Here is a quick follow-up on your action items from recent meetings.\n");
        int k = 1;
        List<String> ids = new ArrayList<>();
        if (!overdue.isEmpty()) {
            body.append("\nOVERDUE\n");
            for (Item i : overdue) {
                body.append(line(k++, i, owner, true));
                ids.add(i.id);
            }
        }
        if (!open.isEmpty()) {
            body.append("\nOPEN\n");
            for (Item i : open) {
                body.append(line(k++, i, owner, false));
                ids.add(i.id);
            }
        }
        body.append("\nCould you reply with an update, or let me know if anything is already done?\n\nThanks\n");
        return new Draft(owner, clean(to), clean(subject), body.toString(), ids, overdue.size());
    }

    private static String line(int k, Item i, String owner, boolean overdue) {
        String due = i.due == null ? "no due date"
                : (overdue ? "was due " : "due ") + LocalDate.parse(i.due).format(LONG);
        Mention src = i.mentions.isEmpty() ? null : i.mentions.get(i.mentions.size() - 1);
        String source = src == null ? "" : " (" + src.meetingTitle + ", " + LocalDate.parse(src.meetingDate).format(SHORT) + ")";
        List<String> others = new ArrayList<>(i.owners);
        others.remove(owner);
        String with = others.isEmpty() ? "" : " (with " + String.join(", ", others) + ")";
        return "  " + k + ". " + i.task + " — " + due + source + with + "\n";
    }

    /** Header-injection guard (spec §14). */
    static String clean(String s) {
        return s == null ? null : s.replaceAll("[\\r\\n]+", " ").trim();
    }
}
