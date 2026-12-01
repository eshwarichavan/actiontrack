# ActionTrack — Code Review

| | |
|---|---|
| Date | 2026-12-01 |
| Commit | `5f485cb` · Java 17, 23 main classes (~1 900 LOC), 5 test classes (51 tests, all passing) |
| Reviewer stance | Senior engineer. Findings are verified by reading the code, and the High ones by reproducing them (§3). |
| Code changes | Fixes applied on 2026-12-01 (see §6). Spec decisions TD-13…TD-16. |

**Severity:** Critical = data loss, security breach or sending email · High = wrong results or lost user state on realistic input · Medium = an incorrect edge case, robustness gap or spec deviation · Low = quality / maintainability.

## 1. Overall assessment
| Area | Rating | Comment |
|---|---|---|
| Code quality / readability | Good | Small classes, requirement IDs in Javadoc, no framework magic. A few clever bits (subject parsing, `startsWith("t")`). |
| Separation of concerns | Good | `cli → service → domain`. CLI has no business rules. Domain classes are pure apart from `NoteReader` and `JsonStore`. |
| Error handling | Good | One exception type with exit codes. Per-file and per-line boundaries. No stack traces without `-v`. One misclassification (M-6) and one missing output path (H-3). |
| Input validation | Good | Dates, enums, ID length, email shape and CR/LF are all validated. |
| Data consistency | **Weak** | Item identity depends on the people directory, which grows over time (H-1). |
| Duplicate detection | Good on the sample, with one design flaw (H-1) and one key-collision edge case (M-4) |
| Date parsing | Good for the listed phrases. **Fragile to trailing words** (M-1). |
| Security | Good | No credentials, no network, no YAML/eval. PII files git-ignored. Header injection guarded. |
| Gmail integration | Safe but incomplete | Draft-only by construction. Outbox overwrite risk (M-2). Failure path incomplete (H-3). |
| Test coverage | Partial | Acceptance criteria are well covered. Unit coverage is thin for the parser, store, merger and status rules (M-8). |
| Performance | Adequate | 36 files in 1.4 s including JVM start-up. Linear algorithms. 1 MiB cap per file. |
| Maintainability | Good | The date rule table and owner grammar are easy to extend. Public mutable model fields are the main weakness (M-9). |

**No Critical findings.** There is no send path anywhere: `DraftSender` exposes only `createDraft`, there are no mail, SMTP or HTTP libraries on the classpath, and `grep` for send APIs in `src/main` is clean.

## 2. Findings

### High
| ID | File | Finding | Recommended fix |
|---|---|---|---|
| **H-1** | `service/ActionTrackService.java:98`, `dedupe/Normalizer.java:31-52`, `dedupe/Merger.java:46-64` | **Item identity changes when the people directory grows.** Owners are re-resolved on every ingest against a directory that includes newly seen attendees. A previously unknown or unique `Sam` can become `Sam Smith` or ambiguous, so the dedupe key changes, a **new item with a new ID** is created, and the old item becomes orphaned **with its manual `done` and draft records**. Result: completed work reappears as open, and duplicate follow-ups are possible. *Reproduced in §3-B.* | Make identity stable across re-resolution. In `Merger`, when a re-ingested `(file, line)` mention moves to a new key, **carry over the old item's ID, `manualDoneOn` and `drafts`** (re-key in place) instead of orphaning it. Add a regression test (TC-I-21 variant). |
| **H-2** | `parser/NoteParser.java:70-95` | **Header scan lets later `Date:` / `Attendees:` lines overwrite the real header.** The plain-header loop scans up to 15 non-blank lines (until `## `) and *re-assigns* `dateRaw` / `attendeesRaw` each time. A prose or checkbox-adjacent line such as `Date: 2025-01-01 was the old plan` replaces the real date, so **the whole note is skipped**. `bodyStart = last + 1` also skips any checkboxes that appear before that line. *Reproduced in §3-A.* | Accept only the **first** occurrence of each key. End the header block at the first line that is neither `# …` nor a known `key:` line. Set `bodyStart` to that line. Add tests for notes without `##` sections. |
| **H-3** | `cli/FollowupCommand.java:62` | **FR-37 / AC-34:** when the draft transport fails (`ConnectorException` from `DraftSender.Outbox`), the composed email is **not printed**, so the user loses the draft. | Catch the exception around `createDraft` (in the service or command), print To / Subject / body, then rethrow so the exit code is 1. Test with a failing sender. |
| **H-4** | (missing) `src/test/.../NeverSendTest.java` | **AC-30 / T-35:** the most important safety property has no automated guard, so a future change could add a send path unnoticed. | Add a test that (a) asserts `DraftSender` declares exactly one method, `createDraft`, by reflection, and (b) scans `src/main/java` for `send(Message\|Email)\|messages\.send\|smtp\|javax\.mail\|jakarta\.mail`. |

### Medium
| ID | File | Finding | Recommended fix |
|---|---|---|---|
| M-1 | `dates/DueDateResolver.java:73`, `:107-120` | The due phrase must match **to the end of the text**. `by Friday please`, `by Friday (tentative)` and `by Friday EOD` all give no due date (only a warning), so the item is never overdue. | Try the **longest matching prefix** of the phrase (shrink word by word). Keep the remaining words in the task. Add test rows. |
| M-2 | `followup/DraftSender.java:49` | The outbox file is named `<yyyymmdd>-<owner>.json`. A second `followup` for the same owner on the same day **silently overwrites** the first. If the first was already relayed, the record and the Gmail draft drift apart. | Refuse to overwrite (exit 2 with a hint) or append a sequence/time suffix. Write with `CREATE_NEW`. |
| M-3 | `store/JsonStore.java:74-79` | No `fsync` before the atomic move (spec §10 requires flush + fsync), and a fixed tmp name. A power loss can leave an empty store, and two concurrent runs clobber each other's tmp file. | Write through `FileChannel` + `force(true)`, and use `Files.createTempFile(dir, "store", ".tmp")`. |
| M-4 | `dedupe/Normalizer.java:40-46`; `service/ActionTrackService.java:199, 254` | For a multi-owner item with one ambiguous token, the key keeps **only the candidates** and drops the resolved co-owner. `Anita & Priya to sync` and `Sam & Priya to sync` would **merge**. The resolved co-owner (Anita) also never sees the item in `list --owner` or `followup`. | Key = sorted resolved names + `?candidates`. Let `list --owner` match resolved co-owners of ambiguous items, but still exclude them from follow-ups (BR-21). |
| M-5 | `parser/NoteParser.java:148-157` | `<!--` inside inline code (`` `<!--` ``) or prose opens a comment that is never closed, so **every later checkbox is silently dropped**. | Ignore `<!--` inside backticks. At EOF, if a comment is still open, emit a warning `unclosed_comment` (and treat it like an unclosed fence). |
| M-6 | `parser/NoteReader.java:34`; `service/ActionTrackService.java:92` | An unreadable file (permissions, locked) is reported as `internal parse error: ActionTrackException`, which is misleading. | Throw `MalformedNoteException("unreadable file", e.getMessage())` and add it to the BR-23 reason set. |
| M-7 | `cli/FollowupCommand.java:68` | The overdue count is **parsed back out of the subject string** with a regex. That's fragile coupling to presentation text. | Return `overdueCount` in `FollowupResult` (or a `Draft` field) from `EmailComposer`. |
| M-8 | `src/test/**` | Missing unit tests: parser state machine (TC-U-21…27), `NoteReader` (CRLF, BOM, invalid UTF-8, 1 MiB), `JsonStore` atomicity/corrupt/unknown schema, `StatusRules` D-04 reopen, `Merger` collision / edited note / order, **large-file performance (TC-I-19)**. | Add `NoteParserTest`, `NoteReaderTest`, `JsonStoreTest`, `StatusRulesTest`, `MergerTest` and one generated ~900 KB note test. |
| M-9 | `model/Item.java`, `model/Mention.java` | Public mutable fields. Any layer can change derived fields (`notesStatus`, `due`) so they drift from `mentions`. | Keep Jackson-friendly classes, but make fields private with getters. Only `Merger.derive` and `markDone` mutate them. Or convert `Mention` to a record. |

### Low
| ID | File | Finding | Recommended fix |
|---|---|---|---|
| L-1 | `service/ActionTrackService.java:199, 210, 254`; `followup/EmailComposer.java:19` | Duplicate code: the "resolved owner contains person" filter appears twice, and the `"9999-99-99"` undated sort sentinel twice | Extract `ItemQueries.ownedBy(person)` and `ItemQueries.BY_DUE` |
| L-2 | `cli/Render.java:18-19` | `TASK_WIDTH = 48` and `MAX_WARNINGS = 20` are hard-coded. The spec says truncate to the terminal width. | Read the `COLUMNS` env var with fallback 120. Make the warning limit a constant documented in spec §12. |
| L-3 | `cli/BaseCommand.java:34` | `today()` calls `LocalDate.now()` on each call (invoked twice in `list`). Around midnight the filter and the rendering can disagree. | Resolve `today` once per command |
| L-4 | `dates/DueDateResolver.java:92` | `word.startsWith("t")` is an obscure way to say `till` | Use an explicit `Set.of("by","due","before","until","till")` |
| L-5 | `dates/DueDateResolver.java:29` | `RULES` is a mutable static `ArrayList` | Build the list, then freeze it with `List.copyOf` |
| L-6 | `dedupe/Merger.java:118` | On a hash-prefix collision, which key gets 6 vs 8 characters depends on ingest order on a fresh store | Document it (TD-05), or always use 8 characters |
| L-7 | `dedupe/Merger.java:59` | `merged` counts every mention added to an existing key, including re-ingested ones. The report label says "merged into existing". | Rename to `mentions_matched`, or count only cross-file merges |
| L-8 | `service/ActionTrackService.java:313` | Duplicate names in `people.json`: the last one wins silently | Warn on duplicates |
| L-9 | `pom.xml:24` | picocli 4.1.4 (2019) pinned for offline builds | Upgrade to 4.7.x when the network is available. Re-run the tests. |
| L-10 | `dedupe/StatusRules.java`, `followup/EmailComposer.java` | A hand-edited store with an invalid date string leads to `DateTimeParseException`, so "internal error" (exit 1) | Validate dates in `JsonStore.load` and report `STORE_CORRUPT` with the field |
| L-11 | `service/ActionTrackService.java:73` | `ingest <file>` says "folder not found" | Separate the not-found and not-a-directory messages |
| L-12 | `service/ActionTrackService.java:76` | Symbolic links in the notes folder are followed, so they can read files outside it | Skip non-regular files (`Files.isRegularFile(p, NOFOLLOW_LINKS)`) and report them as ignored |

## 3. Reproductions (High findings)
```
A) H-2: note with a later "Date:" prose line
   # Meeting: A / Date: 2026-10-01 / Attendees: Sam Okafor
   - [ ] Sam to ship the build by Friday please
   Date: 2025-01-01 was the old plan
   $ actiontrack ingest a/   →  0 notes, 1 skipped (date overwritten → "missing or unparseable date"), item lost

B) H-1: directory growth changes identity and loses the manual done
   1.md (09-23, no attendees): "- [ ] Sam to rotate the staging credentials"   → item 4ec25d (owner "Sam?", unknown)
   $ actiontrack done 4ec25d                                                    → done
   add 2.md (09-24, Attendees: Sam Smith) and re-ingest
   $ actiontrack list
   4ec25d  done  Sam?       rotate the staging credentials  (orphaned)
   9ea389  open  Sam Smith  rotate the staging credentials  1.md        ← same task, reopened under a new ID
```

## 4. Checklist items
| Item | Result |
|---|---|
| Hardcoded values | L-2. Paths and defaults are configurable through flags and env vars. Constants are named. |
| Unnecessary complexity | Low. 9 packages, no DI framework, no reflection. `Records` holder class is slightly unusual but fine. |
| Duplicate code | L-1 |
| Unhandled exceptions | None reach the user as stack traces. L-10 maps to a generic internal error. |
| Incorrect assumptions | H-1 (the directory is stable), H-2 (only header lines start with `Date:`), M-1 (the due phrase ends the line) |
| Security | No credentials. No network. Front matter parsed without YAML. CR/LF stripped. Owner slug sanitised. Symlinks followed (L-12). PII in `.actiontrack/` and `people.json` is git-ignored. |
| Missing tests | H-4, M-8 |
| Spec deviations | H-3 (FR-37), M-3 (§10 fsync), L-2 (§2.2 terminal width), HTTP API (FR-42…47) and `--sender mcp` not built, Java 17 instead of 21 (documented) |
| Performance (30+ large files) | `ingest notes` takes 1.4 s including about 0.5 s JVM start-up. `Merger.dropMentionsFrom` is O(items × mentions) and the due-trigger scan is O(triggers × line length). Fine at the expected scale, with a 1 MiB cap per file. No large-file test yet (M-8). |

## 5. Suggested fix order (after approval)
1. **H-2**, **H-1**: correctness and state loss, each with regression tests (about 40 min)
2. **H-3**, **H-4**: FR-37 output and the never-send guard (about 20 min)
3. **M-1**, **M-2**, **M-3**, **M-4**, **M-5**, **M-6**: robustness (about 60 min)
4. **M-8**: unit test gaps (about 40 min)
5. **M-7**, **M-9**, Low items: refactors (about 45 min)

## 6. Resolution (2026-12-01)
`mvn -o clean package` gives **70 tests, 0 failures** (51 before, plus 19 new). Results on the sample `notes/` are unchanged: 31 notes, 90 items, Karan 9 open / 5 overdue.

| ID | Status | Fix | Test |
|---|---|---|---|
| H-1 | ✅ Fixed | `Merger.reconcile()` re-keys the emptied old item, so it keeps its ID, manual done and drafts (TD-13) | `ReviewFixesTest.h1_*` |
| H-2 | ✅ Fixed | The first `#`/`Date:`/`Attendees:` wins, and the header ends at the first other line (TD-14) | `ReviewFixesTest.h2_*` |
| H-3 | ✅ Fixed | `DraftFailedException` carries the draft. The CLI prints it and exits 1. | `ReviewFixesTest.h3_*` (2) |
| H-4 | ✅ Fixed | `NeverSendTest`: reflection (only `createDraft`), source scan, no mail libraries | `NeverSendTest` (3) |
| M-1 | ✅ Fixed | Longest resolvable prefix for deadline triggers. Leftover words stay in the task (TD-15). | `ReviewFixesTest.m1_*`, `h2_*` |
| M-2 | ✅ Fixed | Outbox written with `CREATE_NEW`, using `-2`, `-3` suffixes | `ReviewFixesTest.m2_*` |
| M-3 | ✅ Fixed | Unique temp file + `FileChannel.force(true)` before the atomic move | `ReviewFixesTest.m3_*` |
| M-4 | ✅ Fixed | Ambiguous key includes resolved co-owners. `list --owner` matches them. Follow-ups still exclude them. | `ReviewFixesTest.m4_*` |
| M-5 | ✅ Fixed | `<!--` inside inline code is ignored. An unclosed comment gives warning `unclosed_comment`. | `ReviewFixesTest.m5_*` |
| M-6 | ✅ Fixed | New skip reason `unreadable file` | code review (permission errors can't be reproduced in a portable test) |
| M-7 | ✅ Fixed | `Draft.overdueCount()`. No more parsing of the subject. | covered by `h3_*` |
| M-8 | ◐ Partly | `CoreUnitTest` adds reader, CRLF/BOM, size cap, state machine, store, status-rule tests. Still missing: ID-collision and large-file performance tests. | `CoreUnitTest` (6) |
| M-9 | ⏸ Deferred | Public model fields: a refactor with no behaviour change | — |
| L-3 | ✅ Fixed | `today` resolved once per command | — |
| L-4, L-5 | ✅ Fixed | `DEADLINE_WORDS` set. Immutable `RULES`. | — |
| L-11 | ✅ Fixed | "not a folder" vs "folder not found" | `ReviewFixesTest.l11_*` |
| L-12 | ✅ Fixed | Symlinks and non-regular files are ignored (`not a regular file`) | code review (symlinks need admin rights on Windows) |
| L-1, L-2, L-6…L-10 | ⏸ Deferred | Cosmetic / documentation | — |
