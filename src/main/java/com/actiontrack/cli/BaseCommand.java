package com.actiontrack.cli;

import com.actiontrack.error.ActionTrackException;
import com.actiontrack.service.ActionTrackService;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.concurrent.Callable;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.Spec;

/** Shared plumbing: merges global options (sub-command value wins), builds the service. */
abstract class BaseCommand implements Callable<Integer> {
    @ParentCommand
    ActionTrackCli parent;

    @Mixin
    GlobalOptions local;

    @Spec
    CommandSpec spec;

    PrintWriter out() { return spec.commandLine().getOut(); }

    boolean verbose() { return local.verbose || parent.global.verbose; }

    boolean quiet() { return local.quiet || parent.global.quiet; }

    private LocalDate today;

    /** Resolved once per command so filtering and rendering agree (review L-3). */
    LocalDate today() {
        if (today == null) {
            String t = pick(local.today, parent.global.today, null, null);
            today = t == null ? LocalDate.now() : isoDate("--today", t);
        }
        return today;
    }

    ActionTrackService service() {
        Path store = Path.of(pick(local.store, parent.global.store, System.getenv("ACTIONTRACK_STORE"), ".actiontrack/store.json"));
        Path people = Path.of(pick(local.people, parent.global.people, System.getenv("ACTIONTRACK_PEOPLE"), "people.json"));
        return new ActionTrackService(new ActionTrackService.Config(store, people, today()));
    }

    /** Strict ISO date or exit 2 (FR-24). */
    static LocalDate isoDate(String option, String value) {
        try {
            if (!value.matches("\\d{4}-\\d{2}-\\d{2}")) {
                throw new DateTimeParseException("bad", value, 0);
            }
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw ActionTrackException.usage(option + " must be a date in YYYY-MM-DD format (got \"" + value + "\")");
        }
    }

    private static String pick(String a, String b, String c, String fallback) {
        if (a != null) return a;
        if (b != null) return b;
        if (c != null && !c.isBlank()) return c;
        return fallback;
    }
}
