# ActionTrack — Specification Compliance Report

| | |
|---|---|
| Date | 2026-12-01 |
| Commit reviewed | `5f485cb` (branch `eshwari/test-changes`) |
| Compared against | requirements.md, spec.md v1.1, test-cases.md, implementation-plan.md, tasks.md |
| Automated suite | `mvn -o clean package` → **51 tests, 0 failures, 0 errors, BUILD SUCCESS** (AcceptanceTest 11 · DueDateResolverTest 31 · OwnerResolutionTest 7 · BuildSmokeTest 2) |
| Manual CLI checks | 30+ commands run against `notes/` and fixtures, with `--today 2026-10-15` (evidence below) |
| Code changes in this review | **None** |

**Legend:** PASS = verified (automated test or CLI run) · PASS (manual) = verified by a CLI run only, no automated test · FAIL = not implemented or wrong · NOT TESTED = implemented but not verified.

## 1. Summary — the 12 questions

| # | Question | Verdict | Evidence |
|---|---|---|---|
| 1 | Every functional requirement implemented? | **No: 40 of 47.** FR-42…FR-47 (HTTP API) are not built. FR-37 is partial. | §2 |
| 2 | Business rules respected? | **Yes, all 23.** BR-05 and part of BR-14 are implemented but not unit-tested. | §3 |
| 3 | Acceptance criteria satisfied? | **29 of 34 PASS.** AC-29 not tested (needs a real Gmail account). AC-30 passes manually but has no automated test. AC-34 FAIL. AC-17 partly tested. | §4 |
| 4 | CLI commands working? | **Yes.** `ingest`, `list`, `done` and `followup` all work, with correct exit codes 0/1/2/3/4. | §6 |
| 5 | Filters working? | **Yes.** `--owner` (full name, unique first name, ambiguous → 4, unknown → 3), `--status` (case-insensitive, open includes overdue), `--due-before` (strict, undated excluded), and combinations of them. | AC-16…AC-23 |
| 6 | Duplicate detection reliable? | **Yes on the sample.** 23 duplicate mentions merged. Status and due date come from the right mention. Re-ingest leaves the store byte-identical. Rewordings stay separate by design (D-03). | AC-07…AC-10 |
| 7 | Missing owners and due dates handled? | **Yes.** 5 unowned items are listed but never followed up. Undated items are never overdue. | AC-15, AC-20 |
| 8 | Ambiguous owners resolved safely? | **Yes.** The 6 ambiguous Priya/Rahul cases are flagged, never guessed, and excluded from follow-ups. `Priya N.`/`Priya S.` resolve by initial. | AC-11…AC-13 |
| 9 | Malformed notes skipped without crashing? | **Yes.** Empty, binary, no-header and bad-date files are skipped with their reasons. The `.txt` file is ignored. Exit 0. | AC-01…AC-03 |
| 10 | Gmail draft creation working? | **Partly.** The outbox draft is created and `--confirm` records the ID (tested). **Creating the real Gmail draft has not been verified end to end.** The Gmail connector isn't authenticated in this session, and `--sender mcp` isn't built. | §5 |
| 11 | Any possibility of sending email? | **None in the code.** `DraftSender` has only `createDraft`. A search of `src/main` finds no send, SMTP or mail-library calls. The remaining risk is in the process: the person or agent relaying an outbox file could send it by hand. | §5 |
| 12 | Appropriate tests implemented? | **Partly.** Every acceptance criterion except AC-29, AC-30 and AC-34 has an automated test. About 60 of the 219 specified test cases are automated. Several unit-level areas aren't tested directly (§7). | §7 |

## 2. Functional Requirements

| Req | Expected | Actual | Test case | Result | Gap |
|---|---|---|---|---|---|
| FR-01 | Scan `.md` (case-insensitive). Ignore others. | 36 scanned, `.txt` ignored | TC-I-01, AcceptanceTest.ac01to04 | PASS | — |
| FR-02 | Plain header + front matter | Both parsed (09-16, 09-30 front matter) | TC-U-10/11, ac06 (finance/offsite) | PASS | No direct parser unit test |
| FR-03 | Meeting-date formats | ISO, `9 September 2026`, `Monday, 14 September 2026` | DueDateResolverTest.tcU12to14 | PASS | — |
| FR-04 | `-`/`*`/`+`, nested, `[x]`/`[X]` | Items from `*`, `+`, nested, `[X]` present | ac06 | PASS | — |
| FR-05 | Exclude fences, comments, quotes | Auditor template, HTML comment and quoted refund not imported | ac05 | PASS | — |
| FR-06 | Owner, task, due, status, source, line | All stored | ac08 (JSON) | PASS | — |
| FR-07 | Owner patterns (`@x:`, `&`, `(with)`, `N.`) | All parsed | OwnerResolutionTest | PASS | — |
| FR-08 | Due date relative to meeting date, raw phrase kept | Yes (`due_raw` stored) | DueDateResolverTest | PASS | — |
| FR-09 | Malformed → skip whole | 4 skipped with fixed reasons | ac01to04 | PASS | The `file too large` path is not tested |
| FR-10 | No attendees → warning, still ingested | 09-23 warning, 2 items imported | ac01to04 | PASS | — |
| FR-11 | Report with counts, skipped, warnings | Printed (see README) | ac01to04 | PASS | `items_merged` counts *mentions*, not items (wording) |
| FR-12 | Idempotent re-ingest | Store byte-identical, 0 created | ac07 | PASS | — |
| FR-13 | Merge duplicates, keep all mentions | 3 mentions on the revised quote | ac08to12 | PASS | — |
| FR-14 | Process in meeting-date order | Sorted by (date, file) | indirect (ac08) | PASS | TC-I-22 (file order ≠ date order) not automated |
| FR-15 | Stable IDs | SHA-1 prefix. Identical across runs. | ac07 | PASS | Collision path (TC-U-70) not tested |
| FR-16 | Exit 0 with skips. Non-zero only if fatal. | Exit 0. Missing folder → 2. Corrupt store → 1. | CLI run | PASS (manual) | — |
| FR-17 | List with ID/status/due/owner/task/source | Yes | CLI run | PASS (manual) | — |
| FR-18 | `--owner` full name or unique first name | Yes. Priya → exit 4, Bob → exit 3. | ac16, OwnerResolutionTest | PASS | — |
| FR-19 | `--status` (open includes overdue) | Yes | ac18to21 | PASS | — |
| FR-20 | `--due-before` strict, undated excluded | All due dates < 09-10 | ac18to21 | PASS | — |
| FR-21 | Filters combine with AND | Karan + overdue = 5 | ac18to21 | PASS | — |
| FR-22 | Overdue highlighted | `OVERDUE` in upper case | CLI run | PASS (manual) | — |
| FR-23 | Sort: due ascending, undated last, then owner | Yes | CLI run | PASS (manual) | — |
| FR-24 | Bad filter values → clear error + non-zero | `pending`, `notadate`, `2026-13-01` → exit 2 | ac23, CLI run | PASS | — |
| FR-25 | Empty result → message, exit 0 | `No matching items.` exit 0 | CLI run | PASS (manual) | — |
| FR-26 | `done` marks done | Yes | ac24to27 | PASS | — |
| FR-27 | Unknown ID → error, non-zero | exit 3 | ac24to27 | PASS | — |
| FR-28 | Already done → no-op, says so | `is already done.` | ac24to27 | PASS | — |
| FR-29 | Manual done survives re-ingest | Yes | ac24to27 | PASS | — |
| FR-30 | Follow-up = open + overdue only | Karan 9 items, done items excluded | ac28… | PASS | — |
| FR-31 | Ambiguous owner rejected | exit 4 | ac28… | PASS | — |
| FR-32 | One email: greeting, Overdue, Open, task/due/source | Yes (body in README) | ac28… | PASS | No unit test for subject plural/singular |
| FR-33 | Create a **Gmail draft** via the MCP connector, never send | Outbox file → Claude Code relay → `--confirm`. The real Gmail draft has **not been exercised**. | TC-G-02 (manual) | **NOT TESTED** | The connector isn't authenticated. `--sender mcp` not built (T-37). |
| FR-34 | Nothing to follow up → no draft | Implemented | — | NOT TESTED | TC-C-36 not automated |
| FR-35 | `--dry-run` prints, no side effects | No outbox file created | ac28… | PASS | — |
| FR-36 | Print the draft reference + reminder | Outbox path + relay instructions + "never sends" | CLI run | PASS (manual) | — |
| FR-37 | Connector error → report, **print the composed email**, non-zero | Outbox write failure → exit 1, but **the email is not printed**. MCP path absent. | — | **FAIL** | See gap C-02 |
| FR-38 | Unknown email → stop with instructions. Never guess. | exit 3 with a people.json/`--to` hint | ac28… | PASS | — |
| FR-39 | `--help` on every command | Yes, with examples | CLI run | PASS (manual) | — |
| FR-40 | `--today` override | Yes. Sub-command value overrides root. | ac18to21 | PASS | — |
| FR-41 | `--store` + env + default | Yes | all tests use `--store` | PASS | `ACTIONTRACK_STORE` env var not tested |
| FR-42…47 | Local HTTP API (`serve`) | **Not implemented** (T-40 deferred) | TC-I-31…42 | **FAIL** | See gap C-01 |

## 3. Business Rules

| Rule | Expected | Actual | Test | Result |
|---|---|---|---|---|
| BR-01 | Same owner + normalised task → one item | Yes | ac08to12 | PASS |
| BR-02 | No fuzzy over-merge | "first" and "updated" wireframes stay separate | CLI run | PASS (manual) |
| BR-03 | Latest mention sets the status | Revised quote and cloud budget done | ac08to12 | PASS |
| BR-04 | Latest *dated* mention sets the due date | Schema doc keeps 09-07 | ac08to12 | PASS |
| BR-05 | Manual done wins unless a newer `[ ]` mention exists (D-04) | Implemented in `StatusRules` | ac24to27 (partial) | PASS, **reopen path NOT TESTED** |
| BR-06 | A single `[x]` → done | Revoke access done | CLI run | PASS (manual) |
| BR-07 | Unique first name among attendees → resolved | Yes | OwnerResolutionTest | PASS |
| BR-08 | Initial → resolved | Yes | OwnerResolutionTest, ac08to12 | PASS |
| BR-09 | Several matches → ambiguous, never guessed | 6 flagged | ac13to15 | PASS |
| BR-10 | Absolute dates + rollover | Yes | DueDateResolverTest | PASS |
| BR-10a | Placeholders → unowned | 5 unowned | ac13to15 | PASS |
| BR-10b | Multi-owner item listed for each owner | Component API listed for Anita and Rahul M. | ac13to15 | PASS |
| BR-11 | Weekday strictly after M | Yes | DueDateResolverTest | PASS |
| BR-12 | `next <weekday>` | Yes | DueDateResolverTest | PASS |
| BR-13 | today/EOD/tomorrow/end of … | Yes | DueDateResolverTest | PASS |
| BR-14 | Vague periods. Unresolvable → warning. `for` is not a deadline. | Yes (`before cutover` → warning) | DueDateResolverTest | PASS |
| BR-15 | `from` = start date, `on` = due | Yes | DueDateResolverTest | PASS |
| BR-16 | Stored status is open or done only | Yes | — | PASS (code review) |
| BR-17 | Overdue computed, strictly before today | MFA due 10-16 absent on 10-15, present on 10-17 | ac18to21 | PASS |
| BR-18 | Undated items never overdue | Yes | ac18to21 | PASS |
| BR-19 | Drafts only, never send | No send capability in the code | grep, code review | PASS (manual) |
| BR-20 | One draft per owner. Overdue first. | Yes | ac28… | PASS |
| BR-21 | Unowned and ambiguous items never in follow-ups | Filter `owner_state == resolved` | code + ac28… | PASS |
| BR-22 | A malformed note contributes 0 items | No items from untitled or sales-pipeline | ac05 | PASS |
| BR-23 | Fixed reasons | Exact strings | ac01to04 | PASS |

## 4. Acceptance Criteria

| AC | Result | Note |
|---|---|---|
| AC-01…AC-16 | PASS | Automated in `AcceptanceTest` |
| AC-17 (date table E-30…E-42) | PASS | Every phrase in E-30…E-43 is covered by `DueDateResolverTest` (31 cases). Only TC-U-62's weekday-mismatch *warning* for due phrases is **not implemented** (the date itself resolves correctly). |
| AC-18…AC-28 | PASS | Automated |
| AC-29 (real Gmail draft, Sent unchanged) | **NOT TESTED** | Needs an authenticated Gmail connector and a test mailbox |
| AC-30 (no send operation referenced) | PASS (manual) | grep clean. **No automated test (T-35).** |
| AC-31…AC-33 | PASS | Automated |
| AC-34 (connector unreachable → exit non-zero + email printed) | **FAIL** | No MCP sender. The outbox failure path doesn't print the email. |

## 5. Gmail and never-send analysis
- **Transport actually available:** `DryRun` and `Outbox` (writes `{action: "create_draft", to, subject, body, item_ids, notice}`). `--sender mcp` → exit 2 "not available in this build".
- **Never-send guarantee in the code:** the interface has a single method `createDraft`. A search of `src/main` for `sendMessage|sendEmail|messages.send|smtp|javax.mail|jakarta.mail` found **no matches**. No HTTP or mail libraries are on the classpath (picocli and Jackson only).
- **Residual process risk:** the outbox relay is carried out by Claude Code or a person using the Gmail connector. The payload and CLI output both say "create a Gmail DRAFT only, never send", but nothing technical stops a person from sending by hand. This is acceptable under TD-01 and should be documented in the README.
- **End-to-end draft creation:** never run. The Gmail connector in this environment requires authentication.

## 6. CLI evidence (selected; `--today 2026-10-15`)
```
ingest notes -q             → 31 notes, 4 skipped, 1 ignored, 90 items, 16 warnings (exit 0, 1.4 s incl. JVM start)
ingest notes (2nd run)      → 0 created, 0 status changes; store byte-identical
ingest nope                 → error: folder not found: nope (exit 2)
ingest notes/untitled.md    → error: folder not found: notes\untitled.md (exit 2)   ← wording, see C-07
ingest <empty folder>       → 0 files, valid empty store (exit 0)
ingest <note w/o items>     → 1 note, 0 items, not skipped (exit 0)
list --owner Priya          → exit 4 with both candidates
list --owner Bob            → exit 3 with known people
list --status OPEN          → 77 items (48 overdue)   (case-insensitive)
list --status pending       → exit 2 · --due-before notadate → exit 2 · --today 2026-13-01 → exit 2
list --owner Meera --status done --due-before 2026-01-01 → "No matching items." (exit 0)
done abc                    → exit 2 (id ≥ 4 chars) · done ZZZ999 → exit 3 · done (no id) → exit 2
followup "Karan Joshi" --dry-run → "Follow-up: 9 open action items (5 overdue)"
followup "Lena Fischer"     → exit 3 (no email) · followup Zed → exit 3
followup … --sender mcp     → exit 2 (deferred) · --sender smtp → exit 2
corrupt store               → exit 1, file left unchanged · invalid people.json → exit 1
frobnicate / list --colour  → exit 2 · --help → exit 0
git status notes/           → 0 changes (notes stay read-only)
```

## 7. Test coverage gaps
Implemented: 51 automated tests, covering about 60 of the 219 specified test cases. These specified cases have **no automated test**:

| Area | Missing test cases | Risk |
|---|---|---|
| Parser state machine | TC-U-21…27 (fences, unclosed fence, comments, near-miss checkboxes) are only covered indirectly by AC-05 | Medium |
| File classification | TC-U-03…09 (whitespace-only, invalid UTF-8, BOM, CRLF, 1 MiB cap) | Medium. CRLF matters on Windows checkouts (TC-R-07). |
| Store | TC-U-83 (atomic save on failure), TC-U-85 (unknown schema), TC-U-86 | Medium |
| Status | TC-U-81 (D-04 reopen after manual done) | Medium |
| Merge | TC-U-70 (ID collision), TC-I-21 (edited note, orphaned items), TC-I-22 (order), TC-I-27 (same task, different people) | Medium |
| Never send | TC-G-11 source-scan test (T-35) | **High**: the strongest guarantee is not enforced by CI |
| Follow-up | TC-C-36 (nothing to follow up), TC-U-88 (subject plural), TC-U-90 (CR/LF injection) | Low |
| Global | TC-I-30 (env var precedence), TC-C-41 (internal error without stack trace), TC-I-29 (notes read-only) | Low |
| API / MCP | TC-I-31…42, TC-G-03…14 | n/a (not built) |

## 8. Issues and Suggested Corrective Actions (awaiting approval)

| ID | Severity | Issue | Corrective action | Effort |
|---|---|---|---|---|
| **C-01** | High (scope) | FR-42…FR-47 HTTP API not implemented | Either build T-40 (`ApiServer` on JDK `HttpServer`) **or** formally descope: mark FR-42…47 "deferred" in requirements.md and spec §16 | ~45 min build / 5 min descope |
| **C-02** | High | FR-37 / AC-34: on a draft-transport failure the composed email is **not printed** | In `FollowupCommand`, catch the connector error, print the composed draft (To, Subject, body) to stdout, then rethrow so the exit is 1. Add a test with a failing sender. | 10 min |
| **C-03** | High | AC-30 / T-35: no automated never-send guard | Add `NeverSendTest` (scan `src/main/java` for send/smtp/mail APIs and assert `DraftSender` declares only `createDraft`) | 10 min |
| **C-04** | Medium | AC-29 / FR-33: real Gmail draft never created | Authenticate the Gmail connector to a test mailbox, relay one outbox file, record it with `--confirm`, check Drafts and Sent. Record the result in this report. | 10 min, manual |
| C-05 | Medium | Unit gaps (§7): parser, CRLF, store atomicity, D-04 reopen, collision, edited note | Add `NoteParserTest`, `NoteReaderTest`, `JsonStoreTest`, `StatusRulesTest`, `MergerTest` per tasks T-07…T-23 | 30–40 min |
| C-06 | Low | TC-U-62: the due-phrase weekday-mismatch warning (`Tue 16 Sep`) is not raised | Compare the stated weekday in the `WD d MON` rule and add a `weekday_mismatch` warning | 10 min |
| C-07 | Low | `ingest <file>` says "folder not found" | Distinguish "not a directory" from "not found" (still exit 2) | 2 min |
| C-08 | Low | Report label "merged into existing" counts mentions, not items | Rename to "mentions merged into existing items" in the report and spec §12 | 2 min |
| C-09 | Low | `--sender mcp` (T-37) not built | Keep it deferred (already documented), or implement with the stdio JSON-RPC client | 45 min |
| C-10 | Info | The process risk of the manual relay is not stated in the README | Add a sentence: "The outbox relay must use the create-draft tool only" | 2 min |

**Recommended order if approved:** C-02 → C-03 → C-07/C-08/C-10 (quick fixes) → C-05 → C-06 → C-04 (manual) → decide C-01 / C-09 (build or formally descope).
