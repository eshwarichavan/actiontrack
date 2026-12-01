package com.actiontrack.cli;

import com.actiontrack.dedupe.StatusRules;
import com.actiontrack.model.IngestReport;
import com.actiontrack.model.Item;
import com.actiontrack.model.Mention;
import com.actiontrack.model.Records.Warning;
import com.actiontrack.store.JsonStore;
import java.io.PrintWriter;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Text and JSON rendering for the CLI (spec §2.1, §2.2, §12; FR-11, FR-22). */
final class Render {
    private static final int MAX_WARNINGS = 20;
    private static final int TASK_WIDTH = 48;

    private Render() { }

    static void report(PrintWriter out, IngestReport r, boolean quiet, boolean verbose) {
        if (quiet) {
            out.printf("Ingested %s: %d notes, %d skipped, %d ignored, %d items (%d created), %d warnings%n",
                    r.folder, r.notesIngested, r.skipped.size(), r.ignored.size(), r.itemsTotal, r.itemsCreated, r.warnings.size());
            return;
        }
        out.printf("Ingested %s (%d files)%n", r.folder, r.filesScanned);
        out.printf("  notes ingested : %d%n", r.notesIngested);
        out.printf("  notes skipped  : %d%n", r.skipped.size());
        for (IngestReport.FileIssue f : r.skipped) {
            out.printf("    - %-34s %s%s%n", f.file(), f.reason(), f.detail() == null ? "" : " (\"" + f.detail() + "\")");
        }
        out.printf("  files ignored  : %d%n", r.ignored.size());
        for (IngestReport.FileIssue f : r.ignored) {
            out.printf("    - %-34s %s%n", f.file(), f.reason());
        }
        out.printf("  items          : %d total, %d created, %d merged into existing, %d status changes%n",
                r.itemsTotal, r.itemsCreated, r.itemsMerged, r.statusChanges);
        out.printf("  warnings       : %d%n", r.warnings.size());
        int shown = 0;
        for (Warning w : r.warnings) {
            if (!verbose && shown == MAX_WARNINGS) {
                out.printf("    ... and %d more (use -v)%n", r.warnings.size() - MAX_WARNINGS);
                break;
            }
            String where = w.file() + (w.line() == null ? "" : ":" + w.line());
            out.printf("    - %-34s %s%n", where, w.message());
            shown++;
        }
    }

    static void list(PrintWriter out, List<Item> items, LocalDate today) {
        if (items.isEmpty()) {
            out.println("No matching items.");
            return;
        }
        out.printf("%-8s %-8s %-11s %-24s %-" + TASK_WIDTH + "s %s%n", "ID", "STATUS", "DUE", "OWNER", "TASK", "SOURCE");
        int overdue = 0;
        for (Item i : items) {
            String st = StatusRules.effectiveStatus(i, today);
            if (Item.OVERDUE.equals(st)) {
                overdue++;
            }
            out.printf("%-8s %-8s %-11s %-24s %-" + TASK_WIDTH + "s %s%n", i.id, Item.OVERDUE.equals(st) ? "OVERDUE" : st,
                    i.due == null ? "-" : i.due, cut(owner(i), 24), cut(i.task, TASK_WIDTH), source(i));
        }
        out.printf("%d items (%d overdue)%n", items.size(), overdue);
    }

    static void listJson(PrintWriter out, List<Item> items, LocalDate today) {
        List<Map<String, Object>> rows = new ArrayList<>();
        int overdue = 0;
        for (Item i : items) {
            String st = StatusRules.effectiveStatus(i, today);
            if (Item.OVERDUE.equals(st)) {
                overdue++;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", i.id);
            m.put("status", st);
            m.put("stored_status", StatusRules.storedStatus(i));
            m.put("owners", i.owners);
            m.put("owner_state", i.ownerState);
            m.put("owner_raw", i.ownerRaw);
            m.put("owner_candidates", i.ownerCandidates);
            m.put("task", i.task);
            m.put("due", i.due);
            m.put("due_raw", i.dueRaw);
            m.put("due_note", i.dueNote);
            Mention first = i.mentions.isEmpty() ? null : i.mentions.get(0);
            if (first != null) {
                Map<String, Object> src = new LinkedHashMap<>();
                src.put("file", first.file);
                src.put("line", first.line);
                src.put("meeting_date", first.meetingDate);
                m.put("source", src);
            }
            m.put("mention_count", i.mentions.size());
            rows.add(m);
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("today", today.toString());
        root.put("count", items.size());
        root.put("overdue_count", overdue);
        root.put("items", rows);
        out.print(JsonStore.toJson(root));
    }

    static String owner(Item i) {
        if (Item.UNOWNED.equals(i.ownerState)) {
            return "(unowned)" + (i.ownerRaw == null ? "" : " [" + i.ownerRaw + "]");
        }
        if (Item.AMBIGUOUS.equals(i.ownerState)) {
            List<String> surnames = new ArrayList<>();
            for (String c : i.ownerCandidates) {
                String[] p = c.split("\\s+");
                surnames.add(p[p.length - 1]);
            }
            return i.ownerRaw + "? (" + String.join("|", surnames) + ")";
        }
        if (Item.UNKNOWN.equals(i.ownerState)) {
            return i.ownerRaw + "?";
        }
        return String.join(" & ", i.owners);
    }

    private static String source(Item i) {
        if (i.mentions.isEmpty()) {
            return "(orphaned)";
        }
        String s = i.mentions.get(0).file;
        return i.mentions.size() > 1 ? s + " (+" + (i.mentions.size() - 1) + ")" : s;
    }

    private static String cut(String s, int w) {
        if (s == null) {
            return "";
        }
        return s.length() <= w ? s : s.substring(0, w - 1) + "…";
    }
}
