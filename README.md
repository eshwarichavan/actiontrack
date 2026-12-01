# ActionTrack

A CLI that reads Markdown meeting notes, tracks the action items in them, and drafts follow-up emails for review.
**It never sends email**: follow-ups are created as Gmail *drafts* only.

```
actiontrack ingest <folder>        parse every .md note, store and de-duplicate action items
actiontrack list [filters]         --owner NAME  --status open|done|overdue  --due-before YYYY-MM-DD
actiontrack done <id>              mark an item done
actiontrack followup <owner>       one draft per owner with their open + overdue items (--dry-run to preview)
```

## Quick start

Requirements: Java 17+ and Maven 3.6+. All dependencies are pinned to versions available offline (`pom.xml`).

```bash
mvn -o package                                   # builds target/actiontrack.jar and runs the tests
actiontrack.cmd ingest notes --today 2026-10-15  # Windows   (./actiontrack on macOS/Linux)
actiontrack.cmd list --status overdue --today 2026-10-15
actiontrack.cmd list --owner "Karan Joshi"
actiontrack.cmd done 7fcbea
actiontrack.cmd followup "Karan Joshi" --dry-run --today 2026-10-15
```

Global options (before or after the command): `--store PATH` (default `.actiontrack/store.json`, env `ACTIONTRACK_STORE`),
`--people PATH` (name to email directory, default `people.json`, see `people.example.json`), `--today YYYY-MM-DD`, `-v`, `-q`.

Exit codes: `0` ok · `1` runtime failure (corrupt store, I/O) · `2` invalid usage · `3` not found (id, person, email) · `4` ambiguous owner name.

## Real output on the sample `notes/`

```
$ actiontrack ingest notes --today 2026-10-15
Ingested notes (36 files)
  notes ingested : 31
  notes skipped  : 4
    - 2026-09-09-notes-final-v2.md       empty file
    - 2026-10-03-sales-pipeline.md       missing or unparseable date ("sometime last week")
    - scratch.md                         not text / binary
    - untitled.md                        missing meeting header
  files ignored  : 1
    - 2026-09-19-offsite-draft.txt       not a .md file
  items          : 90 total, 90 created, 23 merged into existing, 0 status changes
  warnings       : 16
    - 2026-09-17-billing-migration-sync.md:9 ambiguous owner "Priya" (Priya Nair, Priya Shah)
    - 2026-09-23-standup.md              no attendee list
    - 2026-09-30-q4-offsite.md:22        possible action in table row not imported
    ...

$ actiontrack list --owner Priya
error: "Priya" matches more than one person: Priya Nair, Priya Shah. Use the full name.      (exit 4)

$ actiontrack followup "Karan Joshi" --dry-run --today 2026-10-15
Subject: Follow-up: 9 open action items (5 overdue)
Hi Karan,
OVERDUE
  1. send the vendor invoice list — was due Fri 11 Sep (QA and billing standup, 9 Sep)
  ...
```

## How the edge cases are handled

| Case | Behaviour |
|---|---|
| Malformed notes | Skipped whole, never crash, and reported with a fixed reason: empty, binary, missing header, unparseable date, too large. Non-`.md` files are ignored. |
| Fake tasks | Checkboxes inside code fences, HTML comments, block quotes and tables, plus `ACTION:` lines, are not imported (the last two raise a warning). |
| Duplicates across meetings | Merged when the owner and the normalised task match exactly. The latest mention sets the status (a later `[x]` closes it). The latest mention that has a date sets the due date. Re-ingesting is idempotent and IDs are stable. |
| Same first name | `Priya` is resolved against that meeting's attendees, and `Priya N.` by initial. If two people match, the owner is **ambiguous**, a warning is raised, and the item is never guessed or included in a follow-up. |
| No owner / no due date | `Everyone`, `Team`, `TBD`, `Someone` or no owner make the item **unowned** (it is listed, but gets no follow-up). An item with no due date is never overdue. |
| Relative dates | Resolved against the **meeting date**: `Friday` (strictly after), `next Tuesday`, `tomorrow`, `EOD`, `end of next week`, `end of month`, `mid-October`, `10 Sep`, `Oct 3rd`, and more. `from 9 Oct` is a start date, `for November` is not a deadline, and `by 10%` is not a date. |
| Overdue | Calculated when you list, never stored: an open item whose due date is strictly before today. |
| Never sends | `DraftSender` has a single `createDraft` method. The default sender writes `.actiontrack/outbox/<date>-<owner>.json`. Claude Code then creates the Gmail **draft** with the Gmail MCP connector's create-draft tool, and `followup --confirm <file> --draft-id <id>` records it. |

## Project layout

```
src/main/java/com/actiontrack/
  cli/       picocli commands, rendering, exit codes
  service/   ingest / list / done / followup use-cases
  parser/    file classification, header + body parsing
  owners/    owner grammar, people directory and resolution
  dates/     meeting dates, due-date rule table
  dedupe/    normalisation, merge, status rules
  store/     JSON store with atomic save
  followup/  email composer, draft senders
src/test/java/...   51 tests: unit + acceptance suite on notes/
docs/        requirements, spec, test cases, implementation plan, tasks
exports/     Claude Code conversation exports, one per phase
```

## How it was built (spec-driven)

Each phase produced a document, and the next phase was built from it:
`docs/requirements.md` → `docs/spec.md` → `docs/test-cases.md` (219 cases + traceability matrix) →
`docs/implementation-plan.md` → `docs/tasks.md` → code. `CLAUDE.md` holds the persistent project context.
The conversation exports are in `exports/`.

## Status and known limitations

- Done: tasks T-01 to T-34 (all four commands). `mvn -o package` gives **51 tests, 0 failures**.
- Deferred (designed in the spec, not built): the local HTTP API `serve` (T-40), the direct MCP stdio sender `--sender mcp` (T-37),
  the never-send source-scan test (T-35), the golden snapshot and performance tests (T-42, T-43).
- Gmail drafts need one manual relay step through the Claude Code Gmail connector (spec TD-01).
- Duplicate matching is exact after normalisation, so reworded tasks ("first wireframes" vs "updated wireframes") stay separate by design.
- Java bytecode targets 17 (the local Maven runs on JDK 17). The spec named 21 (TD-12).
