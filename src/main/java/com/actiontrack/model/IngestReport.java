package com.actiontrack.model;

import java.util.ArrayList;
import java.util.List;

/** Result of one ingest run (FR-11, spec §12). */
public class IngestReport {
    public String folder;
    public int filesScanned;
    public int notesIngested;
    public List<FileIssue> skipped = new ArrayList<>();
    public List<FileIssue> ignored = new ArrayList<>();
    public int itemsTotal;
    public int itemsCreated;
    public int itemsMerged;
    public int itemsRekeyed;
    public int statusChanges;
    public List<Records.Warning> warnings = new ArrayList<>();

    /** A skipped or ignored file with its fixed reason (BR-23). */
    public record FileIssue(String file, String reason, String detail) { }
}
