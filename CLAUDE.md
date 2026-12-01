# CLAUDE.md — ActionTrack

Persistent context for every Claude Code session on this project. Read this first, then the
doc for the phase you are working on. Do not copy content from `docs/` into this file. Link to it.

## 1. Project overview

`actiontrack` is a CLI that reads Markdown meeting notes, tracks the action items in them,
and drafts follow-up emails as **Gmail drafts** (via the Gmail MCP connector). It never sends.

| Command | Does |
|---|---|
| `actiontrack ingest <folder>` | Parse every `.md` note, then create or update items in the local store |
| `actiontrack list [--owner] [--status open\|done\|overdue] [--due-before <date>]` | Show items |
| `actiontrack done <id>` | Mark an item done |
| `actiontrack followup <owner> [--dry-run]` | One Gmail **draft** per owner covering open and overdue items |
| `actiontrack serve` | Local JSON HTTP API over the same service layer (spec §16) |

Objectives: one consolidated, de-duplicated list of action items, true status per item,
relative deadlines resolved to real dates, safe one-command follow-ups, no crash on messy
input. Full list: `docs/requirements.md` §3.

## 2. Documentation map (source of truth)

| Doc | Path | Phase / status |
|---|---|---|
| Problem statement (verbatim + reconstruction) | `docs/00-problem-statement.md` | done |
| Requirements (FR / NFR / BR / edge cases / AC / decisions) | `docs/requirements.md` | done, decisions resolved in spec §15 |
| Specification / design (incl. HTTP API §16) | `docs/spec.md` | approved |
| Test cases | `docs/test-cases.md` | done |
| Implementation plan | `docs/implementation-plan.md` | awaiting approval |
| Tasks (checklist, one line per task) | `docs/tasks.md` | after plan |
| Session plan / time budget | `docs/PLAN.md` | reference |
| Conversation exports | `exports/` | one file per session |

If a doc listed as "next" or "after …" does not exist yet, create it in its own phase session.
Do not improvise its content inside another phase.

## 3. SDD workflow (spec-driven development)

Each phase is a **separate Claude Code session**. Handover happens only through files in `docs/`.

1. **Requirements**: `docs/requirements.md`
2. **Specification**: `docs/spec.md`. Resolves the open decisions (D-xx) and defines
   modules, data model, parsing grammar, the date-resolution table and the CLI contract.
3. **Test cases**: `docs/test-cases.md`. Every AC-xx maps to at least one TC-xx.
4. **Implementation plan + tasks**: `docs/implementation-plan.md`, `docs/tasks.md`
5. **Implementation**: tests first, working through `docs/tasks.md` in order
6. **Verification**: run against `notes/`, check every AC, write the README, push

Rules:
- Start a session by reading `CLAUDE.md` and the docs for the current and previous phase.
- Never write code that is not traceable to an FR/BR. Reference IDs in commit messages and
  test names (e.g. `test_br07_single_priya_resolves_to_full_name`).
- If implementation reveals a gap in the spec, update the spec doc first, then the code.
- A decision changed mid-project is recorded in `docs/spec.md` §15 under "Decisions".
- Tick items in `docs/tasks.md` as they are completed.
- End every session with `/export` and save the export to `exports/NN-<phase>.md`.

## 4. Technology stack (confirmed in spec §1.1)

- **Python 3.11+**, standard library first.
- CLI: `argparse`, exposed as the `actiontrack` console script. API: stdlib `http.server`, localhost, bearer token.
- Dates: `datetime` plus our own resolver. No heavy NLP date libraries, because the rules must be deterministic.
- Store: one JSON file (`.actiontrack/store.json`), atomic replace.
- Tests: `pytest`.
- Email: Gmail MCP connector, **create-draft only**, via the `DraftSender` outbox (default) or mcp (spec §13).

## 5. Architecture (target, details in the spec)

```
src/actiontrack/
  cli.py          # argument parsing, output formatting, exit codes. No business logic.
  scanner.py      # walk folder, classify files (.md / ignored / malformed + reason)
  parser.py       # header/front-matter, checkbox extraction, skip code/comments/quotes
  owners.py       # owner patterns, attendee-based resolution, ambiguity, placeholders
  dates.py        # meeting-date parsing + relative due-date resolution (BR-10..BR-15)
  dedupe.py       # normalisation key + merge/status propagation (BR-01..BR-06)
  store.py        # persistence, stable IDs, atomic save
  status.py       # effective status / overdue at query time (BR-16..BR-18)
  followup.py     # compose email; DraftSender interface (outbox / mcp / dry-run)
  service.py      # use-cases shared by CLI and API
  api.py          # HTTP API: auth, validation, error mapping. No business logic.
tests/
  unit/           # one file per module
  integration/    # full runs against notes/ fixture
notes/            # sample input. READ-ONLY, never modify.
```

Dependencies flow one way: `cli | api → service → (parser, owners, dates, dedupe, store)`.
The modules are pure functions where possible, with I/O only in `scanner`, `store`, `cli` and the sender.

## 6. Business rules and constraints you must not break

Full list: `docs/requirements.md` §8 (BR-xx) and §9 (C-xx). Most important:

- **Never send email.** Only the create-draft operation of the connector may be called (BR-19, NFR-03).
- **Never crash on input.** Malformed notes are skipped whole and reported with a fixed
  reason (BR-22, BR-23). Sample malformed files: empty, binary, no header, unparseable date.
- **Only `.md` files.** Only checkbox lines (`-`/`*`/`+` + `[ ]`/`[x]`/`[X]`, any indent).
  Ignore code blocks, HTML comments, block quotes, tables and `ACTION:` lines.
- **Never guess an owner.** `Priya` with both Priya Nair and Priya Shah present means ambiguous,
  with a warning (BR-09). `Priya N.` resolves by initial. Everyone/Team/TBD/Someone means unowned.
- **Due dates resolve relative to the meeting date**, not today. Keep the raw phrase too.
- **Overdue is computed, never stored**: open AND due < today (strictly).
- **Duplicates merge**: same owner + normalised task. The latest mention sets status. The latest dated
  mention sets the due date. A manual `done` survives re-ingest.
- **Ingest is idempotent** and IDs are stable.
- **`notes/` is read-only.**
- Time box: about 1 hour total. Push code plus **all** `/export` files.

## 7. Coding conventions

- PEP 8, type hints on all public functions, `from __future__ import annotations`.
- Small pure functions. Dataclasses for `Note`, `ActionItem`, `IngestReport`.
- No business logic in `cli.py`. No `print` outside `cli.py`.
- Errors: raise our own exceptions (`MalformedNoteError(reason)`, `AmbiguousOwnerError`, …),
  catch them at the per-file boundary in ingest, and never let them escape to a stack trace.
- "Today" is always injected (`--today`), never read deep inside logic. This keeps tests deterministic.
- Reference requirement IDs in docstrings where a function implements a rule (`# BR-11`).
- No new dependencies without recording them in the spec.

## 8. Testing

```bash
pip install -e ".[dev]"
pytest                       # all tests
pytest tests/unit -q         # fast unit tests
pytest -k br09               # tests for one rule
actiontrack ingest notes/ --store /tmp/at.json --today 2026-10-15   # manual smoke run
```

- Every AC-xx in `docs/requirements.md` §13 has a matching test (see `docs/test-cases.md`).
- Use `--today 2026-10-15` as the reference date for fixtures, unless a test says otherwise.
- Integration tests use a temporary store and never the real Gmail connector. Use the
  dry-run / fake `DraftSender`.
- Before claiming a phase is done, run the full suite and the smoke run, and report real output.

## 9. Git

- This folder is its own repo (do not use the home-directory repo above it).
- Commit messages: `<phase/area>: <summary> (FR-xx, BR-xx)`.
- Never commit `.idea/`, local stores (`*.db`, `*.json` stores) or secrets.
