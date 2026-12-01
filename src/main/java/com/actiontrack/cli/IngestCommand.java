package com.actiontrack.cli;

import com.actiontrack.model.IngestReport;
import com.actiontrack.store.JsonStore;
import java.nio.file.Path;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** actiontrack ingest FOLDER (spec §2.1; FR-01..FR-16). */
@Command(name = "ingest", mixinStandardHelpOptions = true,
        description = "Parse every .md meeting note in FOLDER and add or update action items.",
        footer = {"", "Example:", "  actiontrack ingest notes/ --today 2026-10-15"})
class IngestCommand extends BaseCommand {
    @Parameters(index = "0", paramLabel = "FOLDER", description = "Folder of meeting notes (not recursive)")
    String folder;

    @Option(names = "--json", description = "Print the report as JSON")
    boolean json;

    @Override
    public Integer call() {
        IngestReport report = service().ingest(Path.of(folder));
        if (json) {
            out().print(JsonStore.toJson(report));
        } else {
            Render.report(out(), report, quiet(), verbose());
        }
        return 0;
    }
}
