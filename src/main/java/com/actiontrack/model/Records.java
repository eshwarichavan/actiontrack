package com.actiontrack.model;

import java.time.LocalDate;
import java.util.List;

/** Small immutable value types (spec §5, §12, §13). */
public final class Records {
    private Records() { }

    /** A non-fatal ingest finding (spec §12). line may be null. */
    public record Warning(String file, Integer line, String code, String message) { }

    /** A checkbox line as found in a note, before owner/date resolution (spec §5.1). */
    public record RawItem(int line, boolean checked, String text) { }

    /** A well-formed meeting note (FR-02). */
    public record Note(String file, String title, LocalDate date, List<String> attendees,
                       List<RawItem> items, List<Warning> warnings) { }

    /** A composed follow-up email. Only ever created as a draft (BR-19). */
    public record Draft(String owner, String to, String subject, String body, List<String> itemIds, int overdueCount) { }

    /** Outcome of a sender: a reference to the created / queued draft (FR-36). */
    public record DraftResult(String ref, String message) { }
}
