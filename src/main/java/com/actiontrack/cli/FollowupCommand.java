package com.actiontrack.cli;

import com.actiontrack.error.ActionTrackException;
import com.actiontrack.error.DraftFailedException;
import com.actiontrack.followup.DraftSender;
import com.actiontrack.model.Records.Draft;
import com.actiontrack.service.ActionTrackService;
import java.io.PrintWriter;
import java.nio.file.Path;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** actiontrack followup OWNER: creates a Gmail DRAFT, never sends (spec §2.4, §13; FR-30..FR-38). */
@Command(name = "followup", mixinStandardHelpOptions = true,
        description = "Draft one follow-up email for OWNER covering open and overdue items. Never sends.",
        footer = {"", "Examples:", "  actiontrack followup \"Karan Joshi\" --dry-run", "  actiontrack followup Meera",
                "  actiontrack followup --confirm .actiontrack/outbox/20261015-karan-joshi.json --draft-id r-123"})
class FollowupCommand extends BaseCommand {
    @Parameters(index = "0", arity = "0..1", paramLabel = "OWNER", description = "Full name or unique first name")
    String owner;

    @Option(names = "--dry-run", description = "Print the email; create no draft")
    boolean dryRun;

    @Option(names = "--to", paramLabel = "EMAIL", description = "Override the recipient address")
    String to;

    @Option(names = "--sender", paramLabel = "outbox|mcp", defaultValue = "outbox", description = "Draft transport (default: outbox)")
    String sender;

    @Option(names = "--confirm", paramLabel = "OUTBOX_FILE", description = "Record the Gmail draft id created from an outbox file")
    String confirm;

    @Option(names = "--draft-id", paramLabel = "ID", description = "Gmail draft id (with --confirm)")
    String draftId;

    @Override
    public Integer call() {
        ActionTrackService svc = service();
        PrintWriter out = out();
        if (confirm != null) {
            if (draftId == null || draftId.isBlank()) {
                throw ActionTrackException.usage("--confirm requires --draft-id");
            }
            int n = svc.confirm(Path.of(confirm), draftId.trim());
            out.println("Recorded draft " + draftId.trim() + " for " + n + " item(s).");
            return 0;
        }
        if (owner == null) {
            throw ActionTrackException.usage("missing OWNER (see actiontrack followup --help)");
        }
        DraftSender s;
        if (dryRun) {
            s = new DraftSender.DryRun();
        } else if ("outbox".equals(sender)) {
            s = new DraftSender.Outbox(svc.outboxDir(), today());
        } else if ("mcp".equals(sender)) {
            throw ActionTrackException.usage("--sender mcp is not available in this build (task T-37 deferred). Use --sender outbox.");
        } else {
            throw ActionTrackException.usage("--sender must be outbox or mcp (got \"" + sender + "\")");
        }
        ActionTrackService.FollowupResult r;
        try {
            r = svc.followup(owner, to, s);
        } catch (DraftFailedException e) { // FR-37: never lose the composed email
            out.println("Draft could not be created. Composed email (copy it manually):");
            printDraft(out, e.draft());
            throw e;
        }
        if (r.nothingToDo()) {
            out.println("Nothing to follow up for " + r.owner() + ".");
            return 0;
        }
        Draft d = r.draft();
        int overdue = d.overdueCount();
        if (dryRun) {
            printDraft(out, d);
            out.println("Dry run: no draft created. ActionTrack never sends email.");
            return 0;
        }
        out.println("Draft queued for " + r.owner() + " <" + d.to() + ">: " + d.itemIds().size() + " items (" + overdue + " overdue).");
        out.println("Outbox file: " + r.result().ref());
        out.println("Next: in Claude Code, create a Gmail DRAFT from this file with the Gmail connector's create-draft tool (never send),");
        out.println("      then run: actiontrack followup --confirm \"" + r.result().ref() + "\" --draft-id <draft id>");
        out.println("ActionTrack never sends email.");
        return 0;
    }

    private static void printDraft(PrintWriter out, Draft d) {
        out.println("To: " + d.to());
        out.println("Subject: " + d.subject());
        out.println("---");
        out.print(d.body());
        out.println("---");
    }
}
