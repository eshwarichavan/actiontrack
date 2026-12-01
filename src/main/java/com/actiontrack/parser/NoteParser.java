package com.actiontrack.parser;

import com.actiontrack.dates.MeetingDates;
import com.actiontrack.error.MalformedNoteException;
import com.actiontrack.model.Records.Note;
import com.actiontrack.model.Records.RawItem;
import com.actiontrack.model.Records.Warning;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Header / front matter, body state machine and checkbox extraction (spec §3.1, §4.2, §4.3, §5.1). */
public final class NoteParser {
    static final Pattern CHECKBOX = Pattern.compile("^\\s*[-*+]\\s+\\[([ xX])\\]\\s*(.*?)\\s*$");
    private static final Pattern FENCE = Pattern.compile("^\\s*(```|~~~)");
    private static final Pattern HEADER_KV = Pattern.compile("^(?i)(date|attendees)\\s*:\\s*(.*)$");
    private static final Pattern ACTION_LINE = Pattern.compile("^(?i)\\s*ACTION:\\s*.*$");
    private static final Pattern TABLE_SEP = Pattern.compile("^\\s*\\|?[\\s:|-]+\\|?\\s*$");
    private static final int HEADER_SCAN_LIMIT = 15;

    private NoteParser() { }

    /** Parses a decoded note. Throws MalformedNoteException for header problems (FR-09). */
    public static Note parse(String file, String text) {
        String[] lines = text.split("\n", -1);
        List<Warning> warnings = new ArrayList<>();
        String title = null;
        String dateRaw = null;
        String attendeesRaw = null;
        boolean header = false;
        int bodyStart;

        if (lines.length > 0 && lines[0].trim().equals("---")) {
            int end = -1;
            for (int i = 1; i < lines.length; i++) {
                if (lines[i].trim().equals("---")) {
                    end = i;
                    break;
                }
            }
            if (end < 0) {
                throw new MalformedNoteException(MalformedNoteException.NO_HEADER, null);
            }
            header = true;
            for (int i = 1; i < end; i++) {
                String[] kv = lines[i].split(":", 2);
                if (kv.length < 2) {
                    continue;
                }
                String key = kv[0].trim().toLowerCase(Locale.ROOT);
                String value = kv[1].trim();
                switch (key) {
                    case "title": title = value; break;
                    case "date": dateRaw = value; break;
                    case "attendees": attendeesRaw = value; break;
                    default: break;
                }
            }
            bodyStart = end + 1;
        } else {
            int nonBlank = 0;
            int last = -1;
            for (int i = 0; i < lines.length; i++) {
                String l = lines[i];
                if (l.isBlank()) {
                    continue;
                }
                if (l.startsWith("## ")) {
                    break;
                }
                if (++nonBlank > HEADER_SCAN_LIMIT) {
                    break;
                }
                Matcher kv = HEADER_KV.matcher(l.trim());
                if (l.startsWith("# ")) {
                    if (title == null) { // TD-14: first occurrence only
                        title = l.substring(2).trim().replaceFirst("(?i)^meeting:\\s*", "");
                    }
                    header = true;
                    last = i;
                } else if (kv.matches()) {
                    if (kv.group(1).equalsIgnoreCase("date")) {
                        if (dateRaw == null) {
                            dateRaw = kv.group(2).trim();
                        }
                    } else if (attendeesRaw == null) {
                        attendeesRaw = kv.group(2).trim();
                    }
                    header = true;
                    last = i;
                } else if (header) {
                    break; // TD-14: the header block ends at the first other non-blank line
                }
            }
            if (!header) {
                throw new MalformedNoteException(MalformedNoteException.NO_HEADER, null);
            }
            bodyStart = last + 1;
        }

        if (dateRaw == null || dateRaw.isBlank()) {
            throw new MalformedNoteException(MalformedNoteException.BAD_DATE, null);
        }
        final String rawDate = dateRaw;
        MeetingDates.Parsed date = MeetingDates.parse(rawDate)
                .orElseThrow(() -> new MalformedNoteException(MalformedNoteException.BAD_DATE, rawDate));
        if (date.weekdayMismatch()) {
            warnings.add(new Warning(file, null, "weekday_mismatch", "meeting weekday does not match date \"" + dateRaw + "\""));
        }
        List<String> attendees = attendees(attendeesRaw);
        if (attendees.isEmpty()) {
            warnings.add(new Warning(file, null, "no_attendees", "no attendee list"));
        }
        if (title == null || title.isBlank()) {
            title = file.replaceFirst("(?i)\\.md$", "");
        }
        List<RawItem> items = extractItems(file, lines, bodyStart, warnings);
        return new Note(file, title, date.date(), attendees, items, warnings);
    }

    /** Body state machine: skips fences, HTML comments, quotes, tables; warns on ACTION: and table rows. */
    static List<RawItem> extractItems(String file, String[] lines, int start, List<Warning> warnings) {
        List<RawItem> items = new ArrayList<>();
        boolean inFence = false;
        boolean inComment = false;
        boolean prevTable = false;
        for (int i = start; i < lines.length; i++) {
            String line = lines[i];
            int lineNo = i + 1;
            if (inFence) {
                if (FENCE.matcher(line).find()) {
                    inFence = false;
                }
                continue;
            }
            if (inComment) {
                int close = line.indexOf("-->");
                if (close < 0) {
                    continue;
                }
                inComment = false;
                line = line.substring(close + 3);
                if (line.isBlank()) {
                    continue;
                }
            }
            if (FENCE.matcher(line).find()) {
                inFence = true;
                continue;
            }
            int open = commentStart(line, 0);
            while (open >= 0) {
                int close = line.indexOf("-->", open + 4);
                if (close < 0) {
                    inComment = true;
                    line = line.substring(0, open);
                    break;
                }
                line = line.substring(0, open) + line.substring(close + 3);
                open = commentStart(line, 0);
            }
            String trimmed = line.trim();
            if (trimmed.startsWith(">")) {
                prevTable = false;
                continue;
            }
            if (trimmed.startsWith("|")) {
                if (prevTable && !TABLE_SEP.matcher(trimmed).matches()) {
                    warnings.add(new Warning(file, lineNo, "possible_action_not_imported", "possible action in table row not imported"));
                }
                prevTable = true;
                continue;
            }
            prevTable = false;
            if (ACTION_LINE.matcher(line).matches()) {
                warnings.add(new Warning(file, lineNo, "possible_action_not_imported", "possible action in ACTION: line not imported"));
                continue;
            }
            Matcher m = CHECKBOX.matcher(line);
            if (m.matches()) {
                String text = m.group(2).trim();
                if (text.isEmpty()) {
                    warnings.add(new Warning(file, lineNo, "empty_action_item", "empty action item"));
                    continue;
                }
                items.add(new RawItem(lineNo, !m.group(1).equals(" "), text));
            }
        }
        if (inComment) {
            warnings.add(new Warning(file, null, "unclosed_comment",
                    "unclosed <!-- comment: action items after it were not imported"));
        }
        return items;
    }

    /** Index of a real "<!--" (not inside an inline `code` span), or -1 (M-5). */
    static int commentStart(String line, int from) {
        int idx = line.indexOf("<!--", from);
        while (idx >= 0) {
            long ticks = line.substring(0, idx).chars().filter(c -> c == '`').count();
            if (ticks % 2 == 0) {
                return idx;
            }
            idx = line.indexOf("<!--", idx + 4);
        }
        return -1;
    }

    static List<String> attendees(String raw) {
        if (raw == null) {
            return List.of();
        }
        String s = raw.trim();
        if (s.startsWith("[") && s.endsWith("]")) {
            s = s.substring(1, s.length() - 1);
        }
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String part : s.split(",")) {
            String name = part.trim().replaceAll("\\s+", " ");
            if (!name.isEmpty()) {
                out.add(name);
            }
        }
        return List.copyOf(out);
    }
}
