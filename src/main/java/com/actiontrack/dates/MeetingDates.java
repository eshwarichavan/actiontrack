package com.actiontrack.dates;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Meeting-date parsing (spec §7.1, FR-03). Anything not listed is rejected. */
public final class MeetingDates {
    private static final List<DateTimeFormatter> FORMATS = List.of(
            fmt("uuuu-MM-dd"), fmt("d MMMM uuuu"), fmt("d MMM uuuu"), fmt("MMMM d, uuuu"), fmt("MMM d, uuuu"));
    private static final Pattern WEEKDAY_PREFIX = Pattern.compile("^([A-Za-z]+),\\s*(.+)$");

    private MeetingDates() { }

    /** Parsed date plus whether a leading weekday disagreed with it (warning weekday_mismatch). */
    public record Parsed(LocalDate date, boolean weekdayMismatch) { }

    public static Optional<Parsed> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String s = raw.trim();
        DayOfWeek stated = null;
        Matcher m = WEEKDAY_PREFIX.matcher(s);
        if (m.matches()) {
            stated = DueDateResolver.weekday(m.group(1)).orElse(null);
            if (stated != null) {
                s = m.group(2).trim();
            }
        }
        for (DateTimeFormatter f : FORMATS) {
            try {
                LocalDate d = LocalDate.parse(s, f);
                return Optional.of(new Parsed(d, stated != null && stated != d.getDayOfWeek()));
            } catch (DateTimeParseException ignored) {
                // try next format
            }
        }
        return Optional.empty();
    }

    private static DateTimeFormatter fmt(String pattern) {
        return new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(pattern)
                .toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT);
    }
}
