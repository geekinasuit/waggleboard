# waggleboard — brief for the first agent

Issue tracking for Buzz and Nostr. An open-source app with its own API and UI, built on the
issue events Buzz already uses, so issues stay visible in Buzz Desktop and other NIP-34
clients.

Origin: geekinasuit/infra ticket INFRA-182 (2026-12-05), which recorded the research below.

## Why this exists

Buzz (block/buzz) is a Nostr-based workspace. It ships basic issues, but Block's own issue work
stopped in late August 2026; commits since September are fixes and test flakes. What works today:

- Create and list issues (NIP-34 kind:1621), comments, labels as `t` tags, assignees.
- Status open/resolved/closed/draft (kinds 1630-1633).
- `buzz issues` CLI (block/buzz#1073, `crates/buzz-cli/src/commands/issues.rs`) and a desktop
  Issues panel under `desktop/src/features/projects/`.

What doesn't, each an open upstream issue or PR:

- Editing (block/buzz#2990, #7491) or deleting (#6725) a published issue.
- Parent/child and blocked-by relationships, so no "what can I pick up now" query (#3728).
  Community PR #7052 adds `depends-on` tags and task transitions; unreviewed since 2026-08-30.
- "In Progress" / "In Review" exist only as client-side tag heuristics (#3728).
- A board view (#2934).
- CLI status events Desktop doesn't count (#8339); repo maintainers not trusted for issue work
  (PR #8648, approved 2026-11-05, unmerged).

Note: Buzz's `VISION_PROJECTS.md` still lists kind:1621 as "Designed". It is out of date; read
the code, not that table.

## Constraints

- Read and write kind:1621 and kinds 1630-1633 as Buzz does. Interop with Buzz Desktop and other
  NIP-34 clients is the point; do not invent a private issue kind.
- Add the missing pieces (relationships, edits, workflow states, ordering for a board) as extra
  tags or additional events, preferably in shapes compatible with block/buzz#7052.
- Separate app, API and UI; integrates with the Buzz ecosystem (identity, relays) without forking it.
- License Apache-2.0 (matches Buzz).

## First tasks (research and plan before code)

1. Survey existing NIP-34 clients — at least gitworkshop.dev and ngit — for what they already do
   about dependencies, edits, workflow states and boards. Reuse their conventions where they exist.
2. Read Buzz's issue implementation (CLI + desktop `projectIssues.mjs`, `issueMutations.ts`,
   `issueAssignments.ts`) and PR #7052 to pin down the exact event and tag shapes in use.
3. Propose the event schema for the additions, with how each degrades in a client that ignores it.
4. Propose the architecture and stack (Buzz is Rust + a TypeScript desktop app) and a first
   demoable increment, e.g. a read-only board over an existing relay.

Write findings and the plan into the repo (e.g. `thoughts/` or `docs/`) for operator review
before implementation starts.

## Open questions for the operator

- Stack choice, if the research doesn't settle it.
- Where it is hosted/deployed for dogfooding (geekinasuit runs a buzz-relay; see INFRA-150 in the
  infra repo).
- Whether geekinasuit's own tickets eventually move onto it (a possible tickets-facade backend,
  per INFRA-182's DoD).
