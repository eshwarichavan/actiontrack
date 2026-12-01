package com.actiontrack.dates;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** TC-U-12..14, TC-U-45..64 (spec §7). */
class DueDateResolverTest {

    @ParameterizedTest(name = "[{index}] M={0} \"{1}\" -> {2}")
    @CsvSource(delimiter = '|', value = {
        // TC-U-45/46 absolute
        "2026-09-01 | by 2026-09-08 | 2026-09-08",
        "2026-09-03 | by 10 Sep | 2026-09-10",
        "2026-09-30 | by Oct 3rd | 2026-10-03",
        "2026-09-30 | due 15 October | 2026-10-15",
        // TC-U-47 rollover
        "2026-12-20 | by 10 Jan | 2027-01-10",
        "2026-09-01 | by 15 Apr | 2026-04-15",
        // TC-U-48/49 weekdays, strictly after M (D-02)
        "2026-09-01 | by Friday | 2026-09-04",
        "2026-09-08 | by Wed | 2026-09-09",
        "2026-09-18 | by Mon | 2026-09-21",
        "2026-10-02 | by Friday | 2026-10-09",
        "2026-10-05 | by Monday | 2026-10-12",
        // TC-U-50/51 next <weekday>
        "2026-10-05 | by next Tuesday | 2026-10-13",
        "2026-10-05 | by next Monday | 2026-10-12",
        "2026-09-30 | by next Friday | 2026-10-09",
        "2026-10-04 | by next Monday | 2026-10-05",
        // TC-U-52/53 today / tomorrow
        "2026-10-08 | by EOD | 2026-10-08",
        "2026-09-21 | by EOD tomorrow | 2026-09-22",
        "2026-12-31 | by tomorrow | 2027-01-01",
        "2028-02-28 | by tomorrow | 2028-02-29",
        // TC-U-54/55 periods
        "2026-09-03 | by end of next week | 2026-09-11",
        "2026-09-14 | by end of month | 2026-09-30",
        "2026-09-30 | by mid-October | 2026-10-15",
        "2026-10-14 | by November | 2026-11-30",
        // TC-U-62 weekday + date
        "2026-09-14 | by Wed 16 Sep | 2026-09-16",
        // TC-U-58 on = due
        "2026-10-06 | on 2026-10-14 | 2026-10-14",
    })
    void tcU45to62_resolvesDuePhrases(String meeting, String phrase, String expected) {
        DueDateResolver.Result r = DueDateResolver.extract("do it " + phrase, LocalDate.parse(meeting));
        assertEquals(LocalDate.parse(expected), r.due());
        assertEquals("do it", r.task());
    }

    @Test
    void tcU58_fromIsAStartDateNotADeadline() {
        DueDateResolver.Result r = DueDateResolver.extract("freeze invoice edits from 9 Oct", LocalDate.parse("2026-09-29"));
        assertNull(r.due());
        assertEquals("starts 2026-10-09", r.dueNote());
        assertEquals("freeze invoice edits", r.task());
    }

    @Test
    void tcU59_forIsNeverADeadline() {
        DueDateResolver.Result r = DueDateResolver.extract("schedule cutover for Saturday 10 Oct", LocalDate.parse("2026-09-29"));
        assertNull(r.due());
        assertEquals("schedule cutover for Saturday 10 Oct", r.task());
    }

    @Test
    void tcU60_percentIsNotADate() {
        DueDateResolver.Result r = DueDateResolver.extract("cut cloud costs by 10% — proposal by 2026-10-09", LocalDate.parse("2026-10-02"));
        assertEquals(LocalDate.parse("2026-10-09"), r.due());
        assertEquals("cut cloud costs by 10% — proposal", r.task());
    }

    @Test
    void tcU61_resultsDue() {
        DueDateResolver.Result r = DueDateResolver.extract("run the customer survey, results due 15 October", LocalDate.parse("2026-09-30"));
        assertEquals(LocalDate.parse("2026-10-15"), r.due());
        assertEquals("run the customer survey", r.task());
    }

    @Test
    void tcU56_57_unresolvableAndImpossible() {
        assertTrue(DueDateResolver.extract("do it by next sprint", LocalDate.parse("2026-10-01")).unresolved());
        assertNull(DueDateResolver.extract("do it by 31 Sep", LocalDate.parse("2026-09-01")).due());
        assertNull(DueDateResolver.extract("set up uptime monitoring", LocalDate.parse("2026-10-06")).due());
    }

    @Test
    void tcU12to14_meetingDates() {
        assertEquals(LocalDate.parse("2026-09-09"), MeetingDates.parse("9 September 2026").get().date());
        assertEquals(LocalDate.parse("2026-09-14"), MeetingDates.parse("Monday, 14 September 2026").get().date());
        assertTrue(MeetingDates.parse("Tuesday, 14 September 2026").get().weekdayMismatch());
        assertTrue(MeetingDates.parse("sometime last week").isEmpty());
        assertTrue(MeetingDates.parse("2026-02-30").isEmpty());
        assertTrue(MeetingDates.parse("2026-13-01").isEmpty());
    }
}
