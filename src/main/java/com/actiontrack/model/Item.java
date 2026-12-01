package com.actiontrack.model;

import java.util.ArrayList;
import java.util.List;

/** A de-duplicated action item (spec §10). Derived fields are recomputed from mentions. */
public class Item {
    public static final String OPEN = "open";
    public static final String DONE = "done";
    public static final String OVERDUE = "overdue";

    public static final String RESOLVED = "resolved";
    public static final String AMBIGUOUS = "ambiguous";
    public static final String UNOWNED = "unowned";
    public static final String UNKNOWN = "unknown";

    public String id;
    public String key;
    public List<String> owners = new ArrayList<>();
    public String ownerState;
    public String ownerRaw;
    public List<String> ownerCandidates = new ArrayList<>();
    public List<String> collaborators = new ArrayList<>();
    public String task;
    public String due;
    public String dueRaw;
    public String dueSource;
    public String dueNote;
    public String notesStatus;
    public String manualDoneOn;
    public boolean orphaned;
    public String firstSeen;
    public String lastSeen;
    public List<Mention> mentions = new ArrayList<>();
    public List<DraftRef> drafts = new ArrayList<>();

    /** A Gmail draft recorded via followup --confirm (TD-02). */
    public static class DraftRef {
        public String ref;
        public String createdOn;
    }
}
