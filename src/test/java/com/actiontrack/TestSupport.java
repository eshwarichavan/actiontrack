package com.actiontrack;

import com.actiontrack.cli.ActionTrackCli;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** T-04: shared fixtures. TODAY is fixed at 2026-10-15 (CLAUDE.md §8). */
public final class TestSupport {
    public static final String TODAY = "2026-10-15";

    private TestSupport() { }

    /** CLI outcome captured in-process. */
    public record Run(int code, String out, String err) { }

    /** Copies the sample notes/ folder (read-only input) into a temp dir. */
    public static Path copyNotes(Path tmp) throws IOException {
        Path target = tmp.resolve("notes");
        Files.createDirectories(target);
        try (Stream<Path> s = Files.list(Path.of("notes"))) {
            for (Path p : (Iterable<Path>) s::iterator) {
                Files.copy(p, target.resolve(p.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        return target;
    }

    /** Runs the CLI with --store/--today/--people pointing into tmp. */
    public static Run cli(Path tmp, String... args) {
        List<String> all = new ArrayList<>(List.of("--store", tmp.resolve("store.json").toString(), "--today", TODAY,
                "--people", tmp.resolve("people.json").toString()));
        all.addAll(List.of(args));
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        int code = ActionTrackCli.run(new PrintWriter(out), new PrintWriter(err), all.toArray(new String[0]));
        return new Run(code, out.toString(), err.toString());
    }
}
