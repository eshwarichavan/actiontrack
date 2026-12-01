# ActionTrack — Technical Specification

| | |
|---|---|
| Version | 1.1, **approved** (TD-01…TD-09 approved 2026-12-01; §16 API added) |
| Date | 2026-12-01 |
| Based on | `docs/requirements.md` v1.0 |
| Status | Approved. Next: `docs/test-cases.md` |

Every section lists the requirement IDs it implements in a **Traces:** line.

---

## 1. System Architecture

**Traces:** NFR-07, NFR-09, NFR-10, NFR-11, C-01, C-02

### 1.1 Stack
| Concern | Choice | Reason |
|---|---|---|
| Language | Python ≥ 3.11 (dev machine: 3.14) | Available, rich stdlib, fast to build |
| CLI | `argparse` (stdlib) | No dependency. Sub-commands and help built in. |
| Dates | `datetime` + our own resolver (`dates.py`) | Deterministic and fully specified (§7). No NLP libraries. |
| Front matter | Own minimal parser (`key: value`, `key: [a, b]`) | Avoids PyYAML and the risk of unsafe loading |
| Store | One JSON file, atomic replace | Small data (≈100 items). Easy to inspect and diff. |
| Gmail | `DraftSender` interface, MCP-backed (§13) | Connector requirement C-02 |
| Tests | `pytest` (dev dependency only) | — |

Runtime dependencies: **none beyond stdlib**. An optional extra `actiontrack[mcp]` adds the official `mcp` Python SDK, used only by the direct MCP sender (§13.3).

### 1.2 Modules
```
src/actiontrack/
  cli.py        argparse, output rendering, exit codes          (no business logic)
  service.py    use-cases: ingest(), list_items(), mark_done(), followup()
  scanner.py    list folder, classify files, read bytes safely
  parser.py     header/front matter, line state machine, checkbox extraction
  owners.py     owner grammar, People directory, resolution
  dates.py      meeting-date parsing, due-phrase detection + resolution
  dedupe.py     normalisation, dedupe key, merge
  status.py     effective status, overdue
  store.py      JSON load/save, schema version, atomic write, ID allocation
  followup.py   compose email, DraftSender + implementations
  api.py        local HTTP API (§16): routing, auth, JSON (de)serialisation. Calls service.py only.
  models.py     dataclasses: Note, Mention, ActionItem, Person, IngestReport, Draft
  errors.py     exception hierarchy (§11)
```
Dependency direction: `cli | api → service → {scanner, parser, owners, dates, dedupe, status, store, followup} → models/errors`. Only `scanner`, `store`, `followup` senders and `cli` perform I/O.

### 1.3 Ingest pipeline (data flow)
```
folder ─► scanner ─► [.md files] ─► parser.parse_header() ──► valid Notes / malformed (reason)
                         │                                           │
                         └─► ignored (not .md)                       ▼
                                          Pass 1: build People directory from all attendees
                                                                     ▼
                                Pass 2 (notes sorted by meeting date, then file name):
                                parser.extract_items ─► owners.resolve ─► dates.resolve
                                                                     ▼
                                       dedupe.merge(into store) ─► store.save (atomic)
                                                                     ▼
                                                              IngestReport ─► cli
```

---

## 2. CLI Command Contracts

**Traces:** FR-01…FR-41, C-01

### 2.0 Global conventions
```
actiontrack [--store PATH] [--today YYYY-MM-DD] [--people PATH] [-v|--verbose] [-q|--quiet] <command> ...
```
| Option | Default | Meaning | Req |
|---|---|---|---|
| `--store PATH` | `$ACTIONTRACK_STORE`, else `./.actiontrack/store.json` | Item store location | FR-41 |
| `--today DATE` | system local date | Reference "today" for overdue | FR-40 |
| `--people PATH` | `./people.json` | Name → email directory (§13.2) | FR-38 |
| `-v` / `-q` | normal | More / less report detail | FR-11 |
| `--help` | — | Usage + examples on every command | FR-39 |

Global options are also accepted after the sub-command (`actiontrack list --today 2026-10-15`).

**Exit codes (all commands)**
| Code | Meaning |
|---|---|
| 0 | Success (including "no results", "already done", "nothing to follow up") |
| 1 | Runtime failure: store unreadable or corrupt, Gmail connector error, I/O error |
| 2 | Usage / validation error: bad option value, missing argument, folder not found |
| 3 | Not found: unknown item ID, unknown owner, owner has no email |
| 4 | Ambiguous owner name (several people match) |

**Streams:** results go to stdout. Warnings and errors go to stderr. No stack traces: unexpected exceptions are caught in `cli.main`, printed as `error: internal error: <message> (run with -v for details)`, and exit 1. With `-v`, the traceback is printed.

### 2.1 `ingest`
| | |
|---|---|
| Syntax | `actiontrack ingest <folder> [--json]` |
| Arguments | `folder`: directory path (spaces allowed) |
| Options | `--json`: print the report as JSON instead of text |
| Validation | Folder exists and is a directory, else exit 2 `error: folder not found: <path>`. Folder readable, else exit 1. |
| Behaviour | §1.3 pipeline. Non-recursive (D-10). Store is created if absent. All items are merged in memory, then one atomic save. |
| Traces | FR-01…FR-16, BR-01…BR-15, BR-22, BR-23 |

Success output (exit 0):
```
Ingested notes/ (36 files)
  notes ingested : 30
  notes skipped  : 4
    - 2026-09-09-notes-final-v2.md   empty file
    - 2026-10-03-sales-pipeline.md   missing or unparseable date ("sometime last week")
    - scratch.md                     not text / binary
    - untitled.md                    missing meeting header
  files ignored  : 1
    - 2026-09-19-offsite-draft.txt   not a .md file
  items          : 98 total, 61 created, 37 merged into existing, 0 status changes
  warnings       : 9
    - 2026-09-23-standup.md          no attendee list
    - 2026-09-30-q4-offsite.md:16    ambiguous owner "Priya" (Priya Nair, Priya Shah)
    - 2026-09-30-q4-offsite.md:20    possible action in table row not imported
    ...
```
(The counts above are illustrative. Real numbers come from the implementation and are fixed in test-cases.md.)

Failure examples:
```
$ actiontrack ingest nope/
error: folder not found: nope/                          (exit 2)
$ actiontrack ingest notes/      # store file corrupt
error: store is corrupt: .actiontrack/store.json (invalid JSON at line 3). Fix or delete it.   (exit 1)
```

### 2.2 `list`
| | |
|---|---|
| Syntax | `actiontrack list [--owner NAME] [--status open\|done\|overdue] [--due-before DATE] [--json]` |
| Arguments | none |
| Options | `--owner`: full name or unique first name, case-insensitive (§6.5). `--status`: effective status (§9). `--due-before`: ISO date, strict `<`. `--json`: machine output. |
| Validation | status ∉ {open, done, overdue} → exit 2. Date not `YYYY-MM-DD` → exit 2. Owner unknown → exit 3. Owner ambiguous → exit 4 with candidates. |
| Behaviour | Load store, compute effective status with `--today`, apply filters with AND, sort, render. |
| Sorting | Resolved due date ascending, undated last. Then owner display name. Then ID. (FR-23) |
| Traces | FR-17…FR-25, BR-16…BR-18 |

Text output (exit 0):
```
ID      STATUS   DUE         OWNER         TASK                                         SOURCE
a3f9c2  OVERDUE  2026-09-04  Priya Nair    send the revised quote to Acme               2026-09-01-quote-portal-kickoff.md (+2)
7be014  open     2026-10-16  Sam Okafor    enable MFA on all admin accounts             2026-10-09-security-review.md
c01d9e  done     2026-09-07  Rahul Verma   review the schema mapping doc                2026-09-03-billing-migration-sync.md (+1)
5d2a11  open     —           (unowned)     update the CRM notes  [Someone]              2026-09-10-acme-renewal-prep.md
e9b770  open     2026-10-02  Priya?        own the hiring plan for the two QA roles     2026-09-30-q4-offsite.md
                              (Nair|Shah)
12 items (3 overdue)
```
- `OVERDUE` is upper-case so it stands out (FR-22). The source shows the first mention plus a count of the others.
- Owner display: full name; `A & B` for multiple owners; `(unowned)` plus the raw placeholder; `<First>? (Surname|Surname)` for ambiguous owners.
- Long tasks are truncated to the terminal width with `…`. `--json` is never truncated.

Empty result: `No matching items.` (exit 0, FR-25).

Errors:
```
$ actiontrack list --status pending
error: --status must be one of: open, done, overdue (got "pending")      (exit 2)
$ actiontrack list --due-before notadate
error: --due-before must be a date in YYYY-MM-DD format (got "notadate")  (exit 2)
$ actiontrack list --owner Priya
error: "Priya" matches more than one person: Priya Nair, Priya Shah. Use the full name.  (exit 4)
$ actiontrack list --owner Bob
error: no person named "Bob". Known people: Anita Desai, Karan Joshi, ...  (exit 3)
```

### 2.3 `done`
| | |
|---|---|
| Syntax | `actiontrack done <id>` |
| Arguments | `id`: item ID (case-insensitive, a unique prefix of ≥ 4 characters is accepted) |
| Validation | Unknown ID → exit 3. Prefix matches several → exit 2 listing them. |
| Behaviour | Set `manual_done_on = --today`. Save atomically. |
| Traces | FR-26…FR-29, BR-05 |

```
$ actiontrack done a3f9c2
Marked a3f9c2 as done: "send the revised quote to Acme" (Priya Nair)        (exit 0)
$ actiontrack done a3f9c2
a3f9c2 is already done.                                                      (exit 0)
$ actiontrack done ZZZ999
error: no item with id ZZZ999                                                (exit 3)
```

### 2.4 `followup`
| | |
|---|---|
| Syntax | `actiontrack followup <owner> [--dry-run] [--to EMAIL] [--sender outbox\|mcp]` |
| Arguments | `owner`: full name or unique first name (§6.5) |
| Options | `--dry-run`: print the email, no connector call. `--to`: override the recipient address. `--sender`: draft transport (§13), default `outbox`. |
| Validation | Owner unknown → 3. Ambiguous → 4. No email in directory and no `--to` → 3. `--to` must look like an address (`x@y.z`, no CR/LF) → else 2. |
| Behaviour | Collect the owner's items with effective status open or overdue (multi-owner items included, unowned/ambiguous never). If none: `Nothing to follow up for <name>.`, exit 0, no draft. Otherwise compose (§13.4) and hand to the `DraftSender`. **Never sends.** |
| Traces | FR-30…FR-38, BR-19…BR-21, NFR-03 |

```
$ actiontrack followup "Karan Joshi" --dry-run
To: karan.joshi@example.com
Subject: Follow-up: 4 open action items (3 overdue)
---
Hi Karan,
...                                                                          (exit 0)

$ actiontrack followup "Karan Joshi"
Draft created for Karan Joshi <karan.joshi@example.com>: 4 items (3 overdue).
Draft id: r-81236...  Review it in Gmail → Drafts. ActionTrack never sends email.   (exit 0)

$ actiontrack followup Priya
error: "Priya" matches more than one person: Priya Nair, Priya Shah. Use the full name.   (exit 4)
$ actiontrack followup "Lena Fischer"
error: no email address for Lena Fischer. Add it to people.json or pass --to.            (exit 3)
$ actiontrack followup "Karan Joshi" --sender mcp      # server unreachable
error: Gmail connector failed: connection refused. Draft was NOT created. Email below:
<composed email>                                                             (exit 1)
```

---

## 3. Input and Output Formats

**Traces:** FR-01, FR-02, FR-11, FR-17, NFR-06

### 3.1 Input: meeting note
Encoding: UTF-8 (BOM allowed). Line endings: LF or CRLF (normalised on read). Max size: 1 MiB (larger → skipped, `file too large`).

**Format A — plain header**
```
# Meeting: <title>
Date: <meeting date>
Attendees: <Name>, <Name>, ...
<body>
```
**Format B — front matter**
```
---
title: <title>
date: <meeting date>
attendees: [<Name>, <Name>]
---
<body>
```
Header keys are case-insensitive. Lines before the first `## ` heading (format A) or between the `---` fences (format B) form the **header block**.

### 3.2 Input: people directory (`people.json`)
```json
{ "people": [ { "name": "Karan Joshi", "email": "karan.joshi@example.com" } ] }
```
Used only for email lookup (§13.2). Names must match attendee full names exactly. Unknown keys are ignored.

### 3.3 Outputs
- Text output for humans (formats in §2).
- `--json` on `ingest` / `list`: a stable JSON document (`{"items":[...]}` / the `IngestReport` dataclass as JSON). Dates are ISO strings.
- Outbox draft files (§13.3).

---

## 4. Markdown Parsing Rules

**Traces:** FR-02, FR-03, FR-05, FR-09, FR-10, BR-22, BR-23, E-01…E-15

### 4.1 File classification (scanner) — in this order, first failure wins
| Step | Check | Result |
|---|---|---|
| 1 | Extension ≠ `.md` (case-insensitive), or not a regular file | **ignored**: `not a .md file` |
| 2 | Size 0, or only whitespace after decode | malformed: `empty file` |
| 3 | Size > 1 MiB | malformed: `file too large` |
| 4 | Contains a NUL byte in the first 8 KiB, or UTF-8 decode fails (also tries `utf-8-sig`) | malformed: `not text / binary` |
| 5 | No header block: neither a `# ` heading nor front matter nor a `Date:` line in the first 15 non-blank lines | malformed: `missing meeting header` |
| 6 | Header present but no `Date`/`date` key, or its value fails §7.1 | malformed: `missing or unparseable date` |
| 7 | Header has no attendees key, or an empty list | **valid**, warning `no attendee list` (FR-10, D-12) |

Sample mapping: E-01 → 2, E-02 → 4 (`scratch.md` contains NUL bytes from the PNG), E-03 → 5, E-04 → 6, E-05 → 1, E-06 → 7.

### 4.2 Header extraction
- Title: `# Meeting: X` → `X`. Any other `# X` → `X`. Front-matter `title`. Otherwise the file name stem.
- Attendees: split on `,`, trim, drop empties. Front matter accepts `[a, b]` or a comma string. Duplicates are removed while keeping order.

### 4.3 Body line state machine
The body is scanned line by line. These regions are **excluded** from item extraction (FR-05):
| Region | Start | End |
|---|---|---|
| Fenced code | line matching `^\s*(```|~~~)` | the matching fence. An unclosed fence runs to EOF. |
| HTML comment | `<!--` anywhere | `-->`. Can be single- or multi-line. Text outside the comment on the same line is still scanned. |
| Block quote | line matching `^\s*>` | that line only |
| Table row | line matching `^\s*\|` | that line only |
| Front matter | first line `---` | closing `---` |

Lines in table rows whose cells look like `Owner | Action | Due`, and lines starting with `ACTION:` (case-insensitive), are **not** imported. They are reported as warning `possible action not imported (table row | ACTION: line)` (D-09).

---

## 5. Action Item Extraction Rules

**Traces:** FR-04, FR-06, FR-07, BR-06, E-15…E-18

### 5.1 Checkbox line grammar
```
^(?P<indent>\s*)(?P<bullet>[-*+])\s+\[(?P<mark>[ xX])\]\s*(?P<text>.+?)\s*$
```
- Any indentation is accepted. Nested items are independent (E-17).
- `mark` = space → `open`. `x`/`X` → `done` (E-18).
- The location in the document does not matter. Items outside "Action items" sections count (E-15).
- An empty `text` → line ignored with a warning `empty action item`.

### 5.2 Text decomposition
`text` → **owner part** (§6.1) + **remainder**. Remainder → **task** + optional **due phrase** (§7.2).

### 5.3 Mention record (one per checkbox line)
| Field | Example |
|---|---|
| `file` | `2026-09-01-quote-portal-kickoff.md` |
| `line` | 9 |
| `meeting_date` | 2026-09-01 |
| `meeting_title` | Quote portal kickoff |
| `raw_text` | `Priya to send the revised quote to Acme by Friday` |
| `owner_raw` | `Priya` |
| `owners` | `["Priya Nair"]` (resolved) |
| `owner_state` | `resolved` \| `ambiguous` \| `unowned` \| `unknown` |
| `owner_candidates` | for ambiguous: `["Priya Nair","Priya Shah"]` |
| `collaborators` | `["Priya"]` from `(with Priya)` |
| `task` | `send the revised quote to Acme` |
| `due_raw` | `by Friday` or null |
| `due` | `2026-09-04` or null |
| `due_note` | e.g. `start date "from 9 Oct", not a deadline` |
| `checked` | false |

---

## 6. Owner Identification and Resolution

**Traces:** FR-07, FR-18, FR-31, BR-07, BR-08, BR-09, BR-10a, BR-10b, BR-21, E-19…E-29

### 6.1 Owner grammar (applied to the start of `text`)
Name token `N` = `[A-Z][a-zA-Z'’-]+`, optionally followed by an initial `\s+[A-Z]\.`.
| # | Pattern | Example | Result |
|---|---|---|---|
| 1 | `@handle:` + task | `@anita: audit colour contrast…` | owner_raw `anita` |
| 2 | `N( & N \| and N)* (\(with N( & N)*\))? to ` + task | `Anita & Rahul to agree…` / `Lena (with Priya) to collect…` | owners raw `[Anita, Rahul]` / `Lena` + collaborator `Priya` |
| 3 | Pattern 2 where `N` is a placeholder (`Everyone`, `Team`, `TBD`, `Someone`, `Owner`, `All`, `Anyone`) | `TBD to write the changelog` | unowned, raw placeholder kept |
| 4 | anything else | `Book the venue` | unowned, owner_raw null, task = full text |

The verb `to` must follow the owner part. "Sam to cut cloud costs by 10%" → owner `Sam`, task `cut cloud costs by 10% …`.

### 6.2 People directory
Built in **pass 1** from the attendee lists of all valid notes: a set of full names, indexed by lower-case first name and by (first name, surname initial). Example from the sample: `priya → {Priya Nair, Priya Shah}` and `rahul → {Rahul Mehta, Rahul Verma}`.

### 6.3 Resolution algorithm (per owner token, per note)
```
token = first name (+ optional initial), case-insensitive
1. If token has an initial  → candidates = people with that first name AND surname initial
                                (look in the meeting's attendees first, then the directory)
2. Else if the note has attendees → candidates = attendees with that first name
3.    if 0 attendee matches      → candidates = directory people with that first name  (warn "owner not in attendee list")
4. Else (no attendee list)       → candidates = directory people with that first name
Result: 1 candidate → resolved; ≥2 → ambiguous (warn, BR-09); 0 → unknown (keep raw name, warn)
```
Multi-owner (`A & B`): each token is resolved independently. If any token is ambiguous or unknown, the item's `owner_state` is that worst state. The resolved tokens are still attached.

### 6.4 Worked examples (sample notes)
| Line | Attendees | Result |
|---|---|---|
| `Priya to send the revised quote…` (09-01) | Priya Nair only | Priya Nair |
| `Priya to draft the test plan…` (09-03) | Priya Shah only | Priya Shah |
| `Priya to sign off the cutover checklist` (09-17) | both Priyas | ambiguous |
| `Priya S. to run the invoice rounding tests` (09-29) | both | Priya Shah |
| `Rahul to rebase the feature branch` (09-23) | none | ambiguous (directory has 2 Rahuls) |
| `Anita & Rahul to agree…` (09-18) | Rahul Mehta only | Anita Desai + Rahul Mehta |

### 6.5 Owner lookup for `--owner` / `followup <owner>`
Input is matched case-insensitively: (1) exact full name → that person. (2) First name with exactly one person in the directory → that person. (3) Several → exit 4 with candidates. (4) None → exit 3. Ambiguous and unowned items are never matched by any owner (BR-21).

---

## 7. Due Date Parsing and Resolution

**Traces:** FR-03, FR-08, BR-10…BR-15, D-02, D-06, D-07, E-30…E-44

### 7.1 Meeting date formats (header)
`YYYY-MM-DD` · `D Month YYYY` · `Month D, YYYY` · `Weekday, D Month YYYY` (the weekday is ignored, with a warning if it doesn't match). Month names are full or 3-letter, case-insensitive. Anything else → malformed.

### 7.2 Locating the due phrase in the remainder
Scan the remainder for **trigger keywords** in the order they appear, and pick the **last** occurrence whose following phrase resolves (§7.3):
`by` · `due` · `on` · `before` · `from` · `until`/`till` (also preceded by `—`, `-`, `,` or `;`).
- The matched trigger + phrase (and a preceding dash or comma connector) are removed from the task. Text after the phrase (e.g. `", results"`) is cleaned up.
- If the phrase after a trigger does **not** resolve (e.g. `by 10%`), that trigger is part of the task. Example: `cut cloud costs by 10% — proposal by 2026-10-09` → task `cut cloud costs by 10% — proposal`, due 2026-10-09.
- `for <…>` is **never** a due trigger. `schedule cutover for Saturday 10 Oct` and `schedule the QBR for November` keep that text in the task, with no due date (see TD-03).

### 7.3 Phrase resolution table (M = meeting date; "after" = strictly after M)
| Phrase (case-insensitive) | Rule | Example (M) → due |
|---|---|---|
| `YYYY-MM-DD` | literal | `2026-09-08` |
| `D Mon[th]`, `Mon[th] D(st\|nd\|rd\|th)` | that date in M's year; if > 6 months before M → next year | `10 Sep` (09-03) → 2026-09-10; `Oct 3rd` (09-30) → 2026-10-03 |
| `Weekday D Mon` | the date wins. Warn if the weekday doesn't match. | `Wed 16 Sep` → 2026-09-16 |
| `<weekday>` / abbreviation (`Mon`,`Tue(s)`,`Wed`,`Thu(r(s))`,`Fri`,`Sat`,`Sun`) | next occurrence **after** M (D-02) | `Friday` (Tue 09-01) → 09-04; `Friday` (Fri 10-02) → 10-09 |
| `next <weekday>` | the weekday in the calendar week (Mon–Sun) after M's week | `next Tuesday` (Mon 10-05) → 10-13 |
| `this <weekday>` | that weekday in M's week; if ≤ M → next occurrence | — |
| `today`, `EOD`, `end of day` | M | (10-08) → 10-08 |
| `tomorrow`, `EOD tomorrow` | M + 1 | (09-21) → 09-22 |
| `end of week`, `end of the week` | Friday of M's week (or M if M is Sat/Sun) | — |
| `end of next week` | Friday of the next week | (Thu 09-03) → 09-11 |
| `end of month`, `end of the month` | last day of M's month | (09-14) → 09-30 |
| `end of <Month>` | last day of that month | — |
| `mid-<Month>`, `mid <Month>` | 15th of that month (D-06) | (09-30) `mid-October` → 10-15 |
| `next week` | Friday of the next week | — |
| `<Month>` alone after `by`/`due`/`until` | last day of that month | `by November` → 11-30 |
| keyword `from` + any date phrase | **start date**: due = null, `due_note` = `starts <date>` (D-07) | `from 9 Oct` → no due |
| keyword `on` + date phrase | due date (event date) | `on 2026-10-14` → 10-14 |
| `<date>` (unresolvable, e.g. `<date>`, `soon`, `ASAP`, `next sprint`) | due = null, raw kept, warning `unresolved due phrase` (BR-14) | — |

Absolute day/month validation: impossible dates (`31 Sep`) → unresolved + warning.

---

## 8. Duplicate Detection and Merging Strategy

**Traces:** FR-12, FR-13, FR-14, FR-15, BR-01…BR-06, D-03, E-45…E-49

### 8.1 Normalised task (key part 1)
1. Lower-case. Unicode NFKC. `’` → `'`.
2. Remove the due phrase (§7.2). Already done in `task`.
3. Replace punctuation `—–-,.;:!?()"` with a space.
4. Remove stop-words: `the, a, an, our, their, his, her, its`.
5. Collapse whitespace.

`send the revised quote to Acme` and `send revised quote to Acme` → `send revised quote to acme`.

### 8.2 Owner key (key part 2)
- resolved: sorted full names joined by `+` → `priya nair`
- ambiguous: `?` + sorted candidates → `?priya nair|priya shah`
- unowned: `-` + lower-case placeholder (or empty) → `-someone`
- unknown: `!` + lower-case raw name

**Dedupe key** = `owner_key + "\x1f" + normalised_task`.
**Item ID** = first 6 hex characters of `sha1(dedupe key)`. On collision with a different key, extend to 8, then 10 characters (deterministic, NFR-05). IDs never change once assigned (FR-15). The store keeps the `id ↔ key` mapping.

Exact match only (D-03): `share first wireframes` ≠ `share updated wireframes` (BR-02).

### 8.3 Merge rules
Notes are processed oldest first (FR-14). For each mention:
1. Look up the key. Absent → create the item with this mention.
2. Present → if this mention `(file, line)` is already recorded, **skip** (idempotency, FR-12). Otherwise append it to `mentions`.
3. Recompute the derived fields from all mentions (pure function, so the result is independent of run history):
   - `notes_status` = `checked` of the mention with the greatest `(meeting_date, file, line)` (BR-03)
   - `due`, `due_raw`, `due_source` = from the latest mention with a non-null `due` (BR-04)
   - `task` (display) = the task of the latest mention
   - `first_seen`, `last_seen` = min/max meeting date

If a note file is edited and a line moves, the `(file, line)` pair changes and a fresh mention is added. To keep re-ingest exact, mentions are re-derived per file: on ingest, all mentions from a file that is processed again are **replaced** by the file's current mentions. Items that end up with zero mentions are kept and flagged `orphaned` (not deleted) so manual `done` history is never lost.

---

## 9. Action Item Lifecycle and Status Transitions

**Traces:** FR-19, FR-22, FR-26…FR-29, BR-03, BR-05, BR-16, BR-17, BR-18, D-04

Stored fields: `notes_status ∈ {open, done}`, `manual_done_on: date|null`.

**Stored status**
```
if manual_done_on is not None and not (latest open mention.meeting_date > manual_done_on):
    status = done
else:
    status = notes_status
```
**Effective status** (computed at query time with `today`):
```
if status == done:                          → done
elif due is not None and due < today:       → overdue      (strictly before, BR-17)
else:                                       → open         (includes items with no due date, BR-18)
```
`--status open` matches effective `open` **and** `overdue` (FR-19). `--status overdue` matches only `overdue`.

```
            [ ] mention                 later [x] mention / `done <id>`
  (new) ───────────────► OPEN ────────────────────────────────────────► DONE
                          │  ▲                                           │
             today > due  │  │ due moved later by a newer mention        │ newer [ ] mention dated
                          ▼  │                                           │ after manual_done_on (D-04),
                        OVERDUE (computed) ──── `done <id>` ──────────►  │ or later [ ] after notes [x]
                                                                         ▼
                                                                        OPEN
```

---

## 10. Data Storage Design

**Traces:** FR-12, FR-15, FR-41, NFR-04, NFR-05, NFR-11

Location: `--store` / `$ACTIONTRACK_STORE` / `./.actiontrack/store.json` (`.actiontrack/` is git-ignored).

```json
{
  "schema_version": 1,
  "updated_at": "2026-12-01",
  "items": {
    "a3f9c2": {
      "id": "a3f9c2",
      "key": "priya nair\u001fsend revised quote to acme",
      "owners": ["Priya Nair"],
      "owner_state": "resolved",
      "owner_raw": "Priya",
      "owner_candidates": [],
      "collaborators": [],
      "task": "send the revised quote to Acme",
      "due": "2026-09-11",
      "due_raw": "by Friday",
      "due_source": "2026-09-08-quote-portal-weekly.md:9",
      "due_note": null,
      "notes_status": "done",
      "manual_done_on": null,
      "orphaned": false,
      "first_seen": "2026-09-01",
      "last_seen": "2026-09-15",
      "mentions": [
        {"file": "2026-09-01-quote-portal-kickoff.md", "line": 9, "meeting_date": "2026-09-01",
         "meeting_title": "Quote portal kickoff", "raw_text": "Priya to send the revised quote to Acme by Friday",
         "checked": false, "due": "2026-09-04", "due_raw": "by Friday"}
      ]
    }
  }
}
```
- **Atomic write:** serialise → write `store.json.tmp` in the same folder → `flush` + `fsync` → `os.replace`. The old file stays valid on crash (NFR-04).
- **Deterministic output:** keys sorted, 2-space indent, UTF-8, trailing newline (NFR-05).
- **Load:** missing → empty store. Invalid JSON or unknown `schema_version` → `StoreCorruptError` (exit 1, file never overwritten).
- Concurrency: single user (A-09). No locking.

---

## 11. Error Handling

**Traces:** FR-09, FR-16, FR-24, FR-27, FR-37, NFR-01, NFR-06

```
ActionTrackError                    base. Has exit_code and a user message.
├── UsageError            (2)       bad option values, folder missing
├── NotFoundError         (3)       unknown id / person / email
├── AmbiguousOwnerError   (4)       carries the candidates
├── StoreCorruptError     (1)
├── ConnectorError        (1)       Gmail transport failure. Carries the composed draft.
└── MalformedNoteError    (—)       carries reason. Never leaves ingest: caught per file.
```
- **Per-file boundary:** `service.ingest` wraps each file in `try/except Exception`. A known `MalformedNoteError` → skip with its reason. Any **unexpected** exception while parsing a file → skip with reason `internal parse error: <type>` + warning. Ingest continues (NFR-01).
- **Per-line boundary:** an exception while parsing a single checkbox line → that line is skipped with a warning. The rest of the note still imports, because the note itself is well-formed. Note that BR-22 "zero items" applies to *malformed notes*, not to one bad line.
- `cli.main` is the only place that turns exceptions into exit codes and messages.

---

## 12. Logging and Reporting

**Traces:** FR-11, FR-36, NFR-06, NFR-11

- **IngestReport** (dataclass): `files_scanned`, `notes_ingested`, `skipped: [(file, reason, detail)]`, `ignored: [(file, reason)]`, `items_total`, `items_created`, `items_merged`, `status_changes`, `warnings: [(file, line|None, code, message)]`.
- **Warning codes:** `no_attendees`, `ambiguous_owner`, `unknown_owner`, `owner_not_attendee`, `unowned_item`, `unresolved_due`, `weekday_mismatch`, `possible_action_not_imported`, `empty_action_item`, `line_parse_error`.
- Default output: summary + skipped + ignored + the first 20 warnings (`… and N more, use -v`). `-v`: all warnings + debug lines. `-q`: one summary line.
- No log files and no telemetry (NFR-08). Traceability is through `mentions` in the store, and `list --json` shows the `file:line` of every derived value (NFR-11).

---

## 13. Gmail MCP Integration

**Traces:** FR-30…FR-38, BR-19, BR-20, NFR-03, C-02, D-01, D-05, DEP-01…DEP-03

### 13.1 Problem
The Gmail MCP connector is a tool **held by the MCP host** (Claude Code / claude.ai), not a library that a standalone CLI can import. Therefore `followup` is split into **compose** (always in the CLI) and **deliver-as-draft** (a pluggable `DraftSender`).

### 13.2 Recipient resolution (D-05)
`--to` if given, else `people.json` lookup by full name, else `NotFoundError` (exit 3). The tool never derives an address from a name.

### 13.3 DraftSender interface
```python
class DraftSender(Protocol):
    def create_draft(self, draft: Draft) -> DraftResult: ...   # the ONLY method. No send exists.
```
| Implementation | `--sender` | How it creates the draft |
|---|---|---|
| `DryRunSender` | (`--dry-run`) | Prints the draft. No side effects. |
| `OutboxSender` (**default**) | `outbox` | Writes `.actiontrack/outbox/<yyyymmdd>-<owner-slug>.json` (`{to, subject, body, item_ids}`). The Claude Code session that runs the command then calls the Gmail connector's **create-draft** tool with that payload, and records the returned draft id with `actiontrack followup --confirm <outbox-file> --draft-id <id>`. Prints exact instructions. |
| `McpStdioSender` | `mcp` | The CLI acts as an MCP client (`mcp` SDK, optional extra) to a Gmail MCP server configured via `ACTIONTRACK_GMAIL_MCP_CMD`. It calls the tool named in `ACTIONTRACK_GMAIL_DRAFT_TOOL` (default `create_draft`). |

**Never-send guarantees (NFR-03, BR-19, AC-30)**
1. No code path calls any tool whose name contains `send` (case-insensitive). `McpStdioSender` checks the configured tool name against the allow-list `{create_draft, gmail_create_draft, drafts_create}` and refuses others before connecting.
2. `OutboxSender` instructions name only the create-draft tool.
3. A unit test greps the package source for `send_message`, `messages.send`, `send_email` and `"send"` tool names, and fails if any is found.
4. The CLAUDE.md rule "Only the create-draft operation may be called" applies to the Claude Code session relaying outbox files.

### 13.4 Email composition (FR-32, BR-20)
- **Subject:** `Follow-up: <N> open action item(s)` + ` (<K> overdue)` if K > 0.
- **Body (plain text):**
```
Hi <First name>,

Here is a quick follow-up on your action items from recent meetings.

OVERDUE
  1. <task> — was due <Weekday D Mon> (<Meeting title>, <D Mon>)
OPEN
  2. <task> — due <Weekday D Mon> (<Meeting title>, <D Mon>)
  3. <task> — no due date (<Meeting title>, <D Mon>)

Could you reply with an update, or let me know if anything is already done?

Thanks
```
- Sort order: overdue by due date ascending, then open by due date ascending, undated last.
- Shared items (multi-owner) add `(with <other owner>)`.
- Sanitising: CR/LF stripped from `to` and `subject` (header injection). The body is plain text, not HTML.

---

## 14. Security Considerations

**Traces:** NFR-03, NFR-08, C-05

| Threat | Mitigation |
|---|---|
| Accidental email send | §13.3 guarantees: draft-only interface, tool allow-list, source-scan test |
| Header injection via names or `--to` | Strip CR/LF, validate the address shape |
| Hostile note content (huge files, binary, deep nesting) | 1 MiB cap, NUL/decode check, linear line scan, no regex with catastrophic backtracking (patterns anchored, no nested quantifiers) |
| Code execution from notes | Notes are never evaluated. Front matter is parsed by our own minimal parser, not `yaml.load`. |
| Writing to the notes folder | The notes folder is opened read-only. All writes go to the store and outbox paths only (C-05). |
| Path traversal in outbox names | Owner slug = `[a-z0-9-]` only |
| PII leakage | Store and outbox hold names, emails and task text locally. `.actiontrack/` and `people.json` are git-ignored, and `people.example.json` is committed instead. Only the draft content goes to Gmail. No telemetry. |
| Confidential notes (e.g. "pen-test findings should not be shared") | Follow-up bodies contain only the task text of the recipient's own items, never discussion text |
| Corrupt store overwritten | Never auto-overwrite an unreadable store (exit 1) |

---

## 15. Decisions

### 15.1 Requirement decisions D-01…D-14: resolved as proposed unless noted
| ID | Resolution |
|---|---|
| D-01 | `DraftSender` with `outbox` (default, relayed by the Claude Code Gmail connector) and an optional `mcp` stdio client. **→ TD-01** |
| D-02 | `by <weekday>` = strictly after the meeting date |
| D-03 | Exact match after normalisation (§8.1) |
| D-04 | A newer `[ ]` mention reopens a manual done only if its meeting date is after `manual_done_on` |
| D-05 | `people.json` + `--to` override |
| D-06 | `mid-<Month>` = 15th. `<Month>` / `end of <Month>` = last day. **`for <Month>` changed → not a due date** (TD-03) |
| D-07 | `on` = due, `from` = start date (no due) |
| D-08 | No file-name date fallback |
| D-09 | Tables / `ACTION:` not imported, reported as warnings |
| D-10 | Non-recursive |
| D-11 | No `assign` command |
| D-12 | Missing attendees = warning |
| D-13 | JSON store (§10) |
| D-14 | Use the reconstruction in `00-problem-statement.md` |

### 15.2 Technical decisions: **all approved 2026-12-01**
| ID | Decision | Proposal | Alternatives |
|---|---|---|---|
| **TD-01** | Gmail delivery mechanism | Default `outbox` + Claude Code relays to the Gmail connector (`create_draft`). `mcp` stdio sender optional. | (b) Make `mcp` the default, which requires a locally runnable Gmail MCP server and OAuth set-up. (c) Outbox only. |
| **TD-02** | Draft confirmation command `followup --confirm <file> --draft-id <id>` (records the draft id in the store) | Include it. Small, and gives traceability. | Drop it. The outbox file is the record. |
| **TD-03** | `for <date/month>` is **not** a due date (`schedule cutover for Saturday 10 Oct` is the event being scheduled, not the deadline). This **changes requirements E-39 / D-06** (`for November` → no due date). | Accept and update requirements.md | Keep E-39 (`for November` → 2026-11-30) |
| **TD-04** | Re-ingest replaces each file's mentions (handles edited notes). Items left with no mentions are kept as `orphaned`. | Accept | Append-only mentions (simpler, but edited notes leave stale mentions) |
| **TD-05** | ID scheme: 6-hex prefix of sha1(key), prefix ≥ 4 accepted by `done` | Accept | Sequential integers (friendlier, but not stable across a fresh store) |
| **TD-06** | Extra statuses for ambiguous owners: shown as `Priya? (Nair\|Shah)`. Never in follow-ups. | Accept | Add `list --owner ?` to show only ambiguous/unowned items |
| **TD-07** | `followup --all` (one draft per owner with open items, in one run) | Not in v1. The brief's "per owner" is satisfied by one owner per call. | Add `--all` (small). Useful if the garbled brief meant batch drafting. |
| **TD-08** | Unexpected parse exception in a file → skip the file (`internal parse error`) | Accept | Abort the whole ingest |
| **TD-09** | Owner tokens resolve against the meeting's attendees first, then the global directory with a warning | Accept | Attendees only (more items would become `unknown`) |
| **TD-12** | Implementation language (user decision 2026-12-01) | **Java (target 17, runs on 17/21) + Maven + picocli + Jackson + JUnit 5**, JDK HttpServer for the API. No frontend. Replaces the Python stack in §1.1 and §16.1. Behaviour, contracts and exit codes are unchanged. | Python (original) |
| **TD-13** | Code-review fixes (2026-12-01): item identity | When re-ingesting moves a `(file, line)` mention to a new dedupe key (e.g. the people directory grew) and the old item is left with no mentions, the **old item is re-keyed** and keeps its ID, `manual_done_on` and drafts (fixes H-1) | Orphan + new ID (old behaviour) |
| **TD-14** | Header block (§4.1, §4.2) | Only the **first** `# `, `Date:` and `Attendees:` lines count. The header block ends at the first other non-blank line (fixes H-2). | Last occurrence wins (old behaviour) |
| **TD-15** | Due phrase (§7.2) | For `by`/`due`/`before`/`until`/`till` the **longest resolvable word prefix** is used, and the leftover words stay in the task (`by Friday please` → Friday) (fixes M-1). `on`/`from` still require a full match. | Full match only |
| **TD-16** | Robustness (§4.1, §8.2, §13.3, §10) | New skip reason `unreadable file`. Symlinks and non-regular files are ignored (`not a regular file`). Ambiguous-owner key = resolved co-owners + `?candidates`, and `list --owner` also matches resolved co-owners of ambiguous items (follow-ups still exclude them). Outbox files are never overwritten (`-2`, `-3` suffix). The store is fsynced via a unique temp file. If draft creation fails, the composed email is printed and the exit is 1. Unclosed `<!--` → warning `unclosed_comment`. | — |
| **TD-11** | API transport and auth (added with §16) | stdlib `http.server`, localhost only, bearer token from `ACTIONTRACK_API_TOKEN`, sequential request handling | FastAPI (adds dependencies) |

Applied: `requirements.md` updated (E-39, BR-14, D-06 per TD-03; FR-42…FR-47 for the API). `CLAUDE.md` now points to `docs/spec.md`.

---

## 16. API Specification (local HTTP API)

**Traces:** FR-42…FR-47, plus every FR/BR of the operation each endpoint wraps

### 16.1 Overview
| | |
|---|---|
| Start | `actiontrack serve [--host 127.0.0.1] [--port 8765] [--notes-root PATH]` (plus the global `--store`, `--people`) |
| Transport | HTTP/1.1, stdlib `http.server`. Requests are handled **sequentially** (one at a time), so store writes never race. |
| Base path | `/api/v1` |
| Format | Request and response bodies are `application/json; charset=utf-8`. Dates are ISO `YYYY-MM-DD`. |
| Bind | `127.0.0.1` by default. Binding to a non-loopback host requires `--allow-remote` and prints a warning. |
| Layering | `api.py` only parses, validates, authorises and serialises. All business logic is the **same** `service.py` functions the CLI uses (§2, §5–§9, §13). |

### 16.2 Endpoints
| Method | Path | Wraps | Success |
|---|---|---|---|
| GET | `/api/v1/health` | — | 200 |
| POST | `/api/v1/ingest` | `service.ingest` (§2.1) | 200 |
| GET | `/api/v1/items` | `service.list_items` (§2.2) | 200 |
| GET | `/api/v1/items/{id}` | store lookup | 200 |
| POST | `/api/v1/items/{id}/done` | `service.mark_done` (§2.3) | 200 |
| POST | `/api/v1/followups` | `service.followup` (§2.4) | 201 (draft created) / 200 (dry run or nothing to follow up) |
| GET | `/api/v1/people` | People directory | 200 |

#### `GET /health`: no auth
```json
200 { "status": "ok", "version": "1.0.0", "store": "ok" }
```

#### `POST /ingest`
Request:
```json
{ "folder": "notes", "today": "2026-10-15" }
```
| Field | Rules |
|---|---|
| `folder` | Required, string, 1–1024 chars. Resolved relative to `--notes-root`. After `realpath` it must still be **inside** notes-root (FR-47), else 403 `FOLDER_OUTSIDE_ROOT`. It must exist and be a directory, else 404 `FOLDER_NOT_FOUND`. |
| `today` | Optional ISO date. Default: server's local date. |

Response 200: the `IngestReport` (§12) as JSON:
```json
{
  "files_scanned": 36, "notes_ingested": 30,
  "skipped": [ { "file": "scratch.md", "reason": "not text / binary", "detail": null } ],
  "ignored": [ { "file": "2026-09-19-offsite-draft.txt", "reason": "not a .md file" } ],
  "items_total": 98, "items_created": 61, "items_merged": 37, "status_changes": 0,
  "warnings": [ { "file": "2026-09-30-q4-offsite.md", "line": 16, "code": "ambiguous_owner",
                  "message": "ambiguous owner \"Priya\" (Priya Nair, Priya Shah)" } ]
}
```
Malformed notes never produce an error status. They appear in `skipped` (BR-22, BR-23).

#### `GET /items?owner=&status=&due_before=&today=`
| Query param | Rules |
|---|---|
| `owner` | Optional. Full name or unique first name (§6.5). Ambiguous → 409. Unknown → 404. |
| `status` | Optional, one of `open`, `done`, `overdue` (§9). Else 400. |
| `due_before` | Optional ISO date, strict `<` (FR-20). Else 400. |
| `today` | Optional ISO date (FR-40). |
| unknown params | 400 `UNKNOWN_PARAMETER` |

Response 200 (sorted per FR-23):
```json
{
  "today": "2026-10-15",
  "count": 1, "overdue_count": 1,
  "items": [
    { "id": "a3f9c2", "status": "overdue", "stored_status": "open",
      "owners": ["Karan Joshi"], "owner_state": "resolved", "owner_raw": "Karan", "owner_candidates": [],
      "task": "prepare the board finance slide", "due": "2026-10-12", "due_raw": "by 12 Oct", "due_note": null,
      "source": { "file": "2026-10-02-finance-sync.md", "line": 12, "meeting_date": "2026-10-02" },
      "mention_count": 1 }
  ]
}
```
An empty result is `200` with `"items": []` (FR-25).

#### `GET /items/{id}`
`id`: 4–10 hex characters, a unique prefix (TD-05). Response 200: the full stored item (§10 shape, including `mentions`) plus the computed `status`. Unknown → 404 `ITEM_NOT_FOUND`. Prefix matches several → 400 `AMBIGUOUS_ID` with `details.matches`.

#### `POST /items/{id}/done`
Request body: `{}` or `{ "today": "2026-10-15" }`. Response 200:
```json
{ "item": { "id": "a3f9c2", "status": "done", "manual_done_on": "2026-10-15" }, "already_done": false }
```
Repeating the call returns 200 with `"already_done": true` (FR-28, idempotent).

#### `POST /followups`
Request:
```json
{ "owner": "Karan Joshi", "to": null, "dry_run": false, "sender": "outbox", "today": "2026-10-15" }
```
| Field | Rules |
|---|---|
| `owner` | Required, string, 1–100 chars. Resolved per §6.5. |
| `to` | Optional. Email shape `^[^@\s]+@[^@\s]+\.[^@\s]+$`, max 254 chars, no CR/LF. Else 400. |
| `dry_run` | Optional boolean, default false |
| `sender` | Optional, `outbox` or `mcp` (TD-01). Default `outbox`. |
| `today` | Optional ISO date |

Responses:
```json
201 { "created": true, "dry_run": false, "sender": "outbox",
      "draft": { "to": "karan.joshi@example.com", "subject": "Follow-up: 4 open action items (3 overdue)",
                 "body": "Hi Karan, ...", "item_ids": ["a3f9c2"] },
      "draft_ref": ".actiontrack/outbox/20261015-karan-joshi.json",
      "notice": "Draft only. ActionTrack never sends email." }
200 { "created": false, "dry_run": true, "draft": { "to": "...", "subject": "...", "body": "..." } }
200 { "created": false, "reason": "nothing_to_follow_up", "owner": "Lena Fischer" }
```
For `sender: "mcp"`, `draft_ref` is the Gmail draft id returned by the connector. **No endpoint, field or value can send email** (FR-46, BR-19).

#### `GET /people`
```json
200 { "people": [ { "name": "Priya Nair", "first_name": "Priya", "has_email": true } ] }
```
Email addresses are **not** returned (PII minimisation). Only `has_email` is.

### 16.3 HTTP status codes
| Code | When | CLI exit equivalent |
|---|---|---|
| 200 | Success (read, done, ingest, dry run, nothing to follow up) | 0 |
| 201 | Draft created, or queued in the outbox | 0 |
| 400 | Validation failure: bad JSON, wrong type, bad enum or date, unknown field or param, bad or ambiguous ID | 2 |
| 401 | Missing or invalid bearer token | — |
| 403 | Folder outside the notes root | — |
| 404 | Unknown item, person, folder or route. Also no email for the owner. | 3 |
| 405 | Method not allowed on the route (`Allow` header set) | — |
| 409 | Ambiguous owner name | 4 |
| 413 | Request body > 64 KiB | — |
| 415 | `Content-Type` is not `application/json` on POST | — |
| 500 | Store corrupt, or unexpected internal error (never a stack trace) | 1 |
| 502 | Gmail MCP connector failed (the draft is returned in `details`, so nothing is lost) | 1 |

### 16.4 Validation rules (all endpoints)
1. POST bodies: `Content-Type: application/json`, ≤ 64 KiB, must be a JSON **object**.
2. **Unknown fields are rejected** (400 `UNKNOWN_FIELD`). This catches typos such as `"dryrun"`, which would otherwise silently create a real draft.
3. Strict types: `dry_run` must be a JSON boolean (not `"false"`). Dates must be ISO strings that are real calendar dates.
4. Strings are trimmed. A required string that is empty after trimming → `REQUIRED`.
5. Path `{id}` must match `^[0-9a-fA-F]{4,10}$`, else 400 `INVALID_ID`.
6. All field errors in one request are collected and returned together in `details.fields`.

### 16.5 Business logic
The API adds **no** business rules. Each handler does: authenticate → validate → call the `service.py` function → map the result or exception to a response. Behaviour is therefore identical to the CLI, including duplicate merging (§8), owner resolution and ambiguity (§6), due dates (§7), status and overdue (§9) and draft-only follow-ups (§13).

### 16.6 Database (store) interactions
| Endpoint | Store access | Atomicity |
|---|---|---|
| `GET /health` | Load and parse to report `store: ok \| corrupt \| missing` | read only |
| `POST /ingest` | Load → merge all notes in memory → **one** atomic save (§10) | All or nothing. A crash leaves the old store. |
| `GET /items`, `GET /items/{id}`, `GET /people` | Load | read only |
| `POST /items/{id}/done` | Load → set `manual_done_on` → atomic save. Skips the save if already done. | Single write |
| `POST /followups` | Load (read only). The outbox sender writes one file to `.actiontrack/outbox/`. | Store unchanged |

Sequential request handling plus atomic replace means there are no lost updates (A-09 single operator). The store is reloaded per request, so CLI changes made while the server runs are picked up immediately.

### 16.7 Authorization rules
| Rule | Detail |
|---|---|
| Single role: **operator** | Whoever has the token can call every endpoint. There are no per-user permissions (single-operator tool, A-09). |
| Token | `Authorization: Bearer <token>`. The server refuses to start if `ACTIONTRACK_API_TOKEN` is unset or shorter than 32 characters (it prints how to generate one). Compared with `hmac.compare_digest`. |
| Unauthenticated | Only `GET /health`. It reveals no data. |
| Network | Loopback bind by default (§16.1). No CORS headers, so browser pages on other origins cannot read responses. |
| File system | Ingest is confined to `--notes-root` (default: current directory) by `realpath` containment (FR-47). |
| Email | Draft creation only (§13.3). There is no send capability to authorise. |
| Logging | The token and request bodies are never logged. The access log records method, path, status and duration only. |

### 16.8 Error response structure
Every non-2xx response has this shape:
```json
{
  "error": {
    "code": "AMBIGUOUS_OWNER",
    "message": "\"Priya\" matches more than one person: Priya Nair, Priya Shah. Use the full name.",
    "details": { "candidates": ["Priya Nair", "Priya Shah"] },
    "request_id": "7f3c1a2b"
  }
}
```
| `code` | HTTP | `details` |
|---|---|---|
| `INVALID_JSON` | 400 | `{ "position": 17 }` |
| `VALIDATION_FAILED` | 400 | `{ "fields": [ { "field": "status", "code": "INVALID_ENUM", "message": "must be one of open, done, overdue" } ] }` |
| `UNKNOWN_FIELD` / `UNKNOWN_PARAMETER` | 400 | `{ "fields": ["dryrun"] }` |
| `INVALID_ID` / `AMBIGUOUS_ID` | 400 | `{ "matches": ["a3f9c2", "a3f9d0"] }` |
| `UNAUTHORIZED` | 401 | — (also sets `WWW-Authenticate: Bearer`) |
| `FOLDER_OUTSIDE_ROOT` | 403 | — |
| `ITEM_NOT_FOUND` / `PERSON_NOT_FOUND` / `FOLDER_NOT_FOUND` / `ROUTE_NOT_FOUND` | 404 | `{ "known_people": [...] }` for persons |
| `NO_EMAIL_FOR_OWNER` | 404 | `{ "owner": "Lena Fischer", "hint": "add to people.json or pass \"to\"" }` |
| `METHOD_NOT_ALLOWED` | 405 | `{ "allowed": ["GET"] }` |
| `AMBIGUOUS_OWNER` | 409 | `{ "candidates": [...] }` |
| `PAYLOAD_TOO_LARGE` | 413 | `{ "limit_bytes": 65536 }` |
| `UNSUPPORTED_MEDIA_TYPE` | 415 | — |
| `STORE_CORRUPT` | 500 | `{ "store": ".actiontrack/store.json" }` |
| `INTERNAL_ERROR` | 500 | — (never a stack trace) |
| `CONNECTOR_FAILED` | 502 | `{ "draft": { "to": "...", "subject": "...", "body": "..." } }` |

The mapping is centralised: each `ActionTrackError` subclass (§11) carries `(exit_code, http_status, code)`, so the CLI and the API cannot disagree.

### 16.9 Examples
```
$ curl -s -H "Authorization: Bearer $T" "localhost:8765/api/v1/items?owner=Priya"
409 {"error":{"code":"AMBIGUOUS_OWNER","message":"\"Priya\" matches more than one person: ...","details":{"candidates":["Priya Nair","Priya Shah"]},"request_id":"…"}}

$ curl -s -H "Authorization: Bearer $T" "localhost:8765/api/v1/items?status=overdue&owner=Karan%20Joshi&today=2026-10-15"
200 {"today":"2026-10-15","count":3,"overdue_count":3,"items":[…]}

$ curl -s -X POST -H "Authorization: Bearer $T" localhost:8765/api/v1/items/zz/done
400 {"error":{"code":"INVALID_ID",…}}

$ curl -s -X POST -H "Authorization: Bearer $T" -H "Content-Type: application/json" \
       -d '{"owner":"Karan Joshi","dryrun":true}' localhost:8765/api/v1/followups
400 {"error":{"code":"UNKNOWN_FIELD","details":{"fields":["dryrun"]},…}}

$ curl -s localhost:8765/api/v1/items
401 {"error":{"code":"UNAUTHORIZED","message":"missing or invalid bearer token",…}}
```
