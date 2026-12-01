# ActionTrack

ActionTrack is a command-line tool that reads Markdown meeting notes, tracks the action items in them, and drafts follow-up emails for a human to review.
It **never sends email**: follow-ups are only ever created as Gmail **drafts**.

## Project overview

Meeting notes pile up as Markdown files, action items get lost, and follow-ups are written late. ActionTrack:

1. **ingests** a folder of notes, extracting each `- [ ] Owner to do something by <date>` item with its owner, task, due date (resolved to a real date), source file and status;
2. **de-duplicates** items repeated across meetings and tracks their status (open / done / overdue) over time;
3. **lists** items with filters, and lets you **mark items done**;
4. **drafts one follow-up email per owner** covering their open and overdue items, as a Gmail draft via the Gmail MCP connector.

It is robust to messy input. Malformed notes are skipped and reported, not crashed on. Ambiguous owners (two people called Priya) are flagged, never guessed.
Built with Java 17, picocli, Jackson and JUnit 5. The data store is a single local JSON file, and there is no server or database.

## Prerequisites

| Need | Version | Check |
|---|---|---|
| JDK | 17 or newer (tested on 17 and 21) | `java -version` |
| Maven | 3.6 or newer | `mvn -v` |
| Claude Code with the Gmail connector | only for creating real Gmail drafts | `/mcp` in Claude Code |

## Installation

```bash
git clone <repo-url> actiontrack && cd actiontrack
mvn package            # downloads dependencies, runs the 51 tests, builds target/actiontrack.jar
#   or offline, if the dependencies are already in ~/.m2:   mvn -o package
```

Run it with the launcher in the repo root, or with Java directly:

```bash
actiontrack.cmd --help                 # Windows
./actiontrack --help                   # macOS / Linux
java -jar target/actiontrack.jar --help
```

## Configuration

All settings are optional. **Precedence: command-line flag > environment variable > default.** Global flags can go before or after the command.

| Setting | Flag | Env var | Default |
|---|---|---|---|
| Item store | `--store PATH` | `ACTIONTRACK_STORE` | `./.actiontrack/store.json` |
| People / email directory | `--people PATH` | `ACTIONTRACK_PEOPLE` | `./people.json` |
| "Today" (for overdue) | `--today YYYY-MM-DD` | — | system date |
| Output detail | `-v` / `-q` | — | normal |

**`people.json`** maps people's full names (exactly as they appear in meeting attendee lists) to email addresses. It is only used by `followup`:

```bash
cp people.example.json people.json      # then edit it. people.json is git-ignored.
```
```json
{ "people": [ { "name": "Karan Joshi", "email": "karan.joshi@example.com" } ] }
```

The store and outbox live in `.actiontrack/` (git-ignored). ActionTrack never modifies your notes.

## Gmail MCP setup

ActionTrack creates the email as a draft in two steps. The CLI itself never talks to a mail server.

1. **Connect Gmail in Claude Code (one-time setup).** Open Claude Code in this folder, run `/mcp`, choose the **Gmail** connector and complete the sign-in. Use a mailbox you are happy to create drafts in.
2. **Queue the draft:**
   ```bash
   actiontrack followup "Karan Joshi"
   # Draft queued for Karan Joshi <karan.joshi@example.com>: 9 items (5 overdue).
   # Outbox file: .actiontrack/outbox/20261015-karan-joshi.json
   ```
   The outbox file contains `{action: "create_draft", to, subject, body, item_ids}`.
3. **Create the draft.** Ask Claude Code:
   > *"Create a Gmail draft (do not send) from `.actiontrack/outbox/20261015-karan-joshi.json` using the Gmail connector's create-draft tool, and tell me the draft id."*
4. **Record it:**
   ```bash
   actiontrack followup --confirm .actiontrack/outbox/20261015-karan-joshi.json --draft-id <draft id>
   ```
5. Review the draft in Gmail → **Drafts** and send it yourself.

**Never-send guarantee:** the code's draft transport (`DraftSender`) has exactly one operation, `createDraft`. There is no send method, and there are no SMTP, mail or HTTP libraries on the classpath. The relay step must use the connector's *create-draft* tool only.
To preview without creating anything, use `--dry-run`.

## CLI usage

```
actiontrack [--store PATH] [--people PATH] [--today YYYY-MM-DD] [-v|-q] <command>

  ingest <folder> [--json]
      Parse every .md note in the folder (not sub-folders). Malformed notes are skipped with a reason.

  list [--owner NAME] [--status open|done|overdue] [--due-before YYYY-MM-DD] [--json]
      --owner       full name, or a first name that only one person has
      --status      open includes overdue. overdue = open and due strictly before today.
      --due-before  strictly before the date. Undated items are excluded.

  done <id>
      Mark an item done. Accepts the full id or a unique prefix of 4+ characters.

  followup <owner> [--dry-run] [--to EMAIL] [--sender outbox]
  followup --confirm <outbox-file> --draft-id <id>
      One draft for the owner's open and overdue items. Never sends.
```

| Exit code | Meaning |
|---|---|
| 0 | Success (including "no matching items", "already done", "nothing to follow up") |
| 1 | Runtime failure: corrupt store, invalid `people.json`, I/O error |
| 2 | Invalid usage: bad option value, missing argument, folder not found |
| 3 | Not found: unknown item id, unknown person, no email for the owner |
| 4 | Ambiguous owner name (e.g. `Priya` matches Priya Nair and Priya Shah) |

## Command examples

Using the provided `notes/` folder, with `--today 2026-10-15` to match the sample dates:

```bash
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
    ...

$ actiontrack list --owner "Karan Joshi" --status overdue --today 2026-10-15
ID       STATUS   DUE         OWNER                    TASK                                             SOURCE
d92414   OVERDUE  2026-09-11  Karan Joshi              send the vendor invoice list                     2026-09-09-qa-standup.md
c32c8f   OVERDUE  2026-09-14  Karan Joshi              confirm discount ceiling with the CFO            2026-09-10-acme-renewal-prep.md
db5751   OVERDUE  2026-10-01  Karan Joshi              send Acme the revised pricing sheet              2026-09-28-acme-renewal-checkin.md
bdb1dc   OVERDUE  2026-10-05  Karan Joshi              validate targets against the budget              2026-09-30-q4-offsite.md
7fcbea   OVERDUE  2026-10-12  Karan Joshi              prepare the board finance slide                  2026-10-02-finance-sync.md
5 items (5 overdue)

$ actiontrack list --owner Priya
error: "Priya" matches more than one person: Priya Nair, Priya Shah. Use the full name.      # exit 4

$ actiontrack done 7fcbea
Marked 7fcbea as done: "prepare the board finance slide" (Karan Joshi)

$ actiontrack followup "Karan Joshi" --dry-run --today 2026-10-15
To: karan.joshi@example.com
Subject: Follow-up: 9 open action items (5 overdue)
---
Hi Karan,

Here is a quick follow-up on your action items from recent meetings.

OVERDUE
  1. send the vendor invoice list — was due Fri 11 Sep (QA and billing standup, 9 Sep)
  ...
OPEN
  6. reconcile September ledger — due Thu 15 Oct (Billing migration post-cutover, 12 Oct)
  ...
Dry run: no draft created. ActionTrack never sends email.
```

### How the edge cases are handled
| Case | Behaviour |
|---|---|
| Duplicate items across meetings | Merged when the resolved owner and normalised task match. The latest mention sets the status (a later `[x]` closes it). The latest mention that has a date sets the due date. Re-ingesting is idempotent. |
| Two people with the same first name | Resolved against that meeting's attendees, and `Priya N.` by initial. If still ambiguous, it is flagged, never guessed, and excluded from follow-ups. |
| No owner / no due date | `Everyone`, `Team`, `TBD`, `Someone` or no owner make the item **unowned** (listed, no follow-up). An item with no due date is never overdue. |
| Relative dates | Resolved against the **meeting date**: `Friday` (the next one after the meeting), `next Tuesday`, `tomorrow`, `EOD`, `end of next week`, `end of month`, `mid-October`, `10 Sep`, `Oct 3rd`. `from 9 Oct` is a start date, `for November` is not a deadline, and `by 10%` is not a date. |
| Malformed notes | Empty, binary, no header, unparseable date or > 1 MiB: skipped and reported. Non-`.md` files are ignored. |
| Look-alike tasks | Checkboxes in code fences, HTML comments, block quotes and tables, plus `ACTION:` lines, are not imported. |

## Testing

```bash
mvn test                                   # all 51 tests (add -o to run offline)
mvn test -Dtest=AcceptanceTest             # acceptance criteria AC-01…AC-33 against notes/
mvn test -Dtest=DueDateResolverTest        # date rules
```

| Suite | Tests | Covers |
|---|---|---|
| `AcceptanceTest` | 11 | Full ingest/list/done/followup runs on a temp copy of `notes/` (requirements §13) |
| `DueDateResolverTest` | 31 | Relative and absolute due dates, meeting-date formats |
| `OwnerResolutionTest` | 7 | Owner grammar, same-first-name resolution, `--owner` lookup |
| `BuildSmokeTest` | 2 | Toolchain and dependencies |

Tests never touch Gmail: they use `--dry-run` and the outbox. A manual Gmail check is described in `docs/test-cases.md` (TC-G-02, TC-G-15).

## Known limitations

- **Gmail drafts need the manual relay step** described above. The direct MCP client (`--sender mcp`, task T-37) is not built. An end-to-end draft in a real mailbox has not been verified yet (AC-29).
- **Not built (designed in `docs/spec.md`):** the local HTTP API `actiontrack serve` (FR-42…47, T-40), golden snapshot and performance tests.
- **Open code-review findings** (`docs/code-review.md`), not yet fixed:
  - **H-1:** if a later note introduces a new person with the same first name, an older item can be re-keyed. Its manual `done` then stays on an orphaned copy.
  - **H-2:** a prose line beginning `Date:` near the top of a note can override the real header date.
  - **H-3:** if writing the draft fails, the composed email is not printed.
  - **H-4:** the never-send guarantee is not yet enforced by an automated test.
  - **M-1:** a due phrase followed by extra words (`by Friday please`) is not resolved.
- Duplicate matching is exact after normalisation. Reworded tasks ("first wireframes" vs "updated wireframes") stay separate by design.
- Single-user, local tool. There is no locking for concurrent runs.
- Requires Java 17+. The spec originally named Java 21 (TD-12).

## Project documentation

Built spec-first. Each phase's document is the input to the next:

| Doc | Content |
|---|---|
| `docs/00-problem-statement.md` | Brief, as given |
| `docs/requirements.md` | FR / NFR / business rules / edge cases / acceptance criteria |
| `docs/spec.md` | Technical specification, CLI contract, decisions TD-01…TD-12 |
| `docs/test-cases.md` | 219 test cases + traceability matrix |
| `docs/implementation-plan.md`, `docs/tasks.md` | Architecture, build order, task status |
| `docs/compliance-report.md`, `docs/code-review.md` | Final compliance review and code review |
| `CLAUDE.md` | Persistent context for Claude Code sessions |
| `exports/` | Claude Code conversation exports, one per phase |
