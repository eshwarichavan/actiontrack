# ActionTrack — Test Cases

| | |
|---|---|
| Version | 1.0 |
| Date | 2026-12-01 |
| Based on | `docs/requirements.md` (FR-01…FR-47, BR-01…BR-23, NFR, AC-01…AC-34), `docs/spec.md` v1.1 |
| Traceability | §10 matrix (generated from the tables below) · §11 coverage review |

## 0. Conventions

**Types:** `+` positive · `−` negative · `B` boundary · `E` edge case. Every case has one type. §4–§7 hold the end-to-end cases of each type, and §12 indexes **all** cases by type.

**Priority:** `P1` must pass before release (safety, data correctness, ACs) · `P2` important behaviour · `P3` nice to have / cosmetic.

**Standard preconditions** (referenced in the *Pre* column):

| Code | Setup |
|---|---|
| **S0** | Empty temp dir as CWD. Fresh store (`--store <tmp>/store.json`). `--today 2026-10-15`. |
| **S1** | S0 + `actiontrack ingest notes/` already run on an unmodified copy of the sample `notes/` folder |
| **F** | S0 + a temp folder containing only the fixture file(s) given in *Input* (header `# Meeting: T` / `Date: <d>` / `Attendees: <list>` unless stated) |
| **PJ** | `people.json` holding emails for all 9 people **except Lena Fischer** |
| **FK** | A fake `DraftSender` / fake MCP server that records every call and returns `draft-id-1` |
| **SV** | S1 + `actiontrack serve` running on 127.0.0.1 with `ACTIONTRACK_API_TOKEN=<32+ chars>`. Requests send `Authorization: Bearer <token>` unless stated. |

**Unit inputs** use `M` = meeting date. "→" means "is resolved to". Steps for unit tests are always "call the function, assert".

**Reference facts from `notes/`** (at today = 2026-10-15) used by several cases:
- Karan Joshi has **9 open items, 5 of them overdue** (vendor invoice list 09-11, discount ceiling 09-14, pricing sheet 10-01, validate targets 10-05, board slide 10-12). The 4 open but not overdue are: reconcile ledger 10-15 (due today), contract to legal 10-15, refund customers (no due date) and freeze invoice edits (start date only). Done: export invoices, approve Q4 cloud spend, revoke access.
- People directory: Anita Desai, Karan Joshi, Lena Fischer, Meera Iyer, Priya Nair, Priya Shah, Rahul Mehta, Rahul Verma, Sam Okafor.

---

## 1. Unit Test Cases

### 1.1 Scanner — file classification
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-U-01 | FR-01 | §4.1 | + | `.md` accepted case-insensitively | F | `a.md`, `b.MD`, `c.Md` | classify | all three classified as notes | P2 |
| TC-U-02 | FR-01, BR-23 | §4.1 | − | Non-md ignored | F | `x.txt`, `y.markdown`, `z` | classify | each `ignored: not a .md file` | P1 |
| TC-U-03 | FR-09, BR-23 | §4.1 | − | Empty file | F | 0-byte `e.md` | classify | malformed `empty file` | P1 |
| TC-U-04 | FR-09 | §4.1 | B | Whitespace-only file | F | `"\n  \r\n\t"` | classify | malformed `empty file` | P2 |
| TC-U-05 | FR-09, BR-23 | §4.1 | − | Binary content (NUL bytes) | F | copy of `notes/scratch.md` | classify | malformed `not text / binary`, no exception | P1 |
| TC-U-06 | FR-09 | §4.1 | − | Invalid UTF-8 | F | bytes `# Meeting: Caf\xe9` | classify | malformed `not text / binary` | P2 |
| TC-U-07 | FR-02 | §3.1 | E | UTF-8 BOM | F | valid note prefixed with `EF BB BF` | parse | parsed normally, title has no BOM | P2 |
| TC-U-08 | FR-02 | §3.1 | E | CRLF line endings | F | valid note with `\r\n` | parse | identical Note/items to the LF version, no `\r` in any field | P1 |
| TC-U-09 | FR-09 | §4.1 | B | Size cap | F | files of 1 048 576 and 1 048 577 bytes | classify | first parsed. Second malformed `file too large`. | P2 |

### 1.2 Parser — header and meeting date
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-U-10 | FR-02 | §3.1, §4.2 | + | Plain header (Format A) | — | `2026-09-01-quote-portal-kickoff.md` | parse_header | title `Quote portal kickoff`, date 2026-09-01, 4 attendees in order | P1 |
| TC-U-11 | FR-02 | §3.1, §4.2 | + | Front matter (Format B) | — | `2026-09-16-standup.md` | parse_header | title `Team standup`, date 2026-09-16, attendees [Anita Desai, Lena Fischer, Meera Iyer] | P1 |
| TC-U-12 | FR-03 | §7.1 | + | Long-form meeting dates | — | `9 September 2026`, `Monday, 14 September 2026`, `September 9, 2026`, `9 Sep 2026` | parse_meeting_date | 2026-09-09, 2026-09-14, 2026-09-09, 2026-09-09 | P1 |
| TC-U-13 | FR-03 | §7.1 | E | Weekday does not match date | — | `Tuesday, 14 September 2026` | parse_meeting_date | 2026-09-14 + warning `weekday_mismatch` | P3 |
| TC-U-14 | FR-03, FR-09, BR-23 | §4.1, §7.1 | − | Invalid meeting dates | — | `sometime last week`, `2026-13-01`, `2026-02-30`, `14/09/2026`, `` (empty) | parse_header | each → MalformedNoteError `missing or unparseable date` | P1 |
| TC-U-15 | FR-09, BR-23 | §4.1 | − | No header at all | — | `notes/untitled.md` | parse_header | MalformedNoteError `missing meeting header` | P1 |
| TC-U-16 | FR-09 | §4.1 | − | Heading but no Date line | — | `# Meeting: X` + `Attendees: A B` | parse_header | `missing or unparseable date` | P2 |
| TC-U-17 | FR-10 | §4.1 | E | No attendees line | — | `notes/2026-09-23-standup.md` | parse_header | valid Note, attendees [], warning `no_attendees` | P1 |
| TC-U-18 | FR-02 | §4.2 | B | Messy attendee list | — | `Attendees: Priya Nair,  Sam Okafor, , Priya Nair,` | parse_header | [Priya Nair, Sam Okafor] | P3 |

### 1.3 Parser — action item extraction
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-U-19 | FR-04, BR-06 | §5.1 | + | Bullet and mark variants | — | `- [ ] a` · `* [ ] b` · `+ [ ] c` · `- [x] d` · `- [X] e` | extract | 5 items. a/b/c open, d/e checked. | P1 |
| TC-U-20 | FR-04 | §5.1 | + | Nested (indented) item | — | `- [ ] A to x` / `  - [ ] B to y` / `\t- [ ] C to z` | extract | 3 independent items | P1 |
| TC-U-21 | FR-05 | §4.3 | − | Fenced code block | — | ```` ``` ```` fence and `~~~` fence each wrapping `- [ ] Owner to remediate` | extract | 0 items | P1 |
| TC-U-22 | FR-05 | §4.3 | E | Unclosed fence | — | ```` ``` ```` then 3 checkbox lines, no closing fence | extract | 0 items (fence runs to EOF) | P2 |
| TC-U-23 | FR-05 | §4.3 | − | HTML comment, single and multi-line | — | `<!-- - [ ] Sam to buy tokens -->` and a 3-line comment containing a checkbox | extract | 0 items | P1 |
| TC-U-24 | FR-05 | §4.3 | E | Text after a comment closes | — | `<!-- x --> - [ ] Sam to y` *(the checkbox is not at line start)* and `-->` on its own line followed by `- [ ] Sam to z` on the next line | extract | first: 0 items (not a checkbox line). Second: 1 item `Sam to z`. | P3 |
| TC-U-25 | FR-05 | §4.3 | − | Block quote | — | `> - [ ] Karan to refund affected customers by Friday` | extract | 0 items | P1 |
| TC-U-26 | FR-05 | §4.3 | − | Table row and `ACTION:` line | — | q4-offsite table row + `ACTION: Karan to circulate the offsite summary tomorrow` | extract | 0 items. 2 warnings `possible_action_not_imported`. | P1 |
| TC-U-27 | FR-04 | §5.1 | B | Near-miss checkbox syntax | — | `-[ ] a` · `- [] b` · `- [y] c` · `1. [ ] d` · `- [ ]` | extract | 0 items. The last one gives warning `empty_action_item`. | P2 |
| TC-U-28 | FR-06 | §5.3 | + | Mention record fields | — | kickoff line 9 | extract | file, line 9, meeting_date 2026-09-01, raw_text, checked false all populated | P2 |

### 1.4 Owners
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-U-29 | FR-07 | §6.1 | + | `Name to task` | — | `Sam to share the VPN guide` | parse_owner | owner_raw `Sam`, task `share the VPN guide` | P1 |
| TC-U-30 | FR-07, BR-08 | §6.1, §6.3 | + | Name + initial | attendees both Priyas | `Priya N. to notify…`, `Priya S. to run…` | resolve | Priya Nair. Priya Shah. | P1 |
| TC-U-31 | FR-07 | §6.1 | + | Handle style | attendees incl. Anita Desai | `@anita: audit colour contrast…` | resolve | Anita Desai, task `audit colour contrast on the dashboard` | P2 |
| TC-U-32 | FR-07, BR-10b | §6.1 | + | Multiple owners | 09-18 attendees | `Anita & Rahul to agree…`, `Anita and Rahul to agree…` | resolve | owners [Anita Desai, Rahul Mehta] for both | P1 |
| TC-U-33 | FR-07 | §6.1 | + | Collaborator | 09-18 attendees | `Lena (with Priya) to collect user feedback…` | resolve | owners [Lena Fischer], collaborators [Priya] | P2 |
| TC-U-34 | BR-10a | §6.1 | − | Placeholder owners | — | `Everyone/Team/TBD/Someone/Owner/All/Anyone/everyone to x` | resolve | each unowned, raw placeholder kept | P1 |
| TC-U-35 | BR-10a | §6.1 | − | Missing owner | — | `Book the venue`, `Update the docs by Friday` | resolve | unowned, owner_raw null. Task = full text minus due phrase. | P1 |
| TC-U-36 | BR-07 | §6.3 | + | Unique first name among attendees | 09-01 attendees (Priya Nair only) | `Priya` | resolve | Priya Nair, state resolved | P1 |
| TC-U-37 | BR-09 | §6.3 | − | Ambiguous first name | 09-17 attendees (both Priyas) | `Priya` | resolve | state ambiguous, candidates [Priya Nair, Priya Shah], warning `ambiguous_owner` | P1 |
| TC-U-38 | BR-07, BR-09 | §6.3 | E | No attendee list → directory | full directory, note without attendees | `Sam`, `Rahul` | resolve | Sam → Sam Okafor (resolved). Rahul → ambiguous [Rahul Mehta, Rahul Verma]. | P1 |
| TC-U-39 | BR-07 | §6.3 (TD-09) | E | Owner not in attendees but unique in directory | attendees [Meera Iyer], directory full | `Karan` | resolve | Karan Joshi + warning `owner_not_attendee` | P2 |
| TC-U-40 | BR-09 | §6.3 | − | Unknown name | full directory | `Bob to fix it` | resolve | state unknown, owner_raw `Bob`, warning `unknown_owner` | P2 |
| TC-U-41 | BR-10b, BR-09 | §6.3 | E | Multi-owner with one ambiguous token | both Priyas + Anita attend | `Anita & Priya to sync` | resolve | owner_state ambiguous, Anita Desai kept as resolved token | P2 |
| TC-U-42 | FR-07 | §6.1 | E | Task contains a second "to" | — | `Sam to talk to Karan about costs` | parse_owner | owner Sam, task `talk to Karan about costs` | P2 |
| TC-U-43 | FR-07 | §6.1 | E | Hyphenated / apostrophe names | attendees [Anne-Marie O'Neil] | `Anne-Marie to send x` | resolve | Anne-Marie O'Neil | P3 |
| TC-U-44 | FR-07 | §6.1 | E | Lower-case owner name | attendees [Priya Nair] | `priya to send x` | parse_owner | unowned (the grammar requires a capitalised name). See §11 gap G-07. | P3 |

### 1.5 Dates — due phrase detection and resolution
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-U-45 | BR-10 | §7.3 | + | ISO date | — | M 2026-09-01, `by 2026-09-08` | resolve | 2026-09-08 | P1 |
| TC-U-46 | BR-10 | §7.3 | + | Day-month forms | — | M 09-03 `by 10 Sep` · M 09-30 `by Oct 3rd` · M 09-30 `due 15 October` · M 09-21 `by 25 Sep` | resolve | 09-10 · 10-03 · 10-15 · 09-25 | P1 |
| TC-U-47 | BR-10 | §7.3 | B | Year rollover | — | M 2026-12-20 `by 10 Jan` · M 2026-09-01 `by 15 Apr` | resolve | 2027-01-10 · 2026-04-15 (past date, not rolled over) | P2 |
| TC-U-48 | BR-11 | §7.3 (D-02) | + | Weekday names | — | M Tue 09-01 `by Friday` · M Tue 09-08 `by Wed` · M Fri 09-18 `by Mon` · M Wed 09-30 `by Thurs` | resolve | 09-04 · 09-09 · 09-21 · 10-01 | P1 |
| TC-U-49 | BR-11 | §7.3 (D-02) | B | Weekday equal to meeting day | — | M Fri 10-02 `by Friday` · M Mon 10-05 `by Monday` | resolve | 10-09 · 10-12 (strictly after M) | P1 |
| TC-U-50 | BR-12 | §7.3 | + | `next <weekday>` | — | M Mon 10-05 `by next Tuesday` · M Mon 10-05 `by next Monday` · M Wed 09-30 `by next Friday` | resolve | 10-13 · 10-12 · 10-09 | P1 |
| TC-U-51 | BR-12 | §7.3 | B | `next Monday` at week edges | — | M Sun 10-04 `by next Monday` · M Sat 10-03 `by next Monday` | resolve | 10-05 · 10-05 | P2 |
| TC-U-52 | BR-13 | §7.3 | + | today / EOD / tomorrow | — | M 10-08 `by EOD` · M 09-02 `by tomorrow` · M 09-21 `by EOD tomorrow` · M 10-08 `by today` | resolve | 10-08 · 09-03 · 09-22 · 10-08 | P1 |
| TC-U-53 | BR-13 | §7.3 | B | `tomorrow` across month, year and leap boundaries | — | M 2026-09-30 · 2026-12-31 · 2028-02-28 · 2027-02-28 | resolve `tomorrow` | 2026-10-01 · 2027-01-01 · 2028-02-29 · 2027-03-01 | P2 |
| TC-U-54 | BR-13 | §7.3 | B | end of week / next week / month | — | M Thu 09-03 `end of week` · M Sat 10-10 `end of week` · M Thu 09-03 `end of next week` · M 09-14 `end of month` · M 2026-02-10 `end of month` · M 2028-02-10 `end of month` | resolve | 09-04 · 10-10 · 09-11 · 09-30 · 2026-02-28 · 2028-02-29 | P2 |
| TC-U-55 | BR-14 | §7.3 (D-06) | + | Vague periods | — | M 09-30 `by mid-October` · M 10-14 `by November` · M 10-01 `by end of October` | resolve | 10-15 · 11-30 · 10-31 | P2 |
| TC-U-56 | BR-14 | §7.3 | − | Unresolvable phrases | — | `by <date>` · `ASAP` · `soon` · `by next sprint` | resolve | due null, raw kept, warning `unresolved_due` | P1 |
| TC-U-57 | BR-10 | §7.3 | − | Impossible calendar dates | — | `by 31 Sep` · `by 30 Feb` · `by 2026-02-30` | resolve | due null + warning `unresolved_due` | P2 |
| TC-U-58 | BR-15 | §7.3 (D-07) | + | `from` and `on` | — | M 09-29 `freeze invoice edits from 9 Oct` · M 10-06 `demo the portal on 2026-10-14` | resolve | due null, due_note `starts 2026-10-09` · due 10-14 | P1 |
| TC-U-59 | BR-14 | §7.2 (TD-03) | E | `for <date>` is not a deadline | — | M 09-29 `schedule cutover for Saturday 10 Oct` · M 10-14 `schedule the quarterly business review for November` | resolve | due null for both. The `for …` text stays in the task. | P1 |
| TC-U-60 | FR-08 | §7.2 | E | Non-date `by` before the real due phrase | — | `cut cloud costs by 10% — proposal by 2026-10-09` | resolve | task `cut cloud costs by 10% — proposal`, due 2026-10-09 | P1 |
| TC-U-61 | FR-08 | §7.2 | E | `due` keyword mid-sentence | — | M 09-30 `run the customer survey, results due 15 October` | resolve | task `run the customer survey`, due 10-15 | P2 |
| TC-U-62 | BR-10 | §7.3 | E | Weekday + date | — | M 09-14 `by Wed 16 Sep` · `by Tue 16 Sep` | resolve | 09-16 · 09-16 + warning `weekday_mismatch` | P3 |
| TC-U-63 | BR-18 | §7.3 | + | Missing due date | — | `Sam to set up uptime monitoring` | resolve | due null, due_raw null, no warning | P1 |
| TC-U-64 | FR-08 | §7.2 | E | Raw phrase preserved | — | `by end of next week` | resolve | due_raw `by end of next week` stored next to the resolved date | P2 |

### 1.6 Dedupe
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-U-65 | BR-01 | §8.1 | + | Normalisation equivalence | — | `send the revised quote to Acme` / `send revised quote to Acme —` / `Send the Revised Quote to ACME.` | normalise | all → `send revised quote to acme` | P1 |
| TC-U-66 | BR-02 | §8.1 (D-03) | − | No fuzzy over-merge | — | `share first wireframes` vs `share updated wireframes` | key | different keys | P1 |
| TC-U-67 | BR-01 | §8.2 | E | Same task, different owners | — | `Karan to freeze invoice edits` vs `Sam to freeze invoice edits` | key | different keys → two items | P1 |
| TC-U-68 | BR-01, BR-09 | §8.2 | E | Owner-state key prefixes | — | resolved Priya Nair / ambiguous Priya / unowned Everyone / unowned Team, same task | key | 4 distinct keys (`priya nair`, `?priya nair\|priya shah`, `-everyone`, `-team`) | P2 |
| TC-U-69 | FR-15 | §8.2 (TD-05) | + | Stable ID | — | same key hashed in two processes | id_for | identical 6-hex ID | P1 |
| TC-U-70 | FR-15 | §8.2 (TD-05) | B | ID prefix collision | — | monkeypatch sha1 so two keys share 6 hex chars | allocate | first keeps the 6-char ID, second gets 8 chars. Rerun → same result. | P2 |
| TC-U-71 | BR-03 | §8.3 | + | Latest mention sets status | — | `[ ]` 09-01, `[ ]` 09-08, `[x]` 09-15 | merge | notes_status done | P1 |
| TC-U-72 | BR-03 | §8.3 | E | Reopened in notes | — | `[x]` 09-15 then `[ ]` 09-22 | merge | notes_status open | P2 |
| TC-U-73 | BR-04 | §8.3 | + | Latest **dated** mention sets the due date | — | 09-03 `by Monday`, 09-17 no due | merge | due 2026-09-07, due_source = the 09-03 line | P1 |
| TC-U-74 | BR-04 | §8.3 | + | Later due date overrides | — | 09-15 no due, 09-22 `by Wednesday` | merge | due 2026-09-23 | P1 |
| TC-U-75 | FR-14 | §8.3 | B | Same meeting date tie-break | — | two files dated 09-30, `[ ]` in `b.md`, `[x]` in `a.md` | merge | order (date, file, line) → `b.md` is latest → open | P3 |
| TC-U-76 | BR-06 | §8.3 | + | Only mention is done | — | single `[x] Karan to revoke access…` | merge | status done | P2 |
| TC-U-77 | FR-12 | §8.3 | B | Same (file, line) seen twice | — | merge the same mention twice | merge | 1 mention recorded | P1 |

### 1.7 Status
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-U-78 | BR-17 | §9 | B | Overdue boundary | — | open item due 2026-10-16. today = 10-15 / 10-16 / 10-17 | effective_status | open / open / overdue | P1 |
| TC-U-79 | BR-18 | §9 | + | No due date | — | open, due null, today 2099-01-01 | effective_status | open | P1 |
| TC-U-80 | BR-16, BR-17 | §9 | + | Done never overdue | — | done, due 2020-01-01 | effective_status | done | P1 |
| TC-U-81 | BR-05 | §9 (D-04) | B | Reopening a manual done | — | manual_done_on 10-15. Later `[ ]` mention dated 10-14 / 10-15 / 10-16. | stored_status | done / done / open | P1 |
| TC-U-82 | FR-19 | §9 | + | Filter semantics | — | items overdue, open, done | filter | `open` → overdue + open. `overdue` → overdue. `done` → done. | P1 |

### 1.8 Store
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-U-83 | NFR-04 | §10 | − | Crash during save | — | monkeypatch `os.replace` to raise | save | exception surfaces as exit 1. Previous store file byte-identical. No partial file left as `store.json`. | P1 |
| TC-U-84 | FR-41 | §10 | + | Missing store | — | path that does not exist | load | empty store, no error | P1 |
| TC-U-85 | FR-16 | §10 | − | Corrupt or unknown-version store | — | `{bad json` · `{"schema_version": 99}` | load | StoreCorruptError. File not modified. | P1 |
| TC-U-86 | NFR-05 | §10 | + | Deterministic serialisation | — | same store saved twice | save | byte-identical files (sorted keys, indent 2, trailing newline) | P2 |

### 1.9 Follow-up composition
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-U-87 | FR-32, BR-20 | §13.4 | + | Body layout and order | — | 2 overdue, 2 open (1 undated) | compose | `Hi <first>,`. OVERDUE section first, sorted by due date. OPEN next, undated last. Each line has the task, due date (or `no due date`) and meeting title + date. | P1 |
| TC-U-88 | FR-32 | §13.4 | B | Subject wording | — | (1 open, 0 overdue) · (4, 0) · (4, 3) | compose | `Follow-up: 1 open action item` · `…4 open action items` · `…4 open action items (3 overdue)` | P3 |
| TC-U-89 | BR-10b | §13.4 | E | Shared item | — | item owned by Anita Desai + Rahul Mehta | compose for Anita | line ends `(with Rahul Mehta)` | P2 |
| TC-U-90 | FR-38 | §13.4, §14 | − | Header injection | — | `--to "a@b.co\r\nBcc: x@evil.io"` | validate | rejected (exit 2). Subject never contains CR/LF. | P1 |

---

## 2. Integration Test Cases

### 2.1 Ingest pipeline on the sample `notes/`
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-I-01 | FR-01, FR-09, FR-11, FR-16, BR-22, BR-23, AC-01, AC-02, AC-03 | §2.1, §4.1 | + | Full ingest report | S0 | `notes/` | `ingest notes/` | exit 0, no traceback. Skipped exactly: notes-final-v2 → empty file, scratch → not text / binary, untitled → missing meeting header, sales-pipeline → missing or unparseable date. Ignored: offsite-draft.txt. 30 notes ingested. | P1 |
| TC-I-02 | FR-10, AC-04 | §4.1 | E | Missing attendees warning | S0 | `notes/` | ingest | warning `no_attendees` for `2026-09-23-standup.md`. Its 2 items imported. | P1 |
| TC-I-03 | FR-05, AC-05 | §4.3 | − | Fake tasks not imported | S1 | — | `list --json` | no task contains `remediate finding`, `buy hardware tokens` or `refresh the brand kit`. Karan's refund item has exactly 1 mention (incident-review line 17, no due date). | P1 |
| TC-I-04 | FR-04, AC-06 | §5.1 | + | `*`, `+` and nested items | S1 | — | `list --json` | items exist for: Karan validate targets (due 10-05), Lena customer survey (10-15), Sam on-call rotation (10-15), Sam cut cloud costs (10-09), Meera Q4 pipeline forecast (10-07) | P1 |
| TC-I-05 | FR-12, FR-15, NFR-05, AC-07 | §8.3 | + | Re-ingest is idempotent | S1 | — | copy store → `ingest notes/` again → diff | report: 0 created, 0 status changes. Store file byte-identical. All IDs unchanged. | P1 |
| TC-I-06 | FR-13, BR-01, BR-03, AC-08 | §8 | + | Duplicate across 3 meetings | S1 | — | `list --owner "Priya Nair" --json` | exactly one `send revised quote to Acme` item, status done, 3 mentions (09-01, 09-08 `Priya N.`, 09-15 `[x]`), due 2026-09-11 (latest dated mention: 09-08 `by Friday`) | P1 |
| TC-I-07 | BR-03, AC-09 | §8.3 | + | Done in a later meeting | S1 | — | list | `confirm cloud budget with finance` (Sam Okafor): one item, done, 3 mentions | P1 |
| TC-I-08 | BR-04, AC-10 | §8.3 | + | Earlier due date kept | S1 | — | list | `review schema mapping doc` → Rahul Verma, due 2026-09-07, 2 mentions | P1 |
| TC-I-09 | BR-04 | §8.3 | + | Due date added by a later mention | S1 | — | list | `fix pagination bug` (Rahul Mehta): one item, due 2026-09-23 | P2 |
| TC-I-10 | FR-13, BR-15 | §8.3, §7.3 | E | Identical repeat, start date only | S1 | — | list | `freeze invoice edits` (Karan): one item, 2 mentions, no due date, due_note `starts 2026-10-09` | P2 |
| TC-I-11 | BR-08, BR-03 | §6.3, §8.3 | + | Initial-style owner across meetings | S1 | — | list | `notify customers about maintenance window` → Priya Nair, done (10-08 `[x] Priya N.`), due 10-05 | P1 |
| TC-I-12 | BR-07, BR-08, AC-11, AC-12 | §6.4 | + | Same-first-name resolution on real notes | S1 | — | list | 09-01 revised quote → Priya Nair. 09-03 test plan → Priya Shah. 09-29 `Priya S.` → Priya Shah. `Priya N.` → Priya Nair. | P1 |
| TC-I-13 | BR-09, AC-13 | §6.4 | − | Ambiguous owners on real notes | S1 | — | `ingest` report + `list --json` | ambiguous: hiring plan (09-30), architecture overview (09-30 Rahul), sign off cutover checklist (09-17), circulate go/no-go summary (10-08), review Anita's PR (10-07 Rahul), rebase feature branch (09-23 Rahul). Each listed as a warning. | P1 |
| TC-I-14 | BR-10b, AC-14 | §6.3 | + | Multi-owner listing | S1 | — | `list --owner "Anita Desai"` and `list --owner "Rahul Mehta"` | `agree on component API` in both, due 2026-09-23 | P1 |
| TC-I-15 | BR-10a, BR-21, AC-15 | §6.1 | − | Unowned items | S1 | — | `list --json` | 5 unowned: update CRM notes (Someone), review prototype (Everyone), design-system changelog (TBD), decide launch date (Team), submit Q4 goals (Everyone) | P1 |
| TC-I-16 | FR-01, FR-11 | §2.1 | E | Note with no action items | F | valid header + prose, no checkboxes | ingest | note counted as ingested, 0 items, **not** listed as skipped | P1 |
| TC-I-17 | FR-01, FR-16 | §2.1 | B | Empty folder | F (folder empty) | — | ingest | exit 0. Report shows 0 files, 0 items. Store saved as an empty, valid store. | P1 |
| TC-I-18 | FR-01 | §4.1 | B | Folder with only non-md files | F | `a.txt`, `b.pdf` | ingest | exit 0, 2 ignored, 0 notes | P2 |
| TC-I-19 | NFR-01, NFR-02 | §4.3 | B | Very long meeting note | F | ~900 KB note: 5 000 prose lines, 1 000 checkbox items, 20 code fences, 20 comments | ingest | exactly the 1 000 real items (none from the fences or comments). Time < 2 s. Memory stable. | P2 |
| TC-I-20 | NFR-02 | §1.1 | B | Performance | S0 | `notes/`, plus a synthetic store with 10 000 items | time `ingest notes/`, time `list` | ingest < 2 s. `list` < 1 s. | P3 |
| TC-I-21 | FR-12, FR-29 | §8.3 (TD-04) | E | Edited note re-ingested | S1 | change the text of 09-02 line 10 `Sam to share the VPN guide` → `Sam to share the VPN setup guide` | re-ingest | new item created. Old item has 0 mentions, so it is flagged `orphaned` (kept). Other items unchanged. | P2 |
| TC-I-22 | FR-14 | §1.3 | E | File-system order ≠ date order | F | `a.md` (10-01, `[x] Sam to x`), `z.md` (09-01, `[ ] Sam to x`) | ingest | one item, status done | P1 |
| TC-I-23 | FR-29, BR-05, AC-27 | §9 | + | Manual done survives re-ingest | S1 | — | `done <id of Karan board slide>` → `ingest notes/` → list | still done | P1 |
| TC-I-24 | NFR-01 | §11 (TD-08) | − | Unexpected parser exception in one file | S0 | monkeypatch parser to raise `KeyError` for one file | ingest notes/ | that file skipped `internal parse error: KeyError`. All other files ingested. Exit 0. | P1 |
| TC-I-25 | NFR-01 | §11 | − | Exception on one line | F | monkeypatch the owner parser to raise on line 2 of 3 | ingest | lines 1 and 3 imported, warning `line_parse_error` for line 2 | P2 |
| TC-I-26 | BR-01 | §8.3 | E | Same item twice in one note | F | `- [ ] Sam to x by Friday` twice | ingest | one item, 2 mentions | P2 |
| TC-I-27 | BR-01 | §8.2 | E | Same action, different people, across files | F | `a.md`: `Karan to update the runbook`. `b.md`: `Sam to update the runbook`. | ingest | 2 items, one per owner | P1 |
| TC-I-28 | FR-01 | §2.1 (D-10) | E | Sub-folders not scanned | F | `sub/n.md` valid | ingest | 0 notes. `sub/` is not reported as a note. | P3 |
| TC-I-29 | C-05 | §14 | − | Notes are read-only | S0 | `notes/` | hash all files → ingest → hash again | hashes identical. Ingest still succeeds when the folder is read-only. | P1 |
| TC-I-30 | FR-41 | §2.0 | + | Store location precedence | S0 | `ACTIONTRACK_STORE=A`, `--store B` | ingest | written to B. Without `--store` → A. Without either → `./.actiontrack/store.json`. | P2 |

### 2.2 HTTP API (`actiontrack serve`)
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-I-31 | FR-43 | §16.7 | − | Authentication | SV | no header · `Bearer wrong` · valid token | `GET /api/v1/items` | 401 `UNAUTHORIZED` + `WWW-Authenticate: Bearer` · 401 · 200 | P1 |
| TC-I-32 | FR-43 | §16.7 | + | Health needs no auth | SV | no header | `GET /api/v1/health` | 200 `{status: ok, store: ok}`. No item data. | P2 |
| TC-I-33 | FR-42 | §16.5 | + | CLI / API parity | SV | `owner=Karan Joshi&status=overdue&today=2026-10-15` | compare with `list … --json` | identical item IDs, order and statuses | P1 |
| TC-I-34 | FR-44 | §16.4 | − | Unknown field and wrong type | SV | `{"owner":"Karan Joshi","dryrun":true}` · `{"owner":"Karan Joshi","dry_run":"false"}` | `POST /followups` | 400 `UNKNOWN_FIELD` (fields [dryrun]) · 400 `VALIDATION_FAILED`. No draft created. | P1 |
| TC-I-35 | FR-45 | §16.3 | − | Status code mapping | SV | `owner=Priya` · `owner=Bob` · `status=pending` · `/items/zz/done` · `/items/ffffff/done` | requests | 409 · 404 `PERSON_NOT_FOUND` · 400 · 400 `INVALID_ID` · 404 `ITEM_NOT_FOUND` | P1 |
| TC-I-36 | FR-47 | §16.2, §16.7 | − | Folder confinement | SV (`--notes-root .`) | `{"folder":"../"}` · `{"folder":"missing"}` · `{"folder":"notes"}` | `POST /ingest` | 403 `FOLDER_OUTSIDE_ROOT` · 404 `FOLDER_NOT_FOUND` · 200 report | P1 |
| TC-I-37 | FR-44 | §16.3, §16.4 | B | Body and protocol limits | SV | 65 536-byte body · 65 537-byte body · `text/plain` POST · `DELETE /items` | requests | 2xx/4xx by content · 413 · 415 · 405 with `Allow` | P2 |
| TC-I-38 | FR-43 | §16.7 | B | Token strength at start-up | — | token unset · 31 chars · 32 chars | `actiontrack serve` | refuses (non-zero, prints how to generate one) · refuses · starts | P1 |
| TC-I-39 | FR-28 | §16.2 | + | Idempotent done | SV | open item id | `POST /items/{id}/done` twice | 200 `already_done:false`, then 200 `already_done:true` | P2 |
| TC-I-40 | FR-45 | §16.8 | − | Corrupt store over the API | SV, then corrupt the store | — | `GET /items` | 500 `STORE_CORRUPT`. No stack trace in the body. File untouched. | P2 |
| TC-I-41 | FR-42 | §16.1 | B | Loopback bind | — | default options · `--host 0.0.0.0` without `--allow-remote` | serve | binds 127.0.0.1 · refuses to start | P2 |
| TC-I-42 | FR-44 | §16.8 | + | Error envelope shape | SV | any 4xx/5xx above | inspect body | `{error:{code,message,details,request_id}}` on every error | P2 |

---

## 3. CLI Command Test Cases

### 3.1 `ingest`
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-C-01 | FR-11 | §2.1 | + | Text report format | S0 | `ingest notes/` | run | sections: counts, skipped (file + reason), ignored, items (total/created/merged/status changes), warnings (≤ 20 + `… and N more`) | P2 |
| TC-C-02 | FR-16 | §2.1 | − | Folder missing | S0 | `ingest nope/` | run | stderr `error: folder not found: nope/`, exit 2, no store created | P1 |
| TC-C-03 | FR-16 | §2.1 | − | Path is a file | S0 | `ingest notes/untitled.md` | run | exit 2, readable error | P2 |
| TC-C-04 | FR-39 | §2.1 | − | Missing argument | S0 | `ingest` | run | usage on stderr, exit 2 | P2 |
| TC-C-05 | NFR-07 | §2.1 | E | Path with spaces | S0 | copy notes to `my notes/` | `ingest "my notes/"` | same result as TC-I-01 | P2 |
| TC-C-06 | FR-11 | §3.3 | + | `--json` report | S0 | `ingest notes/ --json` | run, `json.loads` | valid JSON with all IngestReport fields | P2 |
| TC-C-07 | FR-11 | §12 | + | Verbosity | S0 | `-q` · `-v` | run | one summary line · all warnings listed | P3 |
| TC-C-08 | FR-16 | §10 | − | Corrupt store | S0 + store `{bad` | `ingest notes/` | run | exit 1 `error: store is corrupt…`. Store file unchanged. | P1 |

### 3.2 `list`
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-C-09 | FR-17, FR-23 | §2.2 | + | No filters | S1 | `list` | run | columns ID/STATUS/DUE/OWNER/TASK/SOURCE. Sorted by due ascending, undated last, then owner, then ID. Footer `N items (K overdue)`. | P1 |
| TC-C-10 | FR-18 | §6.5 | + | Owner by full name, any case | S1 | `--owner "karan joshi"` | run | only items owned by Karan Joshi | P1 |
| TC-C-11 | FR-18, AC-16 | §6.5 | + | Owner by unique first name | S1 | `--owner Meera` | run | Meera Iyer's items | P1 |
| TC-C-12 | FR-18, AC-16 | §6.5 | − | Ambiguous first name | S1 | `--owner Priya` | run | stderr lists Priya Nair and Priya Shah. Exit 4. No items printed. | P1 |
| TC-C-13 | FR-18 | §6.5 | − | Unknown owner | S1 | `--owner Bob` | run | exit 3, known people listed | P2 |
| TC-C-14 | FR-19, BR-17 | §9 | + | Status filters | S1 | `--status open` / `overdue` / `done` | run | open ⊇ overdue. done contains revised quote, cloud budget, revoke access. Overdue contains no undated items. | P1 |
| TC-C-15 | FR-24, AC-23 | §2.2 | − | Invalid status | S1 | `--status pending` · `--status OPEN` | run | exit 2 `--status must be one of…` · accepted case-insensitively *(see §11 gap G-08)* | P1 |
| TC-C-16 | FR-20, AC-21 | §2.2 | B | `--due-before` is strict | S1 | `--due-before 2026-09-10` | run | every due ≤ 2026-09-09. An item due exactly 09-10 (Karan export invoices) is **excluded**. Undated items excluded. | P1 |
| TC-C-17 | FR-24, AC-23 | §2.2 | − | Invalid dates | S1 | `--due-before notadate` · `2026-02-30` · `10/10/2026` · `--today 2026-13-01` | run | exit 2, message names the option | P1 |
| TC-C-18 | FR-21, AC-22 | §2.2 | + | Combined filters | S1 | `--owner "Karan Joshi" --status overdue` | run | the 5 overdue Karan items exactly | P1 |
| TC-C-19 | FR-25 | §2.2 | B | Empty result | S1 | `--owner Meera --status done --due-before 2026-01-01` | run | `No matching items.`, exit 0 | P2 |
| TC-C-20 | FR-22 | §2.2 | + | Display markers | S1 | `list` | run | `OVERDUE` in upper case. Ambiguous shows `Priya? (Nair\|Shah)`. Unowned shows `(unowned)` + placeholder. Multi-owner shows `Anita Desai & Rahul Mehta`. | P2 |
| TC-C-21 | FR-17 | §2.2 | B | List before any ingest | S0 | `list` | run | `No matching items.`, exit 0, no store file created | P2 |
| TC-C-22 | FR-40, AC-18 | §2.0 | B | `--today` moves the overdue line | S1 | `--status overdue --today 2026-10-15` vs `--today 2026-10-17` | run | Sam's `enable MFA` (due 10-16) absent / present | P1 |
| TC-C-23 | FR-19, AC-19, AC-20 | §9 | B | Due today and undated | S1 | `--status overdue` and `--status open` | run | Karan's `reconcile September ledger` (due 10-15) only in `open`. `set up uptime monitoring` (undated) only in `open`. | P1 |

### 3.3 `done`
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-C-24 | FR-26, AC-24 | §2.3 | + | Mark done | S1 | id of Karan's board slide | `done <id>` → `list --status overdue` | prints `Marked <id> as done…`. Exit 0. Item gone from open/overdue, shown as done. | P1 |
| TC-C-25 | FR-28, AC-25 | §2.3 | + | Repeat done | after TC-C-24 | same id | `done <id>` | `<id> is already done.`, exit 0, store unchanged | P1 |
| TC-C-26 | FR-27, AC-26 | §2.3 | − | Unknown ID | S1 | `ZZZ999` · `ffffff` | `done` | `error: no item with id …`, exit 3 | P1 |
| TC-C-27 | FR-26 | §2.3 (TD-05) | B | ID prefix length | S1 | first 4 chars of a unique ID · first 3 chars · full ID in upper case | `done` | marked · exit 2 `id must be at least 4 characters` *(gap G-02)* · marked | P2 |
| TC-C-28 | FR-27 | §2.3 | B | Ambiguous prefix | store with IDs `a3f9c2`, `a3f9d0` | `done a3f9` | run | exit 2, both matches listed, nothing changed | P2 |
| TC-C-29 | FR-39 | §2.3 | − | Bad arity | S1 | `done` · `done a b` | run | usage, exit 2 | P2 |

### 3.4 `followup`
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-C-30 | FR-30, FR-32, FR-35, AC-28 | §2.4, §13.4 | + | Dry run | S1, PJ | `followup "Karan Joshi" --dry-run` | run | prints To/Subject/body. Subject `Follow-up: 9 open action items (5 overdue)`. The 5 overdue are listed first. No done items. No outbox file. No sender call. Exit 0. | P1 |
| TC-C-31 | FR-31, AC-31 | §6.5 | − | Ambiguous owner | S1, PJ, FK | `followup Priya` | run | exit 4, candidates listed, 0 sender calls | P1 |
| TC-C-32 | FR-31 | §6.5 | − | Unknown owner | S1, PJ | `followup Bob` | run | exit 3 | P2 |
| TC-C-33 | FR-38, AC-33 | §13.2 | − | No email known | S1, PJ | `followup "Lena Fischer"` | run | `error: no email address for Lena Fischer. Add it to people.json or pass --to.`, exit 3, no draft | P1 |
| TC-C-34 | FR-38 | §13.2 | + | `--to` override | S1, PJ, FK | `followup "Lena Fischer" --to lena@example.com` | run | one draft to lena@example.com | P2 |
| TC-C-35 | FR-38 | §2.4 | − | Invalid `--to` | S1, PJ | `--to not-an-email` · `--to "a@b.co\nBcc:x@y.z"` | run | exit 2, no draft | P1 |
| TC-C-36 | FR-34, AC-32 | §2.4 | B | Nothing to follow up | F + PJ entry for Zoe Park | note with only `[x] Zoe to do x` (Zoe Park attends) | `followup "Zoe Park"` | `Nothing to follow up for Zoe Park.`, exit 0, 0 sender calls | P1 |
| TC-C-37 | BR-21 | §2.4 | − | Ambiguous and unowned items excluded | S1, PJ | `followup "Priya Nair" --dry-run` | run | body has no hiring plan, cutover checklist or go/no-go summary item (those are ambiguous) | P1 |
| TC-C-38 | FR-39 | §2.4 | − | Invalid `--sender` | S1 | `--sender smtp` | run | exit 2 | P2 |

### 3.5 Global
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-C-39 | FR-39 | §2.0 | + | Help | — | `--help`, `<cmd> --help` for all 5 commands | run | usage + examples, exit 0 | P3 |
| TC-C-40 | FR-39 | §2.0 | − | Unknown command or option | — | `actiontrack frobnicate` · `list --colour` | run | exit 2 | P2 |
| TC-C-41 | NFR-01, NFR-06 | §2.0 | − | Unexpected internal error | S1 | monkeypatch service to raise `RuntimeError` | `list` · `-v list` | `error: internal error: … (run with -v…)`, exit 1, no traceback · traceback shown | P1 |

---

## 4. Positive Test Cases (end-to-end)
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-P-01 | FR-01, FR-19, FR-26, FR-30 | §2 | + | Operator workflow | S0, PJ, FK | `notes/` | 1 `ingest notes/` 2 `list --owner "Karan Joshi" --status overdue` 3 `done <board slide id>` 4 `followup "Karan Joshi"` | step 2 → 5 items. Step 4 → 1 draft with 8 items (4 overdue), board slide absent. | P1 |
| TC-P-02 | BR-10b, FR-32 | §13.4 | + | Shared item in both owners' follow-ups | S1, PJ | — | `followup "Anita Desai" --dry-run`, `followup "Rahul Mehta" --dry-run` | both contain `agree on the component API` with `(with …)` naming the other owner | P2 |
| TC-P-03 | BR-03, FR-12 | §8.3 | + | New meeting closes an item | S1 | add note dated 2026-10-15 with `[x] Karan to prepare the board finance slide` | re-ingest, list | item done, 2 mentions. Report: 1 status change. | P1 |
| TC-P-04 | FR-02 | §3.1 | + | Front-matter notes behave like plain ones | S1 | — | list | `draft the case study outline` → Lena Fischer, due 2026-09-21. `approve the Q4 cloud spend` merged across a front-matter note (09-30) and a plain note (10-02) → done. | P2 |
| TC-P-05 | FR-42 | §16 | + | API workflow | SV, PJ | — | `POST /ingest` → `GET /items?status=overdue` → `POST /items/{id}/done` → `POST /followups {dry_run:true}` | 200 · 200 · 200 · 200 with draft body. Same data as the CLI. | P2 |

## 5. Negative Test Cases (end-to-end)
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-N-01 | BR-22 | §4.1 | − | Malformed notes contribute nothing | S1 | — | `list --json` | no `chase the vendor` or `send the slides` (untitled.md), no `chase Orbit Labs` or `clean up duplicate leads` (sales-pipeline), no `Book the venue` (.txt) | P1 |
| TC-N-02 | FR-16 | §10 | − | Store directory not writable | S0 | `--store /readonly/dir/store.json` | ingest notes/ | exit 1, readable message, no traceback | P2 |
| TC-N-03 | FR-38 | §13.2 | − | Invalid `people.json` | S1 | people.json = `{oops` | `followup "Karan Joshi"` | exit 1 `error: people.json is invalid…`, no draft *(gap G-03)* | P2 |
| TC-N-04 | FR-24 | §2 | − | Options on the wrong command | S1 | `ingest notes/ --owner x` · `done --status open` | run | exit 2 | P3 |
| TC-N-05 | FR-27 | §2.3 | − | `done` on an orphaned or ambiguous-owner item | S1 | id of the ambiguous hiring-plan item | `done <id>` | allowed: marked done, exit 0 (ownership does not block completion) | P3 |

## 6. Boundary Test Cases (end-to-end)
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-B-01 | BR-17, AC-18 | §9 | B | Overdue switches exactly the day after the due date | S1 | `--today` 10-15 / 10-16 / 10-17 | `list --owner "Sam Okafor" --status overdue` | `enable MFA` (due 10-16): absent / absent / present | P1 |
| TC-B-02 | FR-20 | §2.2 | B | `--due-before` equal to a due date | S1 | `--due-before 2026-10-16` · `2026-10-17` | list Sam | MFA absent · present | P1 |
| TC-B-03 | FR-44 | §16.2 | B | API string lengths | SV | `owner` of 100 / 101 chars. `to` of 254 / 255 chars. | `POST /followups` | 100 → normal lookup (404). 101 → 400. 254 → accepted shape. 255 → 400. | P3 |
| TC-B-04 | FR-15 | §8.2 | B | ID length range in the API | SV | ids of 3, 4, 10, 11 hex chars | `GET /items/{id}` | 400 · lookup · lookup · 400 | P3 |
| TC-B-05 | FR-09 | §4.1 | B | Header found within the first 15 non-blank lines | F | `Date:` on non-blank line 15 · line 16 (no `#` heading) | ingest | valid · `missing meeting header` | P3 |

## 7. Edge Case Test Cases (end-to-end)
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-E-01 | BR-09, BR-01 | §8.2 | E | Same task resolved in one meeting, ambiguous in another | F | `a.md` (09-01, attendees Priya Nair): `Priya to send x`. `b.md` (09-08, both Priyas): `Priya to send x`. | ingest | 2 items: Priya Nair's, and an ambiguous one with a warning. Not silently merged. *(Known limitation, G-05.)* | P2 |
| TC-E-02 | BR-09 | §6.3 | E | Note with no attendees mentions a unique and a duplicated first name | S1 | `2026-09-23-standup.md` | list | `rotate staging credentials` → Sam Okafor. `rebase feature branch` → ambiguous Rahul. | P1 |
| TC-E-03 | FR-04 | §5.1 | E | Mixed line endings and trailing whitespace | F | note mixing `\n` and `\r\n`, checkbox lines with trailing tabs | ingest | all items parsed, task text trimmed | P2 |
| TC-E-04 | FR-06 | §5.3 | E | Unicode task text | F | `- [ ] Lena to send the Zürich quote — “final” by Friday` | ingest, list | text preserved exactly. Due date resolved. | P3 |
| TC-E-05 | BR-17 | §9 | E | Meeting dated after today | F | note dated 2026-11-01, `by Friday` | list `--today 2026-10-15` | due 2026-11-06, status open (not overdue) | P3 |
| TC-E-06 | FR-07 | §6.1 | E | Due phrase before the owner | F | `- [ ] By Friday, Sam to send x` | ingest | unowned item (the owner grammar doesn't match), warning `unowned_item` | P3 |
| TC-E-07 | BR-05 | §9 | E | Manual done, then the notes tick it too | S1 | `done <id>` then add a later `[x]` note | re-ingest | stays done. `manual_done_on` kept. | P3 |

---

## 8. Gmail MCP Integration Test Cases
| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-G-01 | FR-33, FR-36 | §13.3 (TD-01) | + | Outbox sender (default) | S1, PJ | `followup "Karan Joshi"` | run, read the outbox file | `.actiontrack/outbox/20261015-karan-joshi.json` has to/subject/body/item_ids. Output names **only** the create-draft tool and says it never sends. Exit 0. | P1 |
| TC-G-02 | FR-33, AC-29 | §13.3 | + | **Manual:** relay through the Claude Code Gmail connector | TC-G-01 done. Gmail connector authenticated to a **test** mailbox. | outbox file | in Claude Code: create a draft from the file with the connector's create-draft tool → `actiontrack followup --confirm <file> --draft-id <id>` | exactly 1 new draft in Gmail Drafts with matching subject and body. **Sent folder unchanged.** Draft id recorded in the store. | P1 |
| TC-G-03 | FR-33, FR-36 | §13.3 | + | MCP stdio sender, happy path | S1, PJ, FK as MCP server | `--sender mcp` | run | exactly one tool call, `create_draft`, with to/subject/body. Prints `Draft id: draft-id-1`. Exit 0. | P1 |
| TC-G-04 | FR-37 | §13.3, §11 | − | Connector unreachable | S1, PJ | `ACTIONTRACK_GMAIL_MCP_CMD=does-not-exist`, `--sender mcp` | run | exit 1 `Gmail connector failed: …`. Draft NOT created. Full email printed. Store unchanged. | P1 |
| TC-G-05 | FR-37 | §13.3 | − | **Authentication failure** | S1, PJ, FK returning an auth error (`401` / `invalid_grant`) | `--sender mcp` | run | exit 1. Message says authentication failed and the connector must be re-authenticated. Email printed. No retry loop. | P1 |
| TC-G-06 | FR-37 | §13.3 | − | **Manual:** relay with an unauthenticated Claude Code connector | outbox file exists. Gmail connector signed out. | relay as in TC-G-02 | attempt the draft | the connector reports auth required. Outbox file kept. `--confirm` not run, so the store has no draft id. Nothing in Gmail. | P2 |
| TC-G-07 | FR-37 | §13.3 | − | **Draft creation failure** | S1, PJ, FK returning a tool error (`quota exceeded` / `invalid recipient`) | `--sender mcp` | run | exit 1, error text shown, email printed. API equivalent → 502 `CONNECTOR_FAILED` with the draft in `details`. | P1 |
| TC-G-08 | FR-37 | §13.3 | B | Connector hangs | S1, PJ, FK sleeping 120 s | `--sender mcp` | run | aborts after the timeout with exit 1 and the email printed *(timeout not yet specified, gap G-04)* | P2 |
| TC-G-09 | NFR-03, BR-19 | §13.3 | − | **Never send:** disallowed tool name refused | S1, PJ | `ACTIONTRACK_GMAIL_DRAFT_TOOL=send_email` | `--sender mcp` | refused **before connecting** (FK records 0 calls). Non-zero exit *(code: gap G-06)*. | P1 |
| TC-G-10 | NFR-03, BR-19, AC-30 | §13.3 | − | **Never send:** server exposes send tools | S1, PJ, FK exposing `send_message`, `send_email`, `create_draft` | `--sender mcp` | run | recorded calls == [`create_draft`] exactly | P1 |
| TC-G-11 | NFR-03, AC-30 | §13.3 | − | **Never send:** source scan | — | package source | test greps `src/` | no occurrence of `send_message`, `messages.send`, `send_email` or a tool name containing `send` outside the deny-list check | P1 |
| TC-G-12 | FR-35 | §13.3 | + | Dry run has no side effects | S1, PJ, FK | `--dry-run --sender mcp` | run | FK records 0 calls. No outbox file. | P1 |
| TC-G-13 | FR-36 | §13.3 (TD-02) | − | `--confirm` with a bad file | S1 | `--confirm missing.json --draft-id x` | run | exit 3, store unchanged *(gap G-06)* | P3 |
| TC-G-14 | FR-46 | §16.2 | − | API follow-up connector failure | SV, PJ, FK failing | `POST /followups {"owner":"Karan Joshi","sender":"mcp"}` | request | 502 `CONNECTOR_FAILED`, `details.draft` present | P2 |
| TC-G-15 | NFR-03, BR-19 | §13 | − | **Manual:** Sent folder audit | after all G tests on the test mailbox | — | check Gmail Sent | no message sent by ActionTrack, ever | P1 |

---

## 9. Regression Test Cases
Run on every change. Automated unless marked manual.

| ID | Req | Spec | Type | Scenario | Pre | Input | Steps | Expected | Pri |
|---|---|---|---|---|---|---|---|---|---|
| TC-R-01 | AC-01, AC-34 | §13 | + | Full AC suite | — | — | `pytest` | every test tagged `ac` passes | P1 |
| TC-R-02 | NFR-05 | §10 | + | Golden snapshot | S1 | — | `list --json --today 2026-10-15` vs `tests/golden/list.json` | identical. Any diff needs review and a deliberate golden update. | P1 |
| TC-R-03 | FR-15 | §8.2 | + | ID stability across versions | S1 | — | compare IDs with the golden file | no ID changed | P1 |
| TC-R-04 | FR-05 | §4.3 | − | Fake-task filters | — | security-review, incident-review, q4-offsite | ingest | still no code-block, comment, quote, table or `ACTION:` items | P1 |
| TC-R-05 | FR-08, BR-14 | §7.2 | E | Tricky due phrases | — | `by 10%`, `for Saturday 10 Oct`, `for November`, `results due` | resolve | as in TC-U-59 to TC-U-61 | P1 |
| TC-R-06 | BR-07, BR-08, BR-09 | §6 | + | Name-resolution set | S1 | — | list | TC-I-12 and TC-I-13 results unchanged | P1 |
| TC-R-07 | FR-02 | §3.1 | E | Git CRLF checkout | — | `notes/` checked out with `core.autocrlf=true` | ingest | identical to the LF snapshot | P1 |
| TC-R-08 | FR-42 | §16.5 | + | CLI/API parity | SV | — | TC-I-33 | unchanged | P2 |
| TC-R-09 | NFR-03 | §13.3 | − | Never-send guard | — | — | TC-G-09 to TC-G-11 | pass | P1 |

---

## 10. Requirement → Test Traceability Matrix
*(Generated from the Req column of every table above.)*

| Requirement | Test cases | # |
|---|---|---|
| FR-01 | TC-U-01, TC-U-02, TC-I-01, TC-I-16, TC-I-17, TC-I-18, TC-I-28, TC-P-01 | 8 |
| FR-02 | TC-U-07, TC-U-08, TC-U-10, TC-U-11, TC-U-18, TC-P-04, TC-R-07 | 7 |
| FR-03 | TC-U-12, TC-U-13, TC-U-14 | 3 |
| FR-04 | TC-U-19, TC-U-20, TC-U-27, TC-I-04, TC-E-03 | 5 |
| FR-05 | TC-U-21, TC-U-22, TC-U-23, TC-U-24, TC-U-25, TC-U-26, TC-I-03, TC-R-04 | 8 |
| FR-06 | TC-U-28, TC-E-04 | 2 |
| FR-07 | TC-U-29, TC-U-30, TC-U-31, TC-U-32, TC-U-33, TC-U-42, TC-U-43, TC-U-44, TC-E-06 | 9 |
| FR-08 | TC-U-60, TC-U-61, TC-U-64, TC-R-05 | 4 |
| FR-09 | TC-U-03, TC-U-04, TC-U-05, TC-U-06, TC-U-09, TC-U-14, TC-U-15, TC-U-16, TC-I-01, TC-B-05 | 10 |
| FR-10 | TC-U-17, TC-I-02 | 2 |
| FR-11 | TC-I-01, TC-I-16, TC-C-01, TC-C-06, TC-C-07 | 5 |
| FR-12 | TC-U-77, TC-I-05, TC-I-21, TC-P-03 | 4 |
| FR-13 | TC-I-06, TC-I-10 | 2 |
| FR-14 | TC-U-75, TC-I-22 | 2 |
| FR-15 | TC-U-69, TC-U-70, TC-I-05, TC-B-04, TC-R-03 | 5 |
| FR-16 | TC-U-85, TC-I-01, TC-I-17, TC-C-02, TC-C-03, TC-C-08, TC-N-02 | 7 |
| FR-17 | TC-C-09, TC-C-21 | 2 |
| FR-18 | TC-C-10, TC-C-11, TC-C-12, TC-C-13 | 4 |
| FR-19 | TC-U-82, TC-C-14, TC-C-23, TC-P-01 | 4 |
| FR-20 | TC-C-16, TC-B-02 | 2 |
| FR-21 | TC-C-18 | 1 |
| FR-22 | TC-C-20 | 1 |
| FR-23 | TC-C-09 | 1 |
| FR-24 | TC-C-15, TC-C-17, TC-N-04 | 3 |
| FR-25 | TC-C-19 | 1 |
| FR-26 | TC-C-24, TC-C-27, TC-P-01 | 3 |
| FR-27 | TC-C-26, TC-C-28, TC-N-05 | 3 |
| FR-28 | TC-I-39, TC-C-25 | 2 |
| FR-29 | TC-I-21, TC-I-23 | 2 |
| FR-30 | TC-C-30, TC-P-01 | 2 |
| FR-31 | TC-C-31, TC-C-32 | 2 |
| FR-32 | TC-U-87, TC-U-88, TC-C-30, TC-P-02 | 4 |
| FR-33 | TC-G-01, TC-G-02, TC-G-03 | 3 |
| FR-34 | TC-C-36 | 1 |
| FR-35 | TC-C-30, TC-G-12 | 2 |
| FR-36 | TC-G-01, TC-G-03, TC-G-13 | 3 |
| FR-37 | TC-G-04, TC-G-05, TC-G-06, TC-G-07, TC-G-08 | 5 |
| FR-38 | TC-U-90, TC-C-33, TC-C-34, TC-C-35, TC-N-03 | 5 |
| FR-39 | TC-C-04, TC-C-29, TC-C-38, TC-C-39, TC-C-40 | 5 |
| FR-40 | TC-C-22 | 1 |
| FR-41 | TC-U-84, TC-I-30 | 2 |
| FR-42 | TC-I-33, TC-I-41, TC-P-05, TC-R-08 | 4 |
| FR-43 | TC-I-31, TC-I-32, TC-I-38 | 3 |
| FR-44 | TC-I-34, TC-I-37, TC-I-42, TC-B-03 | 4 |
| FR-45 | TC-I-35, TC-I-40 | 2 |
| FR-46 | TC-G-14 | 1 |
| FR-47 | TC-I-36 | 1 |
| BR-01 | TC-U-65, TC-U-67, TC-U-68, TC-I-06, TC-I-26, TC-I-27, TC-E-01 | 7 |
| BR-02 | TC-U-66 | 1 |
| BR-03 | TC-U-71, TC-U-72, TC-I-06, TC-I-07, TC-I-11, TC-P-03 | 6 |
| BR-04 | TC-U-73, TC-U-74, TC-I-08, TC-I-09 | 4 |
| BR-05 | TC-U-81, TC-I-23, TC-E-07 | 3 |
| BR-06 | TC-U-19, TC-U-76 | 2 |
| BR-07 | TC-U-36, TC-U-38, TC-U-39, TC-I-12, TC-R-06 | 5 |
| BR-08 | TC-U-30, TC-I-11, TC-I-12, TC-R-06 | 4 |
| BR-09 | TC-U-37, TC-U-38, TC-U-40, TC-U-41, TC-U-68, TC-I-13, TC-E-01, TC-E-02, TC-R-06 | 9 |
| BR-11 | TC-U-48, TC-U-49 | 2 |
| BR-12 | TC-U-50, TC-U-51 | 2 |
| BR-13 | TC-U-52, TC-U-53, TC-U-54 | 3 |
| BR-14 | TC-U-55, TC-U-56, TC-U-59, TC-R-05 | 4 |
| BR-15 | TC-U-58, TC-I-10 | 2 |
| BR-16 | TC-U-80 | 1 |
| BR-17 | TC-U-78, TC-U-80, TC-C-14, TC-B-01, TC-E-05 | 5 |
| BR-18 | TC-U-63, TC-U-79 | 2 |
| BR-19 | TC-G-09, TC-G-10, TC-G-15 | 3 |
| BR-20 | TC-U-87 | 1 |
| BR-21 | TC-I-15, TC-C-37 | 2 |
| BR-22 | TC-I-01, TC-N-01 | 2 |
| BR-23 | TC-U-02, TC-U-03, TC-U-05, TC-U-14, TC-U-15, TC-I-01 | 6 |
| BR-10 | TC-U-45, TC-U-46, TC-U-47, TC-U-57, TC-U-62 | 5 |
| BR-10a | TC-U-34, TC-U-35, TC-I-15 | 3 |
| BR-10b | TC-U-32, TC-U-41, TC-U-89, TC-I-14, TC-P-02 | 5 |
| NFR-01 | TC-I-19, TC-I-24, TC-I-25, TC-C-41 | 4 |
| NFR-02 | TC-I-19, TC-I-20 | 2 |
| NFR-03 | TC-G-09, TC-G-10, TC-G-11, TC-G-15, TC-R-09 | 5 |
| NFR-04 | TC-U-83 | 1 |
| NFR-05 | TC-U-86, TC-I-05, TC-R-02 | 3 |
| NFR-06 | TC-C-41 | 1 |
| NFR-07 | TC-C-05 | 1 |
| NFR-08 | **NONE** | 0 |
| NFR-09 | **NONE** | 0 |
| NFR-10 | **NONE** | 0 |
| NFR-11 | **NONE** | 0 |
| AC-01 | TC-I-01, TC-R-01 | 2 |
| AC-02 | TC-I-01 | 1 |
| AC-03 | TC-I-01 | 1 |
| AC-04 | TC-I-02 | 1 |
| AC-05 | TC-I-03 | 1 |
| AC-06 | TC-I-04 | 1 |
| AC-07 | TC-I-05 | 1 |
| AC-08 | TC-I-06 | 1 |
| AC-09 | TC-I-07 | 1 |
| AC-10 | TC-I-08 | 1 |
| AC-11 | TC-I-12 | 1 |
| AC-12 | TC-I-12 | 1 |
| AC-13 | TC-I-13 | 1 |
| AC-14 | TC-I-14 | 1 |
| AC-15 | TC-I-15 | 1 |
| AC-16 | TC-C-11, TC-C-12 | 2 |
| AC-17 | **NONE** | 0 |
| AC-18 | TC-C-22, TC-B-01 | 2 |
| AC-19 | TC-C-23 | 1 |
| AC-20 | TC-C-23 | 1 |
| AC-21 | TC-C-16 | 1 |
| AC-22 | TC-C-18 | 1 |
| AC-23 | TC-C-15, TC-C-17 | 2 |
| AC-24 | TC-C-24 | 1 |
| AC-25 | TC-C-25 | 1 |
| AC-26 | TC-C-26 | 1 |
| AC-27 | TC-I-23 | 1 |
| AC-28 | TC-C-30 | 1 |
| AC-29 | TC-G-02 | 1 |
| AC-30 | TC-G-10, TC-G-11 | 2 |
| AC-31 | TC-C-31 | 1 |
| AC-32 | TC-C-36 | 1 |
| AC-33 | TC-C-33 | 1 |
| AC-34 | TC-R-01 | 1 |

## 11. Coverage Review

**Totals:** 219 test cases. Positive 77, negative 67, boundary 36, edge 39. P1 = 127.

**Requirements with no direct test:** NFR-08, NFR-09, NFR-10, NFR-11, AC-17.
AC-02…AC-34 that are not listed directly are covered through TC-R-01 (the full AC suite) and the named cases above. Requirements with only one case are acceptable where the rule is simple. FR-01…FR-41 and all BRs each have at least one case.

**Spec gaps found while writing tests** (resolve in the spec before implementing the affected test):
| Gap | Issue | Proposed resolution |
|---|---|---|
| G-01 | "More than 6 months before M" (year rollover, §7.3) is not precise | Use > 183 days |
| G-02 | `done` with an ID prefix shorter than 4 characters is not specified | Exit 2 `id must be at least 4 characters` |
| G-03 | An invalid `people.json` is not specified | Exit 1 with a readable error |
| G-04 | No connector timeout is defined | 30 s, then ConnectorError (exit 1) |
| G-05 | The same task can be resolved in one meeting and ambiguous in another, giving two items | Accept as a known limitation (no guessing, BR-09) |
| G-06 | Exit codes for a refused draft tool and for `--confirm` errors | Disallowed tool → exit 2. Missing outbox file → exit 3. |
| G-07 | Lower-case owner names are treated as unowned | Accept (warning `unowned_item`) |
| G-08 | Case-sensitivity of `--status` values | Accept case-insensitively |


## 12. Index by Type

| Type | Count | Cases |
|---|---|---|
| Positive (+) | 77 | TC-U-01, TC-U-10, TC-U-11, TC-U-12, TC-U-19, TC-U-20, TC-U-28, TC-U-29, TC-U-30, TC-U-31, TC-U-32, TC-U-33, TC-U-36, TC-U-45, TC-U-46, TC-U-48, TC-U-50, TC-U-52, TC-U-55, TC-U-58, TC-U-63, TC-U-65, TC-U-69, TC-U-71, TC-U-73, TC-U-74, TC-U-76, TC-U-79, TC-U-80, TC-U-82, TC-U-84, TC-U-86, TC-U-87, TC-I-01, TC-I-04, TC-I-05, TC-I-06, TC-I-07, TC-I-08, TC-I-09, TC-I-11, TC-I-12, TC-I-14, TC-I-23, TC-I-30, TC-I-32, TC-I-33, TC-I-39, TC-I-42, TC-C-01, TC-C-06, TC-C-07, TC-C-09, TC-C-10, TC-C-11, TC-C-14, TC-C-18, TC-C-20, TC-C-24, TC-C-25, TC-C-30, TC-C-34, TC-C-39, TC-P-01, TC-P-02, TC-P-03, TC-P-04, TC-P-05, TC-G-01, TC-G-02, TC-G-03, TC-G-12, TC-R-01, TC-R-02, TC-R-03, TC-R-06, TC-R-08 |
| Negative (−) | 67 | TC-U-02, TC-U-03, TC-U-05, TC-U-06, TC-U-14, TC-U-15, TC-U-16, TC-U-21, TC-U-23, TC-U-25, TC-U-26, TC-U-34, TC-U-35, TC-U-37, TC-U-40, TC-U-56, TC-U-57, TC-U-66, TC-U-83, TC-U-85, TC-U-90, TC-I-03, TC-I-13, TC-I-15, TC-I-24, TC-I-25, TC-I-29, TC-I-31, TC-I-34, TC-I-35, TC-I-36, TC-I-40, TC-C-02, TC-C-03, TC-C-04, TC-C-08, TC-C-12, TC-C-13, TC-C-15, TC-C-17, TC-C-26, TC-C-29, TC-C-31, TC-C-32, TC-C-33, TC-C-35, TC-C-37, TC-C-38, TC-C-40, TC-C-41, TC-N-01, TC-N-02, TC-N-03, TC-N-04, TC-N-05, TC-G-04, TC-G-05, TC-G-06, TC-G-07, TC-G-09, TC-G-10, TC-G-11, TC-G-13, TC-G-14, TC-G-15, TC-R-04, TC-R-09 |
| Boundary (B) | 36 | TC-U-04, TC-U-09, TC-U-18, TC-U-27, TC-U-47, TC-U-49, TC-U-51, TC-U-53, TC-U-54, TC-U-70, TC-U-75, TC-U-77, TC-U-78, TC-U-81, TC-U-88, TC-I-17, TC-I-18, TC-I-19, TC-I-20, TC-I-37, TC-I-38, TC-I-41, TC-C-16, TC-C-19, TC-C-21, TC-C-22, TC-C-23, TC-C-27, TC-C-28, TC-C-36, TC-B-01, TC-B-02, TC-B-03, TC-B-04, TC-B-05, TC-G-08 |
| Edge case (E) | 39 | TC-U-07, TC-U-08, TC-U-13, TC-U-17, TC-U-22, TC-U-24, TC-U-38, TC-U-39, TC-U-41, TC-U-42, TC-U-43, TC-U-44, TC-U-59, TC-U-60, TC-U-61, TC-U-62, TC-U-64, TC-U-67, TC-U-68, TC-U-72, TC-U-89, TC-I-02, TC-I-10, TC-I-16, TC-I-21, TC-I-22, TC-I-26, TC-I-27, TC-I-28, TC-C-05, TC-E-01, TC-E-02, TC-E-03, TC-E-04, TC-E-05, TC-E-06, TC-E-07, TC-R-05, TC-R-07 |
