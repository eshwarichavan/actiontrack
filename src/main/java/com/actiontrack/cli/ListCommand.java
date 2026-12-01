package com.actiontrack.cli;

import com.actiontrack.error.ActionTrackException;
import com.actiontrack.model.Item;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** actiontrack list [--owner] [--status] [--due-before] (spec §2.2; FR-17..FR-25). */
@Command(name = "list", mixinStandardHelpOptions = true, description = "Show tracked action items.",
        footer = {"", "Examples:", "  actiontrack list --status overdue", "  actiontrack list --owner \"Karan Joshi\" --due-before 2026-10-01"})
class ListCommand extends BaseCommand {
    @Option(names = "--owner", paramLabel = "NAME", description = "Full name or unique first name")
    String owner;

    @Option(names = "--status", paramLabel = "STATUS", description = "open | done | overdue (open includes overdue)")
    String status;

    @Option(names = "--due-before", paramLabel = "YYYY-MM-DD", description = "Only items due strictly before this date")
    String dueBefore;

    @Option(names = "--json", description = "Machine-readable output")
    boolean json;

    @Override
    public Integer call() {
        String st = null;
        if (status != null) {
            st = status.trim().toLowerCase(Locale.ROOT);
            if (!Set.of(Item.OPEN, Item.DONE, Item.OVERDUE).contains(st)) {
                throw ActionTrackException.usage("--status must be one of: open, done, overdue (got \"" + status + "\")");
            }
        }
        LocalDate before = dueBefore == null ? null : isoDate("--due-before", dueBefore);
        LocalDate today = today();
        List<Item> items = service().list(owner, st, before);
        if (json) {
            Render.listJson(out(), items, today);
        } else {
            Render.list(out(), items, today);
        }
        return 0;
    }
}
