package com.actiontrack.model;

import java.util.ArrayList;
import java.util.List;

/** One occurrence of an action item in one note (spec §5.3). Dates are ISO strings. */
public class Mention {
    public String file;
    public int line;
    public String meetingDate;
    public String meetingTitle;
    public String rawText;
    public boolean checked;
    public String ownerRaw;
    public List<String> owners = new ArrayList<>();
    public String ownerState;
    public List<String> ownerCandidates = new ArrayList<>();
    public List<String> collaborators = new ArrayList<>();
    public String task;
    public String due;
    public String dueRaw;
    public String dueNote;
}
