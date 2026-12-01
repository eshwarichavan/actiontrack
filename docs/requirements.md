# ActionTrack — Requirements

| | |
|---|---|
| Document | Requirements specification |
| Version | 1.0 (draft for review) |
| Date | 2026-12-01 |
| Source | `docs/00-problem-statement.md`, survey of the 36 files in `notes/` |
| Status | Open decisions listed in §14 must be resolved before design is frozen |

---

## 1. Project Overview

ActionTrack (`actiontrack`) is a command-line tool that reads a folder of Markdown meeting notes, extracts the action items they contain, tracks those items over time in a local store, and drafts follow-up emails to item owners as **Gmail drafts** (through the Gmail MCP connector) for a human to review and send.

It provides four commands:

| Command | Purpose |
|---|---|
| `actiontrack ingest <folder>` | Parse every `.md` note in a folder and add or update the action items in the store |
| `actiontrack list` | Show tracked items, with filters by owner, status and due date |
| `actiontrack done <id>` | Mark an item as done |
| `actiontrack followup <owner>` | Create one Gmail draft for an owner that covers their open and overdue items. The tool never sends email. |

## 2. Business Problem

- Meeting notes pile up as Markdown files. Action items are buried in them and are forgotten.
- One task often appears again in later meetings, sometimes reworded, re-dated or ticked off. Nobody keeps a consolidated view, so it is unclear what is still open.
- Follow-up emails are written late or not at all, so deadlines slip without anyone noticing.
- Notes are written by different people in inconsistent styles. Date formats, bullet styles, owner notation and file hygiene all vary, so tracking them by hand is error-prone.

## 3. Project Objectives

| ID | Objective | Measure |
|---|---|---|
| OBJ-01 | Collect every agreed action item from the notes in one consolidated list | Every real action item in the sample `notes/` folder is extracted exactly once (see §13) |
| OBJ-02 | Know the true state of each item (open / done / overdue) | Status reflects the latest note mentioning it and any manual `done` |
| OBJ-03 | Turn vague deadlines into real dates | Every supported relative phrase resolves to a calendar date against the meeting date |
| OBJ-04 | Make follow-ups fast and safe | One command produces a ready-to-review Gmail draft per owner. Nothing is sent automatically. |
| OBJ-05 | Be robust to messy input | No input file can crash the tool. Every skipped file is reported with a reason. |

## 4. Scope

### 4.1 In Scope
- The four CLI commands above, with the filters listed in the problem statement.
- Parsing of Markdown meeting notes in the formats found in `notes/`: the plain-header format (`# Meeting:` / `Date:` / `Attendees:`) and YAML front matter (`---` / `title:` / `date:` / `attendees:`).
- Extraction of checkbox action items (`[ ]`, `[x]`, `[X]`) with `-`, `*` or `+` bullets, including indented (nested) items.
- Owner resolution against the meeting's attendee list, including people who share a first name.
- Resolution of relative and absolute due dates to real calendar dates.
- De-duplication of items repeated across meetings, and propagation of status from later meetings.
- Local, persistent storage of items between runs. Re-running ingest is safe.
- Detection, skipping and reporting of malformed notes.
- Creation of Gmail **drafts** through the Gmail MCP connector.

### 4.2 Out of Scope
- Sending email, scheduling sends, or any action that delivers a message.
- Editing or rewriting the source note files. The notes are read-only input.
- Non-Markdown inputs (`.txt`, `.docx`, PDFs, images), even if they contain task-like lines.
- Natural-language extraction of tasks from free prose (e.g. "Sam will rotate the staging credentials" in a Discussion paragraph) when the task is not written as a checkbox item.
- Multi-user or remote networked use, a web UI, or calendar integration. (A **local** HTTP API for the operator is in scope, see §6.6.)
- Recurring tasks, task priorities, sub-task hierarchies.
- Recursive scanning of sub-folders (unless decided otherwise, see D-10).

## 5. User Roles / Actors

| Actor | Description | Interaction |
|---|---|---|
| **Operator** (team lead / PM) | Runs the CLI, reviews the item list and triggers follow-ups | All four commands |
| **Item owner** | A meeting attendee who is assigned an action | Passive. Receives a follow-up email once the operator sends the draft. |
| **Gmail MCP connector** | External system that creates drafts in the operator's Gmail account | Called by `followup` only, and only to create drafts |
| **Notes author** | Whoever writes the meeting notes | Indirect. Their formatting quality drives the edge cases. |

## 6. Functional Requirements

### 6.1 Ingest — `actiontrack ingest <folder>`

| ID | Requirement |
|---|---|
| FR-01 | The command shall accept one folder path and process every file in that folder whose extension is `.md` (case-insensitive). Files with any other extension shall be ignored and listed as "ignored (not .md)" in the report. |
| FR-02 | For each note, the tool shall extract the **meeting date**, **meeting title** and **attendee list** from either the plain-header format (`# Meeting: <title>`, `Date: <date>`, `Attendees: <comma-separated names>`) or the YAML front-matter format (`title`, `date`, `attendees: [..]`). |
| FR-03 | The meeting date shall be parsed from at least these forms: `YYYY-MM-DD`, `D Month YYYY`, `Weekday, D Month YYYY`. A date that cannot be parsed to a single calendar day (e.g. `sometime last week`) makes the note malformed (FR-09). |
| FR-04 | The tool shall extract action items from list lines of the form `<bullet> [<mark>] <text>`, where `<bullet>` is `-`, `*` or `+`, `<mark>` is a space (open) or `x`/`X` (done), with any leading indentation. |
| FR-05 | The tool shall **not** extract checkbox-like lines that appear inside fenced code blocks, inside HTML comments (`<!-- -->`), or inside block quotes (`>`). |
| FR-06 | For each item, the tool shall determine: **owner(s)**, **task description**, **due-date text** (as written), **resolved due date**, **status** (open/done), **source file**, **source line number** and **meeting date**. |
| FR-07 | Owner extraction shall support these patterns: `Name to <task>`, `Name Initial. to <task>` (e.g. `Priya N.`), `@name: <task>`, `Name & Name to <task>` (multiple owners), and `Name (with Other) to <task>` (primary owner = `Name`, the collaborator is kept as a note). |
| FR-08 | Due dates shall be resolved relative to the **meeting date**, following the rules in BR-10 to BR-15. The original due-date phrase shall always be stored alongside the resolved date. |
| FR-09 | A note is **malformed** if any of these is true: the file is empty; the file is not valid UTF-8 text (binary); it has no recognisable meeting header; or its meeting date is missing or cannot be parsed. Malformed notes shall be skipped entirely (no items imported), and processing shall continue with the next file. |
| FR-10 | A note with a valid date but **no attendee list** shall be ingested with a warning. Owner disambiguation for that note falls back to BR-07. |
| FR-11 | At the end of the run, ingest shall print a summary: files scanned, notes ingested, notes skipped (each with file name and reason), files ignored, items created, items updated (merged duplicates), and warnings (ambiguous owners, unresolved dates, unowned items). |
| FR-12 | Ingest shall be **idempotent**: re-running it on the same folder with unchanged files shall create no new items and change no statuses. |
| FR-13 | Ingest shall de-duplicate items repeated across meetings according to BR-01 to BR-04, and record every source mention (file + date) on the single merged item. |
| FR-14 | Ingest shall process notes in **meeting-date order** (oldest first) regardless of file-system order, so that "latest mention" rules (BR-03) apply correctly. |
| FR-15 | Each stored item shall receive a short, **stable** ID that does not change across re-ingests and is used by `done`. |
| FR-16 | Ingest shall exit with code `0` when it completes, even if some notes were skipped. It shall exit with a non-zero code only for fatal errors (folder missing or unreadable, store not writable). |

### 6.2 List — `actiontrack list`

| ID | Requirement |
|---|---|
| FR-17 | With no filters, `list` shall show every tracked item with ID, owner (full name, or a marker for unowned or ambiguous owners), task, due date (resolved, or "no due date"), status and source file. |
| FR-18 | `--owner <name>` shall filter by owner. It matches a full name (case-insensitive) or an unambiguous first name. If a first name matches more than one person (e.g. `Priya`), the tool shall not guess: it lists the matching full names and asks the user to be specific. |
| FR-19 | `--status open|done|overdue` shall filter by **effective status** (BR-17). `open` includes overdue items. `overdue` shows only open items past their due date. `done` shows completed items. |
| FR-20 | `--due-before <date>` shall show items whose resolved due date is strictly before the given date (`YYYY-MM-DD`). Items with no due date shall be excluded from this filter. |
| FR-21 | Filters shall be combinable (logical AND). |
| FR-22 | Overdue items shall be **visually distinguished** in the output (e.g. a marker or label), so they stand out without a filter. |
| FR-23 | Results shall be sorted by due date ascending, with undated items last, then by owner. |
| FR-24 | Invalid filter values (unknown status, unparseable date) shall produce a clear error message and a non-zero exit code. They shall not cause a crash. |
| FR-25 | An empty result shall print a friendly "no matching items" message and exit `0`. |

### 6.3 Done — `actiontrack done <id>`

| ID | Requirement |
|---|---|
| FR-26 | `done <id>` shall set the item's status to `done` and record the completion date and that it was completed manually. |
| FR-27 | An unknown ID shall produce a clear error message and a non-zero exit code. |
| FR-28 | Marking an already-done item as done shall succeed and change nothing (idempotent), with a note that it was already done. |
| FR-29 | A manual `done` shall survive later re-ingests (see BR-05). |

### 6.4 Follow-up — `actiontrack followup <owner>`

| ID | Requirement |
|---|---|
| FR-30 | `followup <owner>` shall gather all **open and overdue** items for that owner. Done items are excluded. |
| FR-31 | Owner matching shall follow the same rules as FR-18. An ambiguous first name shall be rejected with a list of candidates, and no draft shall be created. |
| FR-32 | The tool shall compose **one email per owner** containing: a greeting by first name, an **Overdue** section and an **Open / upcoming** section, and for each item the task, the due date (or "no due date") and the source meeting (title + date). |
| FR-33 | The tool shall create the email as a **Gmail draft** through the Gmail MCP connector, addressed to the owner's email address (see D-05). It shall **never** call a send operation. |
| FR-34 | If the owner has no open or overdue items, no draft shall be created and the tool shall say so. |
| FR-35 | A `--dry-run` option shall print the composed email (recipient, subject, body) without calling the connector. |
| FR-36 | On success, the tool shall print the draft identifier or link returned by the connector and remind the operator that the draft must be reviewed and sent manually. |
| FR-37 | If the connector is unavailable or returns an error, the tool shall report the error, print the composed email so the work is not lost, and exit non-zero. |
| FR-38 | If the owner's email address is unknown, the tool shall not guess an address. It shall stop with a clear message explaining how to supply the address. |

### 6.5 Cross-cutting

| ID | Requirement |
|---|---|
| FR-39 | Every command shall support `--help` with usage and examples. |
| FR-40 | Every command shall accept an option to override "today" (e.g. `--today YYYY-MM-DD`) so that overdue logic is deterministic and testable. |
| FR-41 | Every command shall support a `--store <path>` option (with a sensible default) to choose the data store location. |

### 6.6 Local HTTP API — `actiontrack serve`
(Added after the requirements review at the assignment's request. Details are in `docs/spec.md` §16.)

| ID | Requirement |
|---|---|
| FR-42 | `actiontrack serve` shall expose the four operations (ingest, list, done, followup) as a JSON HTTP API on localhost, using the **same service layer** as the CLI so the business rules are identical. |
| FR-43 | Every API endpoint except health shall require a bearer token. Requests without a valid token are rejected with 401. |
| FR-44 | The API shall validate every request (types, allowed values, body size) and return a uniform JSON error structure with a stable error code. |
| FR-45 | The API shall map outcomes to HTTP status codes consistently with the CLI exit codes (validation → 400, not found → 404, ambiguous owner → 409, connector failure → 502). |
| FR-46 | `POST /followups` shall only ever create drafts (BR-19). No endpoint can send email. |
| FR-47 | Ingest through the API shall only read folders inside a configured notes root (no arbitrary file-system access). |

## 7. Non-Functional Requirements

| ID | Category | Requirement |
|---|---|---|
| NFR-01 | Robustness | No input file (empty, binary, huge, wrongly encoded or wrongly formatted) shall cause an unhandled exception. Errors are reported per file. |
| NFR-02 | Performance | Ingesting the 36-file sample folder shall take under 2 seconds on a standard laptop. `list` shall respond in under 1 second for up to 10,000 items. |
| NFR-03 | Safety | The tool shall be structurally unable to send email: only the create-draft operation of the connector is used. |
| NFR-04 | Data integrity | Writes to the store shall be atomic, so an interrupted run leaves the previous state intact. |
| NFR-05 | Determinism | Given the same notes, the same store and the same `--today`, outputs shall be identical across runs, including IDs. |
| NFR-06 | Usability | Error and warning messages shall name the file (and line, where relevant) and state the reason in plain language. |
| NFR-07 | Portability | Shall run on Windows, macOS and Linux, and handle paths with spaces. |
| NFR-08 | Privacy | Note contents and emails stay local except the draft content sent to Gmail. No telemetry. |
| NFR-09 | Testability | Parsing, date resolution, owner resolution and de-duplication shall be unit-testable in isolation. The sample `notes/` folder shall serve as an integration fixture. |
| NFR-10 | Maintainability | Supported date phrases and owner patterns shall be easy to extend in one place. |
| NFR-11 | Transparency | Every derived value (resolved owner, resolved date, merged duplicate) shall be traceable to its source line. |

## 8. Business Rules

### 8.1 De-duplication and status propagation

| ID | Rule |
|---|---|
| BR-01 | Two item mentions are the **same item** when they have the same resolved owner and the same normalised task. Normalisation: lower-case; strip the due-date clause (`by …`, `— by …`, `on …`); strip leading articles and filler words ("the", "a"); collapse whitespace and punctuation. Example: "Priya N. to send revised quote to Acme — by Friday" (09-08) and "Priya to send the revised quote to Acme by Friday" (09-01) are the same item. |
| BR-02 | Mentions whose tasks differ only by qualifiers (e.g. "share **first** wireframes" vs "share **updated** wireframes") are treated as **distinct items** unless the design adopts fuzzy matching (D-03). The tool must not over-merge. |
| BR-03 | For a merged item, the **latest mention by meeting date** determines its status: a later `[x]` marks the item done. A later `[ ]` after an earlier `[x]` reopens it, unless BR-05 applies. |
| BR-04 | For a merged item, the **latest mention that contains a due date** determines the due date. A later mention with no due date does not erase an earlier one. Example: "Rahul to review the schema mapping doc by Monday" (09-03) then "…review the schema mapping doc" (09-17) keeps the resolved Monday from 09-03. |
| BR-05 | A manual `done` (from the `done` command) takes precedence over the notes. It is reverted only by a **newer** note (meeting date after the manual completion date) that lists the item as `[ ]` (D-04). |
| BR-06 | Items marked `[x]` in their **only** mention are stored with status `done`. |

### 8.2 Owners

| ID | Rule |
|---|---|
| BR-07 | An owner written as a first name only is resolved against that meeting's attendee list. If **exactly one** attendee has that first name, the owner is that attendee's full name. |
| BR-08 | An owner written with an initial (e.g. `Priya N.`, `Priya S.`) is resolved to the attendee whose first name and surname initial match. |
| BR-09 | If a first name matches **more than one** attendee (e.g. `Priya` at a meeting with Priya Nair and Priya Shah), or the note has no attendee list and the name is ambiguous across all known people, the item is stored with owner status **ambiguous**, keeps the raw name, and is reported as a warning. It is never silently assigned to one of them. |
| BR-10a | Placeholder owners `Everyone`, `Team`, `TBD`, `Someone`, `Owner` (case-insensitive), and lines with no owner pattern at all (e.g. "Book the venue"), produce **unowned** items. Unowned items are stored and listed, but never included in a follow-up. |
| BR-10b | Multi-owner items (`Anita & Rahul`) are stored as one item with several owners. The item appears in each owner's `list` and `followup`. |

### 8.3 Due-date resolution
(All relative to the **meeting date** M. "Next occurrence" means the first matching day **after** M.)

| ID | Rule | Example (M = Tue 2026-09-01) |
|---|---|---|
| BR-10 | Absolute dates (`2026-09-08`, `10 Sep`, `25 Sep`, `Oct 3rd`, `15 October`, `Wed 16 Sep`, `Saturday 10 Oct`) resolve to that date. If the year is missing, use M's year, or the following year if that date would be more than 6 months before M. | `by 10 Sep` → 2026-09-10 |
| BR-11 | Weekday names and abbreviations (`Friday`, `Wed`, `Mon`, `Wednesday`) resolve to the next occurrence of that weekday after M. | `by Friday` → 2026-09-04 |
| BR-12 | `next <weekday>` resolves to that weekday in the **following** week (the week after the one containing M). | M = Mon 2026-10-05: `next Tuesday` → 2026-10-13 |
| BR-13 | `tomorrow` / `EOD tomorrow` → M + 1. `EOD` / `today` → M. `end of week` → the Friday of M's week. `end of next week` → the Friday of the following week. `end of month` → the last day of M's month. | `end of next week` → 2026-09-11 |
| BR-14 | Vague periods (`mid-October` → 15th; `by November` → last day of November). `for <date|month>` is **not** a deadline (it names what is being scheduled), so it gives no due date (spec TD-03) shall resolve to a documented convention (D-06). If no convention covers a phrase, the item is stored with **no resolved due date**, the raw phrase is kept, and a warning is reported. |
| BR-15 | Phrases that are not deadlines (`from 9 Oct` = a start date, `on <date>` = event date) follow D-07. Default: `on <date>` is treated as the due date, and `from <date>` is treated as a start date, so the item has no due date. |

### 8.4 Status

| ID | Rule |
|---|---|
| BR-16 | Stored status is one of `open` or `done`. |
| BR-17 | **Overdue** is computed at query time, not stored: an item is overdue when it is `open` AND it has a resolved due date AND that due date is **strictly before** today. An item due today is not overdue. |
| BR-18 | Items with no due date can never be overdue. They are always `open` until done. |

### 8.5 Follow-up

| ID | Rule |
|---|---|
| BR-19 | Follow-up emails are created as **drafts only**. The tool never sends, schedules or queues a send. |
| BR-20 | One draft per owner per `followup` invocation. Overdue items are listed first, then open items by due date. |
| BR-21 | Unowned and ambiguous-owner items are never included in any follow-up. |

### 8.6 Malformed input

| ID | Rule |
|---|---|
| BR-22 | A malformed note (FR-09) contributes **zero** items. Partial imports from a malformed file are not allowed. |
| BR-23 | Every skipped or ignored file appears in the ingest report with one reason from a fixed set: `empty file`, `not text / binary`, `missing meeting header`, `missing or unparseable date`, `not a .md file`. |

## 9. Constraints

| ID | Constraint |
|---|---|
| C-01 | Delivered as a CLI named `actiontrack` with exactly the four commands specified. |
| C-02 | Email integration must use the **Gmail MCP connector**, and only for draft creation. |
| C-03 | Time box: about one hour for the whole assignment. Code plus **all** Claude Code conversation exports (`/export`) must be pushed to git. |
| C-04 | Must work against the provided `notes/` sample (36 files, including deliberately malformed ones) without manual clean-up of the inputs. |
| C-05 | Source note files are read-only. The tool must never modify them. |
| C-06 | Phases (requirements, design, implementation, …) are carried out in separate Claude Code sessions and handed over through files in `docs/`. |

## 10. Assumptions

| ID | Assumption |
|---|---|
| A-01 | The meeting date in the note body is authoritative. The date in the file name is **not** used to repair a missing or bad body date (see D-08). |
| A-02 | Only checkbox lines are action items. Prose, tables and `ACTION:` lines are not (see D-09). |
| A-03 | Attendee names are written as "First Last", and the first token is the first name. |
| A-04 | The same person is written with the same full name across meetings. |
| A-05 | "Today" defaults to the system date in local time. Dates carry no time zone. |
| A-06 | The sample notes are English. Weekday and month names are English. |
| A-07 | Owner email addresses are not in the notes and must come from outside (see D-05). |
| A-08 | The Gmail MCP connector is authenticated to the operator's account before `followup` is run. |
| A-09 | A single operator uses the tool on one machine. There is no concurrent access to the store. |
| A-10 | Reconstructed parts of the problem statement (see `00-problem-statement.md`) reflect the intended brief. |

## 11. Dependencies

| ID | Dependency | Used by |
|---|---|---|
| DEP-01 | Gmail MCP connector (create-draft capability) and its authentication | `followup` |
| DEP-02 | A way for the CLI to reach that connector: run as an MCP client, or hand the draft to Claude Code, which holds the connector (D-01) | `followup` |
| DEP-03 | A people directory mapping full names to email addresses (D-05) | `followup` |
| DEP-04 | Local writable storage for the item store | all |
| DEP-05 | Language runtime and date-parsing support (chosen in design) | all |
| DEP-06 | `notes/` sample folder as test fixture | tests |

## 12. Edge Cases

Every case below was observed in the sample `notes/` folder unless it is marked *(hypothetical)*.

### 12.1 Malformed / unusual files
| # | Case | File | Expected behaviour |
|---|---|---|---|
| E-01 | Empty file (0 bytes) | `2026-09-09-notes-final-v2.md` | Skip, reason `empty file` |
| E-02 | Binary content (PNG bytes inside a `.md`) | `scratch.md` | Skip, reason `not text / binary`, no crash |
| E-03 | No header, no date, no attendees, but contains checkboxes | `untitled.md` | Skip, reason `missing meeting header`. Its items are **not** imported. |
| E-04 | Unparseable date `sometime last week` | `2026-10-03-sales-pipeline.md` | Skip, reason `missing or unparseable date` |
| E-05 | Non-`.md` file containing a checkbox | `2026-09-19-offsite-draft.txt` | Ignore, reason `not a .md file` |
| E-06 | Missing `Attendees:` line | `2026-09-23-standup.md` | Ingest with a warning. Owners resolved per BR-07/BR-09. |
| E-07 | YAML front matter instead of plain header | `2026-09-16-standup.md`, `2026-09-30-standup.md` | Parse normally |
| E-08 | Long-form dates `9 September 2026`, `Monday, 14 September 2026` | `2026-09-09-qa-standup.md`, `2026-09-14-onboarding-flow-design.md` | Parse normally |
| E-09 | Non-UTF-8 text encoding *(hypothetical)* | — | Try a fallback encoding, otherwise skip as `not text / binary` |

### 12.2 Lines that look like tasks but are not
| # | Case | File | Expected |
|---|---|---|---|
| E-10 | Checkbox inside a fenced code block (auditor template) | `2026-10-09-security-review.md` | Not extracted |
| E-11 | Checkbox inside an HTML comment | `2026-10-09-security-review.md` | Not extracted |
| E-12 | Checkbox inside a block quote ("customer success's wish") | `2026-09-21-incident-review.md` | Not extracted. The real "Karan to refund affected customers" below it, which has no due date, **is** extracted. |
| E-13 | Action in a Markdown table row | `2026-09-30-q4-offsite.md` | Not extracted (per A-02, D-09) |
| E-14 | `ACTION: …` line | `2026-09-30-q4-offsite.md` | Not extracted (per A-02, D-09) |
| E-15 | Checkboxes outside an "Action items" section | `2026-09-30-q4-offsite.md` | **Extracted**. Location in the note does not matter. |

### 12.3 Bullet / checkbox syntax
| # | Case | Expected |
|---|---|---|
| E-16 | `*` and `+` bullets (`2026-10-02-finance-sync.md`, `2026-09-30-q4-offsite.md`) | Extracted |
| E-17 | Indented (nested) checkbox | Extracted as an independent item |
| E-18 | Upper-case `[X]` | Treated as done |

### 12.4 Owners
| # | Case | File | Expected |
|---|---|---|---|
| E-19 | `Priya` at a meeting with only Priya Nair | `2026-09-01-…kickoff.md` | → Priya Nair |
| E-20 | `Priya` at a meeting with only Priya Shah | `2026-09-03-billing-migration-sync.md` | → Priya Shah |
| E-21 | `Priya` with both Priyas attending | `2026-09-17-…`, `2026-09-30-q4-offsite.md` | Ambiguous, warn |
| E-22 | `Priya N.` / `Priya S.` | `2026-09-08-…`, `2026-09-29-…` | → Priya Nair / Priya Shah |
| E-23 | `Rahul` with both Rahuls attending | `2026-09-30-q4-offsite.md`, `2026-10-07-standup.md` | Ambiguous, warn |
| E-24 | `Rahul` with no attendee list | `2026-09-23-standup.md` | Ambiguous (two known Rahuls), warn |
| E-25 | `@anita:` handle style | `2026-09-18-design-review.md` | → Anita Desai |
| E-26 | `Anita & Rahul` | `2026-09-18-design-review.md` | Two owners: Anita Desai, Rahul Mehta (the only Rahul at that meeting) |
| E-27 | `Lena (with Priya)` | `2026-09-18-design-review.md` | Owner Lena Fischer, collaborator noted |
| E-28 | `Everyone`, `Team`, `TBD`, `Someone`, `Owner` | various | Unowned |
| E-29 | No owner at all (`Book the venue`) | `.txt` (ignored), *(hypothetical in .md)* | Unowned |

### 12.5 Due dates (relative to the meeting date)
| # | Phrase | File / meeting date | Resolves to |
|---|---|---|---|
| E-30 | `by Friday` | 2026-09-01 (Tue) | 2026-09-04 |
| E-31 | `by tomorrow` | 2026-09-02 | 2026-09-03 |
| E-32 | `by EOD tomorrow` | 2026-09-21 | 2026-09-22 |
| E-33 | `by EOD` | 2026-10-08 | 2026-10-08 |
| E-34 | `by end of next week` | 2026-09-03 (Thu) | 2026-09-11 |
| E-35 | `by end of month` | 2026-09-14 | 2026-09-30 |
| E-36 | `by next Tuesday` | 2026-10-05 (Mon) | 2026-10-13 |
| E-37 | `by Oct 3rd`, `results due 15 October` | 2026-09-30 | 2026-10-03, 2026-10-15 |
| E-38 | `by mid-October` | 2026-09-30 | 2026-10-15 (per D-06) |
| E-39 | `for November` ("schedule the QBR for November") | 2026-10-14 | No due date. Phrase stays in the task (spec TD-03). |
| E-40 | `from 9 Oct` (start date) | 2026-09-29 | No due date (per D-07) |
| E-41 | `on 2026-10-14` | 2026-10-06 | 2026-10-14 |
| E-42 | `— proposal by 2026-10-09` | 2026-10-02 | 2026-10-09 |
| E-43 | `by Friday` when the meeting itself is a Friday *(e.g. 2026-10-02)* | — | Next Friday, 2026-10-09 (per BR-11 / D-02) |
| E-44 | No due phrase | various | No due date, never overdue |

### 12.6 Duplicates and status
| # | Case | Expected |
|---|---|---|
| E-45 | Same task reworded slightly ("send **the** revised quote" vs "send revised quote") across 09-01 / 09-08 / 09-15, ticked `[x]` on 09-15 | One item, status done |
| E-46 | Same task re-listed with a new due date (Rahul pagination bug 09-15 no date → 09-22 "by Wednesday") | One item, due date from 09-22 |
| E-47 | Same task repeated identically, still open (`Karan to freeze invoice edits from 9 Oct`, 09-29 and 10-08) | One item, two source mentions |
| E-48 | Done in a later note but no longer mentioned after that | Stays done |
| E-49 | Manual `done`, then re-ingest of the same files | Stays done |

## 13. Acceptance Criteria

All criteria assume the sample `notes/` folder, a fresh store, and `--today 2026-10-15` unless stated otherwise.

### Ingest
| ID | Criterion |
|---|---|
| AC-01 | `actiontrack ingest notes/` exits `0` and never prints a stack trace. |
| AC-02 | The report lists exactly these skipped files with these reasons: `2026-09-09-notes-final-v2.md` → empty file; `scratch.md` → not text / binary; `untitled.md` → missing meeting header; `2026-10-03-sales-pipeline.md` → missing or unparseable date. |
| AC-03 | The report lists `2026-09-19-offsite-draft.txt` as ignored (not .md). |
| AC-04 | The report warns that `2026-09-23-standup.md` has no attendees. |
| AC-05 | No item exists with the task text "Owner to remediate finding", "buy hardware tokens", or "refresh the brand kit", and no item comes from the block-quoted refund line. |
| AC-06 | Items exist for the `*`, `+` and indented checkbox lines in `2026-09-30-q4-offsite.md` and `2026-10-02-finance-sync.md`. |
| AC-07 | Running ingest a second time reports 0 items created and 0 statuses changed, and the item count and every item ID are unchanged. |
| AC-08 | There is exactly **one** item for "send revised quote to Acme" owned by Priya Nair. Its status is `done` and it lists 3 source mentions. |
| AC-09 | "Sam to confirm cloud budget with finance" is a single item with status `done` (ticked on 09-22). |
| AC-10 | "Rahul to review the schema mapping doc" (Rahul Verma) has resolved due date 2026-09-07 (Monday after 09-03) and 2 source mentions. |

### Owners
| ID | Criterion |
|---|---|
| AC-11 | "Priya to send the revised quote to Acme by Friday" (09-01) has owner Priya Nair. "Priya to draft the test plan…" (09-03) has owner Priya Shah. |
| AC-12 | "Priya S. to run the invoice rounding tests" → Priya Shah. "Priya N. to notify customers…" → Priya Nair. |
| AC-13 | "Priya to own the hiring plan…" and "Rahul to prepare the architecture overview…" (09-30 offsite) have owner status ambiguous and appear as warnings in the ingest report. |
| AC-14 | "Anita & Rahul to agree on the component API" appears in both `list --owner "Anita Desai"` and `list --owner "Rahul Mehta"`. |
| AC-15 | Items owned by Everyone / Team / TBD / Someone are listed as unowned and appear in no follow-up. |
| AC-16 | `list --owner Priya` does not return items. It prints the candidates "Priya Nair" and "Priya Shah" and exits non-zero. `list --owner Meera` returns Meera Iyer's items. |

### Dates and status
| ID | Criterion |
|---|---|
| AC-17 | The resolved due dates match table §12.5 for E-30 to E-42. |
| AC-18 | With `--today 2026-10-15`, `list --status overdue` includes "Sam to enable MFA on all admin accounts" only if its due date (2026-10-16) is before today. It does **not**. With `--today 2026-10-17`, it does. |
| AC-19 | An open item due exactly on `--today` is not shown by `--status overdue` but is shown by `--status open`. |
| AC-20 | Items with no due date never appear in `--status overdue` and never appear in `--due-before` results. |
| AC-21 | `list --due-before 2026-09-10` returns only items with a resolved due date of 2026-09-09 or earlier. |
| AC-22 | `list --owner "Karan Joshi" --status overdue` returns the intersection of both filters. |
| AC-23 | `list --status pending` and `list --due-before notadate` exit non-zero with a readable error. |

### Done
| ID | Criterion |
|---|---|
| AC-24 | `done <id>` on an open item makes it show as `done` in `list`, and it no longer appears in `--status open` or `--status overdue`. |
| AC-25 | `done <id>` run twice succeeds both times. The second run reports "already done". |
| AC-26 | `done ZZZ999` (unknown) exits non-zero with "no item with id ZZZ999". |
| AC-27 | After `done <id>`, re-running `ingest notes/` leaves the item `done`. |

### Follow-up
| ID | Criterion |
|---|---|
| AC-28 | `followup "Karan Joshi" --dry-run` prints one email that contains every open and overdue Karan item (overdue first) and no done items, and makes no connector call. |
| AC-29 | `followup "Karan Joshi"` creates exactly **one** Gmail draft (verifiable in Gmail Drafts) addressed to Karan's configured address, and prints its draft ID. No message appears in Sent. |
| AC-30 | A code-level check confirms that no send-message operation of the connector is referenced or invoked anywhere. |
| AC-31 | `followup Priya` creates no draft and lists the candidates Priya Nair and Priya Shah. |
| AC-32 | `followup` for an owner whose items are all done creates no draft and prints "nothing to follow up". |
| AC-33 | `followup` for an owner with no known email address creates no draft and prints instructions for adding one. |
| AC-34 | If the connector is unreachable, `followup` exits non-zero, prints the error and prints the composed email body. |

## 14. Unresolved Decisions

These must be settled before or during design. A proposed default is given so work is not blocked.

| ID | Decision | Options | Proposed default |
|---|---|---|---|
| **D-01** | **How does a standalone CLI call the Gmail MCP connector?** The connector lives in Claude, not in a normal program. | (a) The CLI is an MCP client of a local Gmail MCP server. (b) The CLI writes the draft payload, and Claude Code, which holds the connector, creates the draft. (c) Gmail API directly (violates C-02). | (b) for this assignment, with the connector behind an interface so (a) can replace it later |
| **D-02** | Meaning of `by <weekday>` when the meeting is on that weekday | Same day / next week's | Next week's (strictly after M) |
| **D-03** | How aggressive should duplicate matching be (exact after normalisation vs fuzzy similarity)? | Exact-normalised / fuzzy with threshold | Exact-normalised. Avoid false merges. |
| **D-04** | Can a later `[ ]` in the notes reopen a manually done item? | Never / only if newer / always | Only if the note's meeting date is after the manual done date |
| **D-05** | Where do owner email addresses come from? | Config file `people.yaml` / CLI `--to` flag / Gmail contacts lookup | Config file, with a `--to` override |
| **D-06** | Conventions for vague periods (`mid-<month>`, `for <month>`, `end of month`) | Resolve / leave undated | `mid` = 15th, `by <month>` / `end of month` = last day. `for <month>` = not a due date (**resolved in spec TD-03**) |
| **D-07** | `from <date>` and `on <date>` phrases | Due / start / ignore | `on` = due date. `from` = no due date, phrase kept. |
| **D-08** | Use the file-name date when the body date is missing or bad? | Yes / No | No. Treat as malformed (keeps E-04 as a malformed case). |
| **D-09** | Extract table rows and `ACTION:` lines? | Yes / No | No (checkbox only). Report them as "possible actions not imported". |
| **D-10** | Recurse into sub-folders? | Yes / No | No |
| **D-11** | Ambiguous owners: offer a command to resolve them manually (e.g. `assign <id> <owner>`)? | Add command / leave as warning | Leave as warning (keep to the four commands) |
| **D-12** | Should missing attendees (E-06) be a warning or make the note malformed? | Warning / malformed | Warning |
| **D-13** | Store format and location | JSON file / SQLite | Decide in design |
| **D-14** | Garbled parts of the problem statement (definition of "Overdue…", follow-up wording) | — | Use the reconstruction in `00-problem-statement.md`. Confirm with the assignment owner if possible. |
