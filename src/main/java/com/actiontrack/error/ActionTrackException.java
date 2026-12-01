package com.actiontrack.error;

import java.util.List;

/** Base error: carries CLI exit code, HTTP status and a stable error code (spec §11, §16.8). */
public class ActionTrackException extends RuntimeException {
    private final int exitCode;
    private final int httpStatus;
    private final String code;

    public ActionTrackException(int exitCode, int httpStatus, String code, String message) {
        super(message);
        this.exitCode = exitCode;
        this.httpStatus = httpStatus;
        this.code = code;
    }

    public int exitCode() { return exitCode; }
    public int httpStatus() { return httpStatus; }
    public String code() { return code; }

    /** Exit 2: invalid option value, missing argument, folder not found (FR-24). */
    public static ActionTrackException usage(String message) {
        return new ActionTrackException(2, 400, "VALIDATION_FAILED", message);
    }

    /** Exit 3: unknown id / person / email (FR-27, FR-38). */
    public static ActionTrackException notFound(String code, String message) {
        return new ActionTrackException(3, 404, code, message);
    }

    /** Exit 1: runtime or I/O failure. */
    public static ActionTrackException runtime(String code, String message) {
        return new ActionTrackException(1, 500, code, message);
    }

    /** Exit 4: a first name matches several people (BR-09, FR-18, FR-31). */
    public static ActionTrackException ambiguousOwner(String name, List<String> candidates) {
        return new ActionTrackException(4, 409, "AMBIGUOUS_OWNER", "\"" + name
                + "\" matches more than one person: " + String.join(", ", candidates) + ". Use the full name.");
    }

    /** Exit 1: the store cannot be read. It is never overwritten (spec §10). */
    public static ActionTrackException storeCorrupt(String message) {
        return new ActionTrackException(1, 500, "STORE_CORRUPT", message);
    }

    /** Exit 1: the Gmail draft transport failed (FR-37). */
    public static ActionTrackException connector(String message) {
        return new ActionTrackException(1, 502, "CONNECTOR_FAILED", message);
    }
}
