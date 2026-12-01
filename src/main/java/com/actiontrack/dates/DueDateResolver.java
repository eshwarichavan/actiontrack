package com.actiontrack.dates;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Locates the due phrase in a task and resolves it against the meeting date M
 * (spec §7.2, §7.3; BR-10..BR-15, BR-18; D-02, D-06, D-07, TD-03, G-01).
 */
public final class DueDateResolver {
    private static final String WD = "(mon(?:day)?|tue(?:s(?:day)?)?|wed(?:nesday)?|thu(?:r(?:s(?:day)?)?)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?)";
    private static final String MON = "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)";
    private static final String ORD = "(?:st|nd|rd|th)?";
    /** `for` is deliberately not a trigger (TD-03). */
    private static final Pattern TRIGGER = Pattern.compile("(?i)\\b(by|due|on|before|from|until|till)\\s+");
    private static final long ROLLOVER_DAYS = 183;

    private record Rule(Pattern pattern, BiFunction<Matcher, LocalDate, LocalDate> fn) { }

    private static final List<Rule> RULES = new ArrayList<>();

    static {
        rule("\\d{4}-\\d{2}-\\d{2}", (m, d) -> LocalDate.parse(m.group()));
        rule("(?:end of day|eod|today|end of today)", (m, d) -> d);
        rule("(?:eod tomorrow|end of day tomorrow|tomorrow)", (m, d) -> d.plusDays(1));
        rule("end of (?:the )?week", (m, d) -> d.getDayOfWeek().getValue() >= 6 ? d : weekStart(d).plusDays(4));
        rule("(?:end of )?next week", (m, d) -> weekStart(d).plusWeeks(1).plusDays(4));
        rule("end of (?:the )?month", (m, d) -> d.with(TemporalAdjusters.lastDayOfMonth()));
        rule("end of " + MON, (m, d) -> monthEnd(month(m.group(1)), d));
        rule("mid[- ]?" + MON, (m, d) -> absolute(month(m.group(1)), 15, d));
        rule("next " + WD, (m, d) -> weekStart(d).plusWeeks(1).plusDays(weekday(m.group(1)).get().getValue() - 1L));
        rule("this " + WD, (m, d) -> {
            LocalDate c = weekStart(d).plusDays(weekday(m.group(1)).get().getValue() - 1L);
            return c.isAfter(d) ? c : d.with(TemporalAdjusters.next(weekday(m.group(1)).get()));
        });
        rule(WD + ",?\\s+(\\d{1,2})" + ORD + "\\s+" + MON, (m, d) -> absolute(month(m.group(3)), Integer.parseInt(m.group(2)), d));
        rule("(\\d{1,2})" + ORD + "\\s+" + MON + "(?:\\s+(\\d{4}))?", (m, d) -> m.group(3) != null
                ? LocalDate.of(Integer.parseInt(m.group(3)), month(m.group(2)), Integer.parseInt(m.group(1)))
                : absolute(month(m.group(2)), Integer.parseInt(m.group(1)), d));
        rule(MON + "\\s+(\\d{1,2})" + ORD + "(?:,?\\s+(\\d{4}))?", (m, d) -> m.group(3) != null
                ? LocalDate.of(Integer.parseInt(m.group(3)), month(m.group(1)), Integer.parseInt(m.group(2)))
                : absolute(month(m.group(1)), Integer.parseInt(m.group(2)), d));
        rule(WD, (m, d) -> d.with(TemporalAdjusters.next(weekday(m.group(1)).get())));
        rule(MON, (m, d) -> monthEnd(month(m.group(1)), d));
    }

    private DueDateResolver() { }

    /** Result of decomposing the task remainder. due is null when absent or unresolvable. */
    public record Result(String task, LocalDate due, String dueRaw, String dueNote, boolean unresolved) { }

    /** Splits "send the quote by Friday" into task + resolved due date (spec §7.2). */
    public static Result extract(String remainder, LocalDate meeting) {
        String text = remainder.trim();
        Matcher m = TRIGGER.matcher(text);
        List<int[]> triggers = new ArrayList<>();
        List<String> words = new ArrayList<>();
        while (m.find()) {
            triggers.add(new int[] {m.start(), m.end()});
            words.add(m.group(1).toLowerCase(Locale.ROOT));
        }
        for (int i = triggers.size() - 1; i >= 0; i--) {
            String phrase = text.substring(triggers.get(i)[1]);
            Optional<LocalDate> resolved = resolve(phrase, meeting);
            if (resolved.isEmpty()) {
                continue;
            }
            String word = words.get(i);
            String task = text.substring(0, triggers.get(i)[0]);
            if (word.equals("due")) {
                task = task.replaceFirst(",\\s*[A-Za-z]+\\s*$", "");
            }
            task = cleanTail(task);
            String raw = text.substring(triggers.get(i)[0]).trim();
            if (word.equals("from")) {
                return new Result(task, null, raw, "starts " + resolved.get(), false);
            }
            return new Result(task, resolved.get(), raw, null, false);
        }
        for (int i = triggers.size() - 1; i >= 0; i--) {
            String word = words.get(i);
            String phrase = text.substring(triggers.get(i)[1]).trim();
            if ((word.equals("by") || word.equals("due") || word.equals("before") || word.startsWith("t") || word.equals("until"))
                    && !phrase.contains("%") && phrase.split("\\s+").length <= 3) {
                return new Result(text, null, text.substring(triggers.get(i)[0]).trim(), null, true);
            }
        }
        return new Result(text, null, null, null, false);
    }

    /** Resolves a complete date phrase relative to M, or empty (spec §7.3). */
    public static Optional<LocalDate> resolve(String phrase, LocalDate meeting) {
        String p = phrase.toLowerCase(Locale.ROOT).trim().replaceAll("[.!,;:]+$", "").replaceFirst("^the\\s+", "").trim();
        for (Rule r : RULES) {
            Matcher m = r.pattern.matcher(p);
            if (m.matches()) {
                try {
                    return Optional.ofNullable(r.fn.apply(m, meeting));
                } catch (DateTimeException | NumberFormatException e) {
                    return Optional.empty();
                }
            }
        }
        return Optional.empty();
    }

    public static Optional<DayOfWeek> weekday(String s) {
        String k = s.toLowerCase(Locale.ROOT);
        if (k.length() < 3) {
            return Optional.empty();
        }
        switch (k.substring(0, 3)) {
            case "mon": return Optional.of(DayOfWeek.MONDAY);
            case "tue": return Optional.of(DayOfWeek.TUESDAY);
            case "wed": return Optional.of(DayOfWeek.WEDNESDAY);
            case "thu": return Optional.of(DayOfWeek.THURSDAY);
            case "fri": return Optional.of(DayOfWeek.FRIDAY);
            case "sat": return Optional.of(DayOfWeek.SATURDAY);
            case "sun": return Optional.of(DayOfWeek.SUNDAY);
            default: return Optional.empty();
        }
    }

    private static int month(String s) {
        String k = s.toLowerCase(Locale.ROOT).substring(0, 3);
        int i = List.of("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec").indexOf(k);
        if (i < 0) {
            throw new DateTimeException("month " + s);
        }
        return i + 1;
    }

    static LocalDate weekStart(LocalDate d) {
        return d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    /** Day + month in M's year; more than 183 days before M rolls to next year (BR-10, G-01). */
    private static LocalDate absolute(int month, int day, LocalDate meeting) {
        LocalDate d = LocalDate.of(meeting.getYear(), month, day);
        if (d.isBefore(meeting.minusDays(ROLLOVER_DAYS))) {
            d = LocalDate.of(meeting.getYear() + 1, month, day);
        }
        return d;
    }

    private static LocalDate monthEnd(int month, LocalDate meeting) {
        LocalDate d = LocalDate.of(meeting.getYear(), month, 1).with(TemporalAdjusters.lastDayOfMonth());
        if (d.isBefore(meeting.minusDays(ROLLOVER_DAYS))) {
            d = LocalDate.of(meeting.getYear() + 1, month, 1).with(TemporalAdjusters.lastDayOfMonth());
        }
        return d;
    }

    private static String cleanTail(String s) {
        return s.replaceAll("[\\s,;:—–-]+$", "").trim();
    }

    private static void rule(String regex, BiFunction<Matcher, LocalDate, LocalDate> fn) {
        RULES.add(new Rule(Pattern.compile(regex), fn));
    }
}
