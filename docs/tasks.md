# ActionTrack — Development Tasks

| | |
|---|---|
| Version | 1.1, approved. Status: T-01…T-34 ✅ except T-26 (partial). T-35+ pending. |
| Inputs | `docs/implementation-plan.md` (approved, incl. the 9-module layout, build order, G-01…G-08), `docs/spec.md`, `docs/test-cases.md` |
| Stack change | **Backend in Java** (user decision 2026-12-01, recorded as spec TD-12). No frontend: the deliverable is a CLI, so React is **not needed**. |
| Tracks | **Backend** (M1–M11) · **Testing** (tests sit inside each task, plus M12) · **Finalization** (M12) |

## 0. Java stack (replaces the Python stack in plan §1)
| Concern | Choice | Version (from the local Maven cache, works offline) |
|---|---|---|
| Language / runtime | Java (records, switch expressions, text blocks) | **Bytecode target 17** (`maven.compiler.release=17`). Maven runs on JDK 17 via `JAVA_HOME`. Runs on 17 and 21. |
| Build | Maven, one module, shaded executable jar | 3.6.3 · `maven-shade-plugin` **3.6.0** · compiler 3.13.0 · jar 3.4.2 · resources 3.3.1 |
| CLI | picocli (sub-commands, typed options, exit codes) | `info.picocli:picocli` 4.1.4 |
| JSON store / API bodies | Jackson databind. Dates stored as ISO strings. | `com.fasterxml.jackson.core:jackson-databind` 2.17.2 |
| HTTP API | JDK built-in `com.sun.net.httpserver.HttpServer` | JDK 21 |
| Dates | `java.time` (`LocalDate`, `DayOfWeek`, `TemporalAdjusters`) + our own rule table | JDK 21 |
| Tests | JUnit 5 (`@ParameterizedTest`, `@TempDir`) | `junit-jupiter` **5.12.2** · surefire **3.5.3** |
| Launch | `actiontrack.cmd` / `actiontrack` wrapper scripts → `java -jar target/actiontrack.jar` | — |

**Python → Java mapping of the plan's modules** (same responsibilities, same 9-module layout):

| Plan module | Java class(es) in `src/main/java/com/actiontrack/` |
|---|---|
| models.py | `model/` records: `Note`, `Mention`, `Item`, `Person`, `IngestReport`, `Draft`, `Warning`, enums `OwnerState`, `Status` |
| errors.py | `error/ActionTrackException` (exitCode, httpStatus, code) + `UsageException`, `NotFoundException`, `AmbiguousOwnerException`, `StoreCorruptException`, `ConnectorException`, `MalformedNoteException` |
| parser.py | `parser/NoteReader` (file classification), `parser/NoteParser` (header + body state machine + checkboxes) |
| owners.py | `owners/OwnerParser`, `owners/PeopleDirectory` |
| dates.py | `dates/MeetingDates`, `dates/DueDateResolver` |
| dedupe.py | `dedupe/Normalizer`, `dedupe/Merger`, `dedupe/StatusRules` |
| store.py | `store/JsonStore` |
| followup.py | `followup/EmailComposer`, `followup/DraftSender` (interface), `DryRunSender`, `OutboxSender`, `McpSender` |
| service.py | `service/ActionTrackService` |
| cli.py | `cli/ActionTrackCli` (root + global options), `IngestCommand`, `ListCommand`, `DoneCommand`, `FollowupCommand`, `ServeCommand`, `cli/Render` |
| api.py | `api/ApiServer` |

Test files mirror the packages: `src/test/java/com/actiontrack/<pkg>/<Class>Test.java`. Test methods are named after their TC (`tcU49_weekdayEqualToMeetingDay`) and tagged `@Tag("ac")` where an AC applies.

**Priority:** P1 = needed for the brief and the ACs · P2 = important · P3 = optional / extension.
**Parallel** = can be done independently of other tasks in the same "wave" (see §13).

---

## M1 — Project setup and configuration
| ID | Task | Req | Spec | TCs | Files | Deps | Definition of Done | Pri |
|---|---|---|---|---|---|---|---|---|
| T-01 ✅ | Maven project: Java 21, picocli, Jackson, JUnit 5, shade plugin (main class `com.actiontrack.cli.ActionTrackCli`, final name `actiontrack`) | C-01 | §1.1 | — | `pom.xml` | — | `mvn -q -o package` builds `target/actiontrack.jar` | P1 |
| T-02 ✅ | Launcher scripts + `.gitignore` (`target/`, `.actiontrack/`, `people.json`) + `people.example.json` | C-01, FR-38 | §3.2 | — | `actiontrack.cmd`, `actiontrack`, `.gitignore`, `people.example.json` | T-01 | `actiontrack --help` runs from the repo root | P1 |
| T-03 ✅ | picocli root command with global options `--store`, `--today`, `--people`, `-v`, `-q`, plus env fallbacks (`ACTIONTRACK_STORE`, `ACTIONTRACK_PEOPLE`) and empty sub-command stubs | FR-39, FR-40, FR-41 | §2.0, plan §15 | TC-C-39, TC-C-40, TC-I-30 | `cli/ActionTrackCli.java`, `cli/*Command.java` | T-01 | `--help` lists 5 commands. An unknown command exits 2. | P1 |
| T-04 ✅ | Shared test fixtures: copy `notes/` to `@TempDir`, TODAY = 2026-10-15, temp store, helper `run(String... argv)` capturing stdout/stderr/exit code | NFR-09 | plan §14 | all | `src/test/java/com/actiontrack/TestSupport.java` | T-03 | A sample test using the helper passes | P1 |

## M2 — Data models and persistence
| ID | Task | Req | Spec | TCs | Files | Deps | Definition of Done | Pri |
|---|---|---|---|---|---|---|---|---|
| T-05 ✅ | Records + enums for Note, Mention, Item, Person, IngestReport, Warning, Draft. `Item` holds a mutable mention list and derived fields. | FR-06 | §5.3, §10 | — | `model/*.java` | T-01 | Compiles. Jackson round-trips an `Item` unchanged. | P1 |
| T-06 ✅ | Exception hierarchy with `(exitCode, httpStatus, code)` | FR-16, FR-24, FR-27, FR-45 | §11, §16.8 | TC-C-41 | `error/*.java` | T-01 | Each class maps to the codes in the spec tables | P1 |
| T-07 ✅ | `JsonStore.load`: missing → empty. Bad JSON or wrong `schema_version` → `StoreCorruptException` (file untouched). | FR-16, FR-41 | §10 | TC-U-84, TC-U-85, TC-C-08 | `store/JsonStore.java`, `JsonStoreTest.java` | T-05, T-06 | Tests green | P1 |
| T-08 ✅ | `JsonStore.save`: sorted keys, 2-space indent, trailing newline, write `.tmp` → `Files.move(ATOMIC_MOVE, REPLACE_EXISTING)`. `updated_at` = today. | NFR-04, NFR-05 | §10 | TC-U-83, TC-U-86 | same | T-07 | A save failure leaves the old file intact. Two saves are byte-identical. | P1 |

## M3 — Markdown meeting notes parser
| ID | Task | Req | Spec | TCs | Files | Deps | Definition of Done | Pri |
|---|---|---|---|---|---|---|---|---|
| T-09 ✅ | `NoteReader.classify`: extension, empty/whitespace, > 1 MiB, NUL bytes / invalid UTF-8 (strict `CharsetDecoder`), BOM strip, CRLF → LF | FR-01, FR-09, BR-23 | §4.1, §3.1 | TC-U-01…09 | `parser/NoteReader.java`, `NoteReaderTest.java` | T-06 | Reasons match the fixed set. `scratch.md` → `not text / binary`. | P1 |
| T-10 ✅ | `MeetingDates.parse`: ISO, `d MMMM yyyy`, `EEEE, d MMMM yyyy`, `MMMM d, yyyy`, `d MMM yyyy` (strict, English locale), weekday-mismatch warning | FR-03 | §7.1 | TC-U-12…14 | `dates/MeetingDates.java`, `MeetingDatesTest.java` | T-05 | `2026-02-30` and `sometime last week` rejected | P1 |
| T-11 ✅ | `NoteParser.parseHeader`: front matter (`---`, `key: value`, `[a, b]`) or plain header in the first 15 non-blank lines / before the first `## `. Title fallback, attendee clean-up. | FR-02, FR-09, FR-10 | §3.1, §4.1, §4.2 | TC-U-10, 11, 15…18, TC-B-05 | `parser/NoteParser.java`, `NoteParserTest.java` | T-09, T-10 | untitled → missing header. 09-23 → valid + `no_attendees`. | P1 |
| T-12 ✅ | Body state machine `{NORMAL, FENCE, COMMENT}`. Skip quote and table lines. Warn on `ACTION:` and table rows. | FR-05 | §4.3 | TC-U-21…26 | same | T-11 | Security-review and incident-review fake tasks are not extracted | P1 |

## M4 — Action item extraction and owner resolution
| ID | Task | Req | Spec | TCs | Files | Deps | Definition of Done | Pri |
|---|---|---|---|---|---|---|---|---|
| T-13 ✅ | Checkbox regex (`-`/`*`/`+`, any indent, `[ ]`/`[x]`/`[X]`). Near-miss rejection. Empty-text warning. Emits raw mentions with file and line. | FR-04, FR-06, BR-06 | §5.1, §5.3 | TC-U-19, 20, 27, 28 | `parser/NoteParser.java` | T-12 | Parametrised tests green | P1 |
| T-14 ✅ | `OwnerParser`: handle `@x:`, `A & B` / `A and B`, `(with X)`, `Name I.`, placeholders, none → unowned. The first ` to ` after the owner splits the task. | FR-07, BR-10a, BR-10b | §6.1 | TC-U-29, 31…35, 42…44 | `owners/OwnerParser.java`, `OwnerParserTest.java` | T-05 | All grammar rows pass | P1 |
| T-15 ✅ | `PeopleDirectory`: built from all attendees. Resolve a token: initial → attendees → directory. Returns resolved / ambiguous / unknown + warnings. | BR-07, BR-08, BR-09 | §6.2, §6.3 | TC-U-30, 36…41 | `owners/PeopleDirectory.java`, `PeopleDirectoryTest.java` | T-14 | Priya/Rahul tables pass. Never guesses. | P1 |
| T-16 ✅ | `PeopleDirectory.lookup(name)` for `--owner` / `followup`: full name, then unique first name, else Ambiguous (4) or NotFound (3) | FR-18, FR-31 | §6.5 | TC-C-10…13, TC-C-31, 32 | same | T-15 | Exit codes match | P1 |

## M5 — Due date resolution
| ID | Task | Req | Spec | TCs | Files | Deps | Definition of Done | Pri |
|---|---|---|---|---|---|---|---|---|
| T-17 ✅ | Rule table `List<Rule(Pattern, BiFunction<Matcher, LocalDate, LocalDate>)>`: ISO, `d Mon`, `Mon d(st)`, weekday + date, year rollover (> 183 days) | BR-10 | §7.3 | TC-U-45…47, 57, 62 | `dates/DueDateResolver.java`, `DueDateResolverTest.java` | T-05 | Absolute-date tests green | P1 |
| T-18 ✅ | Relative rules: weekday (strictly after M), `next <weekday>`, `this <weekday>`, today/EOD/tomorrow, end of week / next week / month / `<Month>`, `mid-<Month>`, `by <Month>` | BR-11, BR-12, BR-13, BR-14 | §7.3 | TC-U-48…55 | same | T-17 | Includes the month, year and leap boundaries | P1 |
| T-19 ✅ | Trigger scan right-to-left (`by`, `due`, `on`, `before`, `from`, `until`). `from` → due_note only. `for` is never a trigger. Unresolved → warning. Task text cleanup. | FR-08, BR-14, BR-15, BR-18 | §7.2 | TC-U-56, 58…61, 63, 64, TC-R-05 | same | T-18 | `by 10% — proposal by 2026-10-09` → due 10-09 | P1 |

## M6 — Duplicate detection
| ID | Task | Req | Spec | TCs | Files | Deps | Definition of Done | Pri |
|---|---|---|---|---|---|---|---|---|
| T-20 ✅ | `Normalizer`: NFKC, lower-case, punctuation → space, stop-words, collapse. Owner key prefixes (`?`, `-`, `!`). | BR-01, BR-02 | §8.1, §8.2 | TC-U-65…68 | `dedupe/Normalizer.java`, `NormalizerTest.java` | T-05 | Equivalence and non-equivalence tables pass | P1 |
| T-21 ✅ | ID allocation: SHA-1 hex prefix 6 → 8 → 10 on collision. Existing IDs are kept. | FR-15 | §8.2 | TC-U-69, 70 | `dedupe/Merger.java` | T-20 | Deterministic across runs | P1 |
| T-22 ✅ | `Merger.merge`: replace each re-ingested file's mentions, dedupe on (file, line), `derive()` = latest status / latest dated due / latest task, orphan flag | FR-12, FR-13, FR-14, BR-03, BR-04, BR-06 | §8.3 | TC-U-71…77, TC-I-21, 22, 26, 27 | `dedupe/Merger.java`, `MergerTest.java` | T-21 | Re-merging the same input changes nothing | P1 |
| T-23 ✅ | `StatusRules`: stored status (manual done vs a newer `[ ]`), effective status with `today`, filter semantics | BR-05, BR-16, BR-17, BR-18, FR-19 | §9 | TC-U-78…82 | `dedupe/StatusRules.java`, `StatusRulesTest.java` | T-05 | Boundary dates pass | P1 |

## M7 — Ingest command
| ID | Task | Req | Spec | TCs | Files | Deps | Definition of Done | Pri |
|---|---|---|---|---|---|---|---|---|
| T-24 ✅ | `ActionTrackService.ingest(folder, today)`: list files (non-recursive), classify, pass 1 directory, pass 2 in date order, per-file and per-line try/catch, merge, single save, build `IngestReport` | FR-01, FR-11, FR-12, FR-14, FR-16, BR-22, NFR-01 | §1.3, §11 | TC-I-01…19, 21…28, TC-I-24, 25 | `service/ActionTrackService.java`, `IngestServiceTest.java` | T-08, T-13, T-16, T-19, T-22 | AC-01…AC-15 integration tests pass on `notes/` | P1 |
| T-25 ✅ | `IngestCommand` + text/`--json`/`-q`/`-v` report rendering. Folder validation (exit 2). | FR-11, FR-16 | §2.1, §12 | TC-C-01…08 | `cli/IngestCommand.java`, `cli/Render.java` | T-24 | Output matches spec §2.1 | P1 |
| T-26 | Read-only notes guarantee (hash before/after) and the CRLF variant | C-05, FR-02 | §14 | TC-I-29, TC-R-07 | test only | T-24 | Green | P2 |

## M8 — List command and filters
| ID | Task | Req | Spec | TCs | Files | Deps | Definition of Done | Pri |
|---|---|---|---|---|---|---|---|---|
| T-27 ✅ | `service.list(owner, status, dueBefore, today)`: AND filters, sort (due, undated last, owner, id) | FR-17…FR-21, FR-23, FR-25 | §2.2, §9 | TC-C-09…11, 14, 16, 18, 19, 21…23 | `ActionTrackService.java`, `ListServiceTest.java` | T-23, T-24 | Filters correct on `notes/` | P1 |
| T-28 ✅ | `ListCommand`: option validation (status enum, case-insensitive, ISO dates → exit 2), table rendering (OVERDUE, ambiguous, unowned, multi-owner), `--json` | FR-22, FR-24 | §2.2 | TC-C-12, 13, 15, 17, 20, TC-N-04 | `cli/ListCommand.java`, `cli/Render.java` | T-27 | Error texts and exit codes per spec | P1 |

## M9 — Done command
| ID | Task | Req | Spec | TCs | Files | Deps | Definition of Done | Pri |
|---|---|---|---|---|---|---|---|---|
| T-29 ✅ | `service.markDone(id, today)`: case-insensitive, prefix ≥ 4, ambiguous prefix → exit 2, unknown → 3, already done → no-op | FR-26, FR-27, FR-28 | §2.3 | TC-C-24…29, TC-N-05 | `ActionTrackService.java`, `DoneServiceTest.java` | T-24 | Tests green | P1 |
| T-30 ✅ | `DoneCommand` + survival across re-ingest | FR-29, BR-05 | §2.3, §9 | TC-I-23, TC-E-07 | `cli/DoneCommand.java` | T-29 | AC-24…AC-27 pass | P1 |

## M10 — Gmail MCP integration and followup command
| ID | Task | Req | Spec | TCs | Files | Deps | Definition of Done | Pri |
|---|---|---|---|---|---|---|---|---|
| T-31 ✅ | `EmailComposer`: subject, body sections, sort, `(with X)`, CR/LF stripping | FR-32, BR-20 | §13.4 | TC-U-87…89, TC-P-02 | `followup/EmailComposer.java`, `EmailComposerTest.java` | T-23 | Karan's dry run = 9 items, 5 overdue | P1 |
| T-32 ✅ | `service.followup`: owner lookup, open and overdue items only (excluding ambiguous and unowned), recipient from `people.json` or `--to` (validated), "nothing to follow up" | FR-30, FR-31, FR-34, FR-38, BR-21 | §2.4, §13.2 | TC-C-31…37, TC-N-03 | `ActionTrackService.java` | T-16, T-31 | Exit codes 0/2/3/4 per spec | P1 |
| T-33 ✅ | `DraftSender` interface (`createDraft` only) + `DryRunSender` + `OutboxSender` (`.actiontrack/outbox/<yyyymmdd>-<slug>.json`, relay instructions) | FR-33, FR-35, FR-36, BR-19 | §13.3 | TC-C-30, TC-G-01, TC-G-12 | `followup/*Sender.java` | T-32 | Dry run has zero side effects. Outbox JSON valid. | P1 |
| T-34 ✅ | `FollowupCommand` incl. `--confirm <file> --draft-id <id>` (records the draft ref, missing file → 3) | FR-36 | §2.4, TD-02 | TC-G-13 | `cli/FollowupCommand.java` | T-33 | AC-28, AC-31…AC-33 pass | P1 |
| T-35 ✅ | Never-send guard: draft-tool allow-list + a JUnit test scanning `src/main` for send calls | NFR-03, BR-19 | §13.3 | TC-G-09, 10, 11, TC-R-09 | `followup/ToolPolicy.java`, `NeverSendTest.java` | T-33 | Test fails if a `send` API appears | P1 |
| T-36 | **Manual** relay via the Claude Code Gmail connector to a test mailbox + Sent audit | FR-33, AC-29 | §13.3 | TC-G-02, 06, 15 | — | T-34 | 1 draft in Drafts, Sent unchanged | P2 |
| T-37 | `McpSender` (stdio JSON-RPC client over `ProcessBuilder`, 30 s timeout, auth-error mapping) | FR-37 | §13.3 | TC-G-03…05, 07, 08, 14 | `followup/McpSender.java`, fake server script in tests | T-35 | Fake-server tests pass | P3 |

## M11 — Error handling and reporting
| ID | Task | Req | Spec | TCs | Files | Deps | Definition of Done | Pri |
|---|---|---|---|---|---|---|---|---|
| T-38 | picocli `IExecutionExceptionHandler`: `ActionTrackException` → message + exit code. Other exceptions → `internal error` + exit 1, stack trace only with `-v`. Parameter errors → exit 2. | NFR-01, NFR-06, FR-24 | §2.0, §11 | TC-C-41, TC-N-02 | `cli/ActionTrackCli.java` | T-06 | No stack trace without `-v` | P1 |
| T-39 | Warning catalogue + report truncation (20 + `… and N more`) | FR-11 | §12 | TC-C-01, TC-C-07 | `cli/Render.java` | T-25 | Matches spec §12 codes | P2 |
| T-40 | `ApiServer` + `ServeCommand`: routes, bearer auth, validation, error envelope, loopback bind, notes-root confinement | FR-42…FR-47 | §16 | TC-I-31…42, TC-P-05, TC-B-03, 04 | `api/ApiServer.java`, `cli/ServeCommand.java`, `ApiServerTest.java` | T-29, T-32 | API tests pass | P3 |

## M12 — Testing and final validation
| ID | Task | Req | Spec | TCs | Files | Deps | Definition of Done | Pri |
|---|---|---|---|---|---|---|---|---|
| T-41 | End-to-end positive, negative, boundary and edge suites | all | — | TC-P-01…04, TC-N-01…05, TC-B-01, 02, TC-E-01…06 | `src/test/java/.../e2e/*Test.java` | T-34 | Green | P1 |
| T-42 | Golden snapshot `list --json --today 2026-10-15` + ID stability | NFR-05, FR-15 | §10 | TC-R-02, TC-R-03 | `src/test/resources/golden/list.json` | T-41 | Snapshot committed | P2 |
| T-43 | Performance check (ingest < 2 s, list of 10k items < 1 s) and a long-note test | NFR-02 | — | TC-I-19, TC-I-20 | test | T-41 | Within limits | P3 |
| T-44 ✅ | Smoke run on `notes/` + README (install, usage, design summary, limitations, deferred items) | — | — | TC-R-01 | `README.md` | T-41 | `mvn -o verify` green. Real output pasted in the README. | P1 |
| T-45 | Final `/export`, commit, push to the remote with all `exports/` | C-03 | — | — | `exports/*` | T-44 | Pushed. The remote shows code + all exports. | P1 |

---

## 13. Execution Order and Parallelism
| Wave | Tasks | Independent within the wave? |
|---|---|---|
| 1 | T-01 → T-02, T-03 → T-04 | sequential (scaffold) |
| 2 | T-05, T-06 | yes |
| 3 | **T-07/T-08** (store) · **T-09** (reader) · **T-10** (meeting dates) · **T-14** (owner grammar) · **T-17** (due dates) · **T-20** (normaliser) · **T-23** (status rules) | **yes: all 7 are pure and independent** |
| 4 | T-11 → T-12 → T-13 · T-15 → T-16 · T-18 → T-19 · T-21 → T-22 | three independent chains |
| 5 | T-24 → T-25, T-26 | sequential (needs everything above) |
| 6 | T-27 → T-28 · T-29 → T-30 · T-31 → T-32 → T-33 → T-34 → T-35 | three independent chains |
| 7 | T-38, T-39 | yes |
| 8 | T-41 → T-42, T-43 → T-44 → T-45 | sequential |
| Optional | T-36 (manual), T-37 (MCP), T-40 (API) | yes, each independent |

**Critical path (P1 only):** T-01 → T-05 → T-09 → T-11 → T-12 → T-13 → T-24 → T-25 → T-27 → T-28 → T-29 → T-31 → T-32 → T-33 → T-34 → T-38 → T-41 → T-44 → T-45.

**Time-box fallback:** if time runs out, stop after T-34 + T-38 and go straight to T-44/T-45. The brief's four commands are then complete. Deferred items (T-36, T-37, T-39, T-40, T-42, T-43) are listed in the README.

## 14. Recommended First Task
**T-01: Maven project setup.** It has no dependencies, everything else needs it, and it is verifiable in one command (`mvn -q -o package` produces `target/actiontrack.jar`, offline, from cached artifacts). T-02 and T-03 follow straight on, so after wave 1 `actiontrack --help` works.

**Awaiting approval** to start T-01.
