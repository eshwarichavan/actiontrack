package com.actiontrack.cli;

import picocli.CommandLine.Option;

/** Global options, accepted before or after the sub-command (spec §2.0; FR-40, FR-41). */
public class GlobalOptions {
    @Option(names = "--store", paramLabel = "PATH", description = "Item store (default: $ACTIONTRACK_STORE or ./.actiontrack/store.json)")
    String store;

    @Option(names = "--today", paramLabel = "YYYY-MM-DD", description = "Reference date for overdue (default: system date)")
    String today;

    @Option(names = "--people", paramLabel = "PATH", description = "Name to email directory (default: $ACTIONTRACK_PEOPLE or ./people.json)")
    String people;

    @Option(names = {"-v", "--verbose"}, description = "Show all warnings and stack traces")
    boolean verbose;

    @Option(names = {"-q", "--quiet"}, description = "One-line summary only")
    boolean quiet;
}
