package com.actiontrack.error;

import com.actiontrack.model.Records.Draft;

/** Draft transport failed. Carries the composed draft so the CLI can print it (FR-37, review H-3). */
public class DraftFailedException extends ActionTrackException {
    private final transient Draft draft;

    public DraftFailedException(ActionTrackException cause, Draft draft) {
        super(cause.exitCode(), cause.httpStatus(), cause.code(), cause.getMessage() + ". Draft was NOT created.");
        initCause(cause);
        this.draft = draft;
    }

    public Draft draft() { return draft; }
}
