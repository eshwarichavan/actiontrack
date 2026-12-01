package com.actiontrack.error;

/** A note that must be skipped whole (FR-09, BR-22, BR-23). Caught per file; never escapes ingest. */
public class MalformedNoteException extends RuntimeException {
    public static final String EMPTY = "empty file";
    public static final String TOO_LARGE = "file too large";
    public static final String BINARY = "not text / binary";
    public static final String NO_HEADER = "missing meeting header";
    public static final String BAD_DATE = "missing or unparseable date";
    public static final String UNREADABLE = "unreadable file";

    private final String reason;
    private final String detail;

    public MalformedNoteException(String reason, String detail) {
        super(reason + (detail == null ? "" : " (\"" + detail + "\")"));
        this.reason = reason;
        this.detail = detail;
    }

    public String reason() { return reason; }
    public String detail() { return detail; }
}
