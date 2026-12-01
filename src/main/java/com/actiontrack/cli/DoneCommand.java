package com.actiontrack.cli;

import com.actiontrack.service.ActionTrackService;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/** actiontrack done ID (spec §2.3; FR-26..FR-29). */
@Command(name = "done", mixinStandardHelpOptions = true, description = "Mark an action item as done.",
        footer = {"", "Example:", "  actiontrack done a3f9c2"})
class DoneCommand extends BaseCommand {
    @Parameters(index = "0", paramLabel = "ID", description = "Item id (a unique prefix of 4+ characters is accepted)")
    String id;

    @Override
    public Integer call() {
        ActionTrackService.DoneResult r = service().markDone(id);
        if (r.alreadyDone()) {
            out().println(r.item().id + " is already done.");
        } else {
            out().println("Marked " + r.item().id + " as done: \"" + r.item().task + "\" (" + Render.owner(r.item()) + ")");
        }
        return 0;
    }
}
