package com.actiontrack.cli;

import com.actiontrack.error.ActionTrackException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Spec;

/** Root command, global options and the exception → exit-code mapping (spec §2.0, §11; FR-39, NFR-01). */
@Command(name = "actiontrack", mixinStandardHelpOptions = true, version = "actiontrack 1.0.0",
        description = "Track action items from Markdown meeting notes and draft follow-up emails (never sends).",
        subcommands = {IngestCommand.class, ListCommand.class, DoneCommand.class, FollowupCommand.class},
        footer = {"", "Examples:", "  actiontrack ingest notes/", "  actiontrack list --owner \"Karan Joshi\" --status overdue",
                "  actiontrack done a3f9c2", "  actiontrack followup \"Karan Joshi\" --dry-run"})
public class ActionTrackCli implements Callable<Integer> {

    @Mixin
    GlobalOptions global;

    @Spec
    CommandSpec spec;

    @Override
    public Integer call() {
        spec.commandLine().usage(spec.commandLine().getOut());
        return 0;
    }

    public static void main(String[] args) {
        System.exit(run(new PrintWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true),
                new PrintWriter(new OutputStreamWriter(System.err, StandardCharsets.UTF_8), true), args));
    }

    /** Entry point used by main and by tests. Returns the exit code. */
    public static int run(PrintWriter out, PrintWriter err, String... args) {
        CommandLine cl = new CommandLine(new ActionTrackCli());
        cl.setOut(out);
        cl.setErr(err);
        cl.setExecutionExceptionHandler((ex, cmd, parseResult) -> {
            PrintWriter e = cmd.getErr();
            if (ex instanceof ActionTrackException) {
                ActionTrackException a = (ActionTrackException) ex;
                e.println("error: " + a.getMessage());
                return a.exitCode();
            }
            List<String> original = parseResult == null ? List.of() : parseResult.originalArgs();
            boolean verbose = original.contains("-v") || original.contains("--verbose");
            e.println("error: internal error: " + ex + (verbose ? "" : " (run with -v for details)"));
            if (verbose) {
                ex.printStackTrace(e);
            }
            return 1;
        });
        int code = cl.execute(args);
        out.flush();
        err.flush();
        return code;
    }
}
