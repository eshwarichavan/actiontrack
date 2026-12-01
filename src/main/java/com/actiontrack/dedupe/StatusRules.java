package com.actiontrack.dedupe;

import com.actiontrack.model.Item;
import com.actiontrack.model.Mention;
import java.time.LocalDate;

/** Stored and effective status (spec §9; BR-05, BR-16, BR-17, BR-18, D-04). Overdue is never stored. */
public final class StatusRules {
    private StatusRules() { }

    /** Manual done wins unless a newer open mention is dated after it (D-04). */
    public static String storedStatus(Item item) {
        if (item.manualDoneOn != null) {
            String latestOpen = null;
            for (Mention m : item.mentions) {
                if (!m.checked && (latestOpen == null || m.meetingDate.compareTo(latestOpen) > 0)) {
                    latestOpen = m.meetingDate;
                }
            }
            if (latestOpen == null || latestOpen.compareTo(item.manualDoneOn) <= 0) {
                return Item.DONE;
            }
        }
        return item.notesStatus == null ? Item.OPEN : item.notesStatus;
    }

    /** done | overdue (open and due strictly before today) | open (BR-17, BR-18). */
    public static String effectiveStatus(Item item, LocalDate today) {
        if (Item.DONE.equals(storedStatus(item))) {
            return Item.DONE;
        }
        if (item.due != null && LocalDate.parse(item.due).isBefore(today)) {
            return Item.OVERDUE;
        }
        return Item.OPEN;
    }

    /** --status filter: open includes overdue (FR-19). */
    public static boolean matches(String filter, String effective) {
        if (filter == null) {
            return true;
        }
        if (filter.equals(Item.OPEN)) {
            return !effective.equals(Item.DONE);
        }
        return filter.equals(effective);
    }
}
