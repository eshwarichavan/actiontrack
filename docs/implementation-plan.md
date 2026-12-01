# ActionTrack — Implementation Plan

| | |
|---|---|
| Version | 1.0, **approved 2026-12-01**. **Stack superseded:** Java 21 per spec TD-12, mapping in `docs/tasks.md` §0. The architecture, algorithms and order are unchanged. |
| Inputs | `docs/requirements.md`, `docs/spec.md` v1.1, `docs/test-cases.md` (219 TCs) |
| Principle | Simplest design that meets the requirements. The spec holds the detail; this plan says **how and in what order** to build it. |

## 1. Technology Stack
| Concern | Choice | Why (trade-off) |
|---|---|---|
| Language | Python 3.11+ | Installed (3.14), fast to write, strong stdlib. Slower than Go/Rust, which is irrelevant at ~100 items. |
| CLI | `argparse` | No dependency. `click`/`typer` would be nicer, but add a dependency for little gain. |
| Dates | stdlib `datetime` + a table-driven resolver | Deterministic and testable. `dateparser` was rejected: it guesses, has heavy dependencies, and is non-deterministic around "Friday". |
| Persistence | One JSON file, atomic replace | Readable, diffable, zero set-up. SQLite would be overkill below 10k items (NFR-02 still met). |
| HTTP API | stdlib `http.server` | Zero dependencies. FastAPI is better at scale but adds about 10 packages. |
| Gmail | Outbox file (default) + optional `mcp` SDK client | See §12 |
| Tests | `pytest` (dev only), `tmp_path` fixtures | — |
| Packaging | `pyproject.toml`, console script `actiontrack` | `pip install -e .` |

Runtime dependencies: **none**. Optional extra: `mcp`. Dev: `pytest`.

## 2. High-Level Architecture
Three layers, one direction:
```
 Interface     cli.py (argparse)        api.py (http.server)
                     \                     /
 Application         service.py  (ingest / list_items / mark_done / followup / confirm)
                     /   |    |    |     \        \
 Domain + I/O   parser  owners dates dedupe  store  followup (compose + senders)
                     \___________ models.py · errors.py ___________/
```
- **Pure core:** `parser`, `owners`, `dates`, `dedupe` and `compose` have no I/O, so they get fast unit tests.
- **I/O edges:** `store` (JSON file), `scanner` (reading notes, merged into `parser.read_note`), `followup` senders, `cli`/`api`.
- **Simplification vs spec §1.2:** `scanner` folds into `parser.py` (`read_note`), and `status` folds into `dedupe.py` (`effective_status`). That gives 9 modules instead of 12, with the same behaviour.

## 3. Component Responsibilities
| Component | Responsibility | Inputs → Outputs | Depends on | Requirements | Test cases |
|---|---|---|---|---|---|
| `models.py` | Dataclasses: `Note`, `Mention`, `Item`, `Person`, `IngestReport`, `Draft` | — | — | FR-06 | all |
| `errors.py` | `ActionTrackError(exit_code, http_status, code)` + subclasses | — | — | FR-16, FR-24, FR-27, FR-45 | TC-C-02, TC-C-41, TC-I-35 |
| `parser.py` | Classify file → `Note` or malformed reason. Header/front matter. Line state machine. Checkbox lines. | `Path` → `Note` \| `MalformedNoteError` | dates (meeting date), errors | FR-01…FR-05, FR-09, FR-10, BR-22, BR-23 | TC-U-01…28, TC-I-01…04, TC-I-16…19 |
| `owners.py` | Owner grammar. People directory. Resolution. | owner text + attendees + directory → owners, state, candidates | — | FR-07, BR-07…BR-10b | TC-U-29…44, TC-I-12…15, TC-E-01/02 |
| `dates.py` | Meeting-date parse. Due-phrase locate + resolve. | `(remainder, M)` → `(task, due, due_raw, due_note)` | — | FR-03, FR-08, BR-10…BR-15 | TC-U-12…14, TC-U-45…64, TC-R-05 |
| `dedupe.py` | Normalise, key, ID, merge mentions, derive fields, effective status | mentions + existing items → items | — | FR-12…FR-15, BR-01…BR-06, BR-16…BR-18 | TC-U-65…82, TC-I-05…11, TC-I-21…27 |
| `store.py` | Load/save JSON, schema version, atomic write | path ↔ `dict[id, Item]` | errors | FR-41, NFR-04, NFR-05 | TC-U-83…86, TC-C-08 |
| `followup.py` | Compose email. `DryRunSender`, `OutboxSender`, `McpSender`. Tool allow-list. | items + person → `Draft` → `DraftResult` | errors | FR-30…FR-38, BR-19…BR-21 | TC-U-87…90, TC-C-30…38, TC-G-* |
| `service.py` | Use-cases: orchestrates the above, builds `IngestReport`, applies filters | CLI/API args → results | all domain | FR-11, FR-17…FR-29 | TC-I-*, TC-P-* |
| `cli.py` | argparse, rendering text/JSON, exception → exit code | argv → stdout/stderr + exit code | service | FR-39…FR-41, FR-22, FR-23 | TC-C-* |
| `api.py` | Routing, bearer auth, validation, error envelope | HTTP → JSON | service | FR-42…FR-47 | TC-I-31…42, TC-B-03/04 |

## 4. Project Folder Structure
```
actiontrack/                     (repo root)
  pyproject.toml
  README.md
  CLAUDE.md
  people.example.json            committed; people.json is git-ignored
  src/actiontrack/
    __init__.py  __main__.py     (python -m actiontrack)
    models.py errors.py parser.py owners.py dates.py dedupe.py store.py followup.py service.py cli.py api.py
  tests/
    conftest.py                  fixtures: notes_dir copy, tmp store, TODAY=2026-10-15, fake sender
    unit/   test_parser.py test_owners.py test_dates.py test_dedupe.py test_store.py test_followup.py
    integration/  test_ingest_notes.py test_cli.py test_api.py test_gmail.py
    golden/ list.json            regression snapshot (TC-R-02)
  notes/  docs/  exports/
```

## 5. Data Model and Entity Relationships
```
Note 1 ──< Mention >── 1 Item          (an Item merges 1..n Mentions, from 1..n Notes)
Person 1 ──< owns >── n Item           (Item.owners: 0..n; 0 = unowned, ambiguous keeps candidates)
Item 1 ──< Draft  (followup, transient; draft_ref recorded after --confirm)
```
| Entity | Key fields | Persisted? |
|---|---|---|
| Note | file, title, meeting_date, attendees | No (re-read each ingest) |
| Mention | file, line, meeting_date, raw_text, checked, owner fields, task, due fields | Yes, inside Item |
| Item | id, key, owners, owner_state, task, due, notes_status, manual_done_on, orphaned, mentions[], drafts[] | Yes |
| Person | full name, first name, email? | Directory derived each ingest. Email comes from people.json. |
| IngestReport | counts, skipped, ignored, warnings | No (printed) |

The schema is exactly spec §10, plus `drafts: [{ref, created_on}]` for TD-02.

## 6. Persistence Strategy
- `store.load(path) -> dict[str, Item]`. Missing file → `{}`. Bad JSON or wrong version → `StoreCorruptError`, and the file is never overwritten.
- `store.save(path, items)`: `json.dumps(sort_keys=True, indent=2)` → `path.tmp` → `fsync` → `os.replace`. One save per command.
- `updated_at` is the `--today` value, not the wall clock. This keeps re-ingest byte-identical (TC-I-05).
- Migration: `schema_version` integer. Version 1 only for now.

## 7. Markdown Parser Design
1. `read_note(path)`: extension check → size check → bytes → NUL check → decode `utf-8-sig` → normalise `\r\n` → `\n` → empty check.
2. `parse_header(lines)`: front matter if line 0 is `---`, else scan up to the first `## ` or 15 non-blank lines for `# `, `Date:` and `Attendees:`.
3. `iter_body_lines(lines)`: a single pass with a small state enum `{NORMAL, FENCE, COMMENT}`. Quote and table lines are skipped per line. `ACTION:` and table rows produce warnings.
4. `CHECKBOX_RE` (spec §5.1) on each body line → `(line_no, checked, text)`.

There is no Markdown library: the format is line-oriented, and a CommonMark parser would add a dependency without simplifying the work.

## 8. Date Parsing Strategy
- **Meeting date:** try ISO, then a handful of `strptime` formats (`%d %B %Y`, `%A, %d %B %Y`, `%B %d, %Y`, `%d %b %Y`). Anything else → malformed.
- **Due phrase:** tokenise the remainder to find trigger words (`by`, `due`, `on`, `before`, `from`, `until`). Walk them **right to left**, and the first phrase that resolves wins (this handles `by 10% — proposal by 2026-10-09`).
- **Resolver:** an ordered list of `(regex, function(match, M) -> date)` rules, one per row of spec §7.3. Adding a phrase means adding one row (NFR-10).
- Helpers: `next_weekday(M, wd)` (strictly after), `week_start(M)`, `end_of_month(y, m)`, rollover = more than 183 days before M → +1 year (G-01).
- All functions take `M` explicitly. Nothing reads the clock.

## 9. Duplicate Detection Algorithm
```
for note in sorted(valid_notes, key=(meeting_date, filename)):
    drop all stored mentions whose file == note.file            # TD-04: re-derive per file
    for mention in note.mentions:
        key = owner_key(mention) + "\x1f" + normalise(mention.task)
        item = items.get_by_key(key) or new Item(id=allocate_id(key))
        item.mentions.add(mention)                               # (file, line) unique
for item in touched: derive(item)   # status = latest mention; due = latest dated mention; task = latest
items with 0 mentions -> orphaned = True
```
O(n) with dict lookups. `derive` is a pure function of the mentions, which is what makes re-ingest idempotent (FR-12). Matching is exact, never fuzzy (D-03).

## 10. Owner Resolution Strategy
1. **Pass 1:** build the directory `first_name.lower() -> {full names}` from the attendees of all valid notes.
2. **Per mention:** parse the owner with an ordered list of regexes (handle, multi-owner with `&`/`and`, `(with …)`, single, placeholder, none).
3. **Per token:** if there is an initial, filter by surname initial. Otherwise look in the attendees, then fall back to the directory. 1 candidate → resolved, 2 or more → ambiguous, 0 → unknown.
4. Lookups for `--owner` / `followup` use the same directory: full name, then unique first name.

There is never a "best guess" (BR-09).

## 11. CLI Framework and Command Handling
- `cli.main(argv) -> int`: build the parser (global options duplicated on sub-parsers through a parent parser), dispatch to a `cmd_*` function, catch `ActionTrackError` → message + `exit_code`, catch `Exception` → `internal error` + 1 (traceback only with `-v`).
- `argparse` errors already exit 2 (FR-24). Date-typed options use a custom `iso_date` type, so invalid values also exit 2.
- Rendering: plain f-string columns, truncated to `shutil.get_terminal_size()`. `--json` uses `dataclasses.asdict`.

## 12. Gmail MCP Integration Design
| Sender | When | Behaviour |
|---|---|---|
| `DryRunSender` | `--dry-run` | Returns the draft for printing. No I/O. |
| `OutboxSender` (default) | normal | Writes `.actiontrack/outbox/<date>-<slug>.json` and prints relay instructions for Claude Code's Gmail connector (create-draft only). `followup --confirm` records the draft id. |
| `McpSender` | `--sender mcp` | Lazily imports `mcp`. Starts `ACTIONTRACK_GMAIL_MCP_CMD` over stdio. Checks the tool name against the allow-list **before** connecting. Calls the tool once with a 30 s timeout (G-04). Maps errors to `ConnectorError`, with a specific message for auth failures. |

**Why the outbox is the default:** the Gmail connector available in this environment lives inside Claude Code, not in a process the CLI can talk to. The outbox keeps the CLI testable and never-sending, and the relay is one connector call. Trade-off: one manual step (TC-G-02).

## 13. Exception Handling Strategy
- One hierarchy (spec §11). Each class carries `exit_code`, `http_status` and `code`, so the CLI and API mappings are shared.
- **Boundaries:** per file (ingest) → skip + reason. Per line → skip + warning. Per command (`cli.main` / API handler) → exit code / error envelope.
- No bare `except` anywhere else. Warnings are data (`IngestReport.warnings`), not logs.

## 14. Testing Strategy
| Level | Tool | Scope | TCs |
|---|---|---|---|
| Unit | pytest, parametrised tables | parser, owners, dates, dedupe, store, compose | TC-U-01…90 |
| Integration | pytest + `tmp_path` copy of `notes/` | ingest/list/done/followup through `service`, CLI through `cli.main(argv)` with `capsys` | TC-I, TC-C, TC-P, TC-N, TC-B, TC-E |
| API | real `http.server` on port 0 in a thread, `urllib` client | auth, validation, codes | TC-I-31…42 |
| Gmail | fake sender + fake MCP server script | never-send, failures | TC-G-01, 03…14 |
| Manual | real Gmail test mailbox | relay + Sent audit | TC-G-02, 06, 15 |
| Regression | golden `list.json`, source scan | stability | TC-R-* |

Tests are named after their IDs (`test_tc_u_49_weekday_equal_to_meeting_day`) and tagged with the `ac` marker where an AC applies. TODAY is fixed at 2026-10-15.

## 15. Configuration Management
| Setting | CLI flag | Env var | Default |
|---|---|---|---|
| Store path | `--store` | `ACTIONTRACK_STORE` | `./.actiontrack/store.json` |
| People file | `--people` | `ACTIONTRACK_PEOPLE` | `./people.json` |
| Today | `--today` | — | system date |
| MCP command / tool | — | `ACTIONTRACK_GMAIL_MCP_CMD`, `ACTIONTRACK_GMAIL_DRAFT_TOOL` | — / `create_draft` |
| API token / bind | `--host --port --notes-root` | `ACTIONTRACK_API_TOKEN` | 127.0.0.1:8765, `.` |

Precedence: flag > env > default. No config file beyond `people.json`, which keeps this simple.

## 16. Security Considerations
As spec §14 and §16.7. Implementation checkpoints: draft-tool allow-list plus a source-scan test. CR/LF stripping on `to` and `subject`. 1 MiB cap. Anchored regexes only. Notes opened read-only. Owner slug `[a-z0-9-]`. `hmac.compare_digest` for the token. `.actiontrack/` and `people.json` git-ignored. No secrets in logs.

## 17. Implementation Sequence
| # | Step | Done when | TCs |
|---|---|---|---|
| 1 | Skeleton: `pyproject`, package, `models`, `errors`, `cli` stub, `conftest` | `actiontrack --help` works | TC-C-39 |
| 2 | `dates.py` + tests | date tables green | TC-U-45…64 |
| 3 | `parser.py` + tests | notes classified as in AC-02 | TC-U-01…28 |
| 4 | `owners.py` + tests | Priya/Rahul cases green | TC-U-29…44 |
| 5 | `dedupe.py` + `store.py` + tests | idempotent merge | TC-U-65…86 |
| 6 | `service.ingest` + CLI `ingest` | the AC-01…AC-15 integration tests pass | TC-I-01…30 |
| 7 | `list` + `done` | filters, exit codes | TC-C-09…29 |
| 8 | `followup` compose + DryRun + Outbox + `--confirm` | AC-28, AC-30…34 | TC-C-30…38, TC-G-01, 11, 12 |
| 9 | Golden snapshot + README | regression baseline | TC-R-* |
| 10 | `McpSender` (optional extra) | fake-server tests pass | TC-G-03…10 |
| 11 | `api.py` + `serve` | API tests pass | TC-I-31…42 |

Steps 1–9 deliver the brief. Steps 10–11 are extensions and can slip without breaking anything.

## 18. Risks, Dependencies and Trade-offs
| # | Risk / trade-off | Impact | Mitigation |
|---|---|---|---|
| R1 | **Time box.** The one-hour limit is nearly used up and no code exists yet. | Assignment incomplete | Build steps 1–8 first. Steps 10–11 are explicitly deferrable. |
| R2 | The Gmail connector can't be reached from a standalone process | AC-29 needs a manual relay | Outbox + `--confirm` (TD-01). Real MCP client optional. |
| R3 | Due-phrase grammar misses unseen phrasings | Items without a due date | Unresolved → warning + raw phrase kept. Rules are table-driven and easy to extend. |
| R4 | Exact-match dedupe misses rewordings (`first` vs `updated` wireframes) | Duplicate-looking items | Deliberate (no false merges). Visible in `list`. Fuzzy matching is a possible v2. |
| R5 | Ambiguous owners are excluded from follow-ups | Some tasks are never chased | Listed as warnings and in `list`. A future `assign` command (D-11). |
| R6 | A JSON store rewritten on every command | Slow beyond ~50k items | Out of scope (NFR-02 target is 10k). SQLite swap is behind `store.py`. |
| R7 | CRLF checkouts on Windows | Parse differences | Normalised on read. TC-R-07. |
| D1 | Dependency: Python ≥ 3.11, pytest. `mcp` SDK only for `--sender mcp`. | — | — |
| D2 | Dependency: an authenticated Gmail connector for the manual relay. | — | — |

**Approval needed:** (a) the module merge in §2 (9 modules instead of 12), (b) the build order in §17 with steps 10–11 deferrable, (c) the gap resolutions G-01…G-08 as applied in §8, §12 and the test cases.
