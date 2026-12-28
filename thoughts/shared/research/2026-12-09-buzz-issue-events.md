# Buzz issue events: what Buzz reads, writes and accepts

Research for [#2](https://github.com/geekinasuit/waggleboard/issues/2), 2026-12-09. Feeds the event
schema (#3).

## Summary

1. **The desktop app the brief describes is gone from block/buzz.** It was deleted on 2026-12-08
   (block/buzz#9563). Its replacement, block/buzz-app, shows issues read-only: no create, edit,
   assign or status change, no board, and no status in its issue list.
2. **Interop now has four targets with different rules:** the `buzz` CLI (writes), the new app
   (reads), the relay (accepts or refuses), and the new app's signer (signs or refuses, for tools
   that use a Buzz identity through it). The old desktop app still matters as the origin of the
   assignment format, and for anyone who has not upgraded.
3. **Buzz's relay refuses kinds it does not know.** NIP-22 comments (1111), NIP-32 labels (1985) and
   the proposed kanban kinds (30301, 30302) are all refused. On a Buzz relay, our additions must be
   tags on kinds Buzz already accepts.
4. **An unresolvable `e` tag on an issue can hide that issue from everyone.** Parent or blocked-by
   links must not use an unmarked, `root` or `reply` `e` tag on kind 1621.
5. **Maintainer trust differs.** The new app accepts status from listed maintainers. The CLI's
   assignment rules do not, and neither do #7052's.
6. **#7052's formats would work on today's relay** but have design limits (below), and dependencies
   can only be set when an issue is created.
7. **The new app's signer refuses kind 1,** which Buzz uses for comments and assignments, and kind 5
   (deletion). An agent the app launches cannot write either through the CLI, nor can a CLI paired
   with the app.
8. **Around a private repository, kinds 1, 30023 and 30078 appear readable by outsiders.** The relay
   hides NIP-34 kinds by repository and channel messages by channel, and these are neither.

## What was read

| Source | Commit | Date |
|---|---|---|
| block/buzz `main` (CLI, SDK, relay) | `a40d5ead7161ef0595ae45da05540b8455103597` | 2026-12-10 UTC |
| block/buzz before the desktop removal ("old desktop") | `2126845008695be4507a011170735fea1e2509e7` | parent of `9e8529ab4` |
| block/buzz-app `main` ("new app") | `1833c8e95befcad319e50233750d818a8fd1f64b` | 2026-12-10 UTC |
| block/buzz-mobile (searched for issue kinds only) | `02135e00225d2ec4866e0ca36484a78475897301` | 2026-12-09 clone |
| block/buzz#7052 head | `67494c30890b7269305e6ab2678ad62b78a47f0d` | open |
| block/buzz#8648 (description only) | `2b9f928b1a1f313888438f78e073aa49b9c7a255` | open |
| NIP-34 (`34.md` in nostr-protocol/nips) | `7b2b4633a305db26e8356bb5454a6c190ad6083e` | fetched 2026-12-09 |

Everything here comes from reading code. Nothing was run against a relay, and the example events are
derived from the code that builds them, not captured. The relay claims should be tested before #3
depends on them; see "Not established".

Paths below are in block/buzz `main` unless marked *old desktop* or *new app*.

## Event shapes

`<owner>` is the repository owner's public key and `<repo>` its `d` tag. All ids and keys are
64-character hex.

### Issue: kind 1621

Written by `buzz issues create` (`crates/buzz-sdk/src/builders.rs:1534`):

```json
{
  "kind": 1621,
  "content": "<markdown body>",
  "tags": [
    ["a", "30617:<owner>:<repo>"],
    ["p", "<owner>"],
    ["p", "<other recipient>"],
    ["subject", "<title>"],
    ["t", "<label>"],
    ["h", "<channel uuid>"]
  ]
}
```

- `a`, the owner's `p`, and `subject` are always written. Title: 1 to 256 bytes. Body: up to 64 KiB
  in the builder, 256 KiB at the relay.
- Extra `p` tags only notify people. They are **not** assignees.
- The last tag records where the issue came from, and only appears when Buzz's agent harness sets
  an environment variable: `h` for a public channel, or `["buzz-origin-agent", "<name>"]` for a
  private conversation (`crates/buzz-cli/src/commands/mod.rs:54`).
- The old desktop wrote the same tags, plus a category label (`issue` by default), and no `h`.
- Labels are fixed at creation. There is no label-change event.

The new app takes the title from `subject`, else the first line of the body.

### Status: kinds 1630 to 1633

Written by `buzz issues status` (`builders.rs:1800`, `commands/issues.rs:525`):

```json
{
  "kind": 1632,
  "content": "<optional reason>",
  "tags": [
    ["e", "<issue id>", "", "root"],
    ["p", "<owner>"],
    ["a", "30617:<owner>:<repo>"],
    ["r", "<earliest unique commit>"]
  ]
}
```

The owner's `p` and the `a` are written only if `--repo-owner` and `--repo-id` are given, and `r`
only with `--euc`. Each `--to` adds another `p`. A status can also carry the same `h` or
`buzz-origin-agent` tag as an issue. If the CLI is configured with an owner attestation, every event
it signs gets an `auth` tag too (`crates/buzz-cli/src/client.rs:630`).

| Kind | NIP-34 | CLI word | Old desktop showed | New app shows |
|---|---|---|---|---|
| none | Open | | Backlog, or from labels (below) | Open, or Draft if labelled `draft` |
| 1630 | Open | `open` | Backlog, or from labels | Open |
| 1631 | Resolved | `resolved`, `merged` | Done | Done |
| 1632 | Closed | `closed` | Closed | Closed |
| 1633 | Draft | `draft` | Triage | Draft |

The old desktop's label rules, checked in order when the status was open or absent: `in-review` or
`review` gives In Review; `in-progress` or `active` gives In Progress; `triage` gives Triage
(*old desktop* `desktop/src/features/projects/projectIssues.mjs:69`). **The new app dropped all of
these** and only looks at `draft`.

### Comment: kind 1

Written by the old desktop (*old desktop* `desktop/src/features/projects/hooks.ts:370`,
`createProjectIssueComment`). `buzz issues` has no comment command; `buzz social publish
--reply-to <issue id>` reportedly works (block/buzz#7491).

```json
{
  "kind": 1,
  "content": "<markdown>",
  "tags": [
    ["e", "<issue id>", "", "root"],
    ["a", "30617:<owner>:<repo>"],
    ["p", "<owner>"], ["p", "<issue author>"], ["p", "<anyone mentioned>"]
  ]
}
```

NIP-34 says replies should be kind 1111. Buzz uses kind 1 because its relay refuses 1111, as a
comment in the old desktop says. The new app reads both.

### Assignment: kind 1 with a label

Written by `buzz issues assign` and `unassign` (`builders.rs:1655`):

```json
{
  "kind": 1,
  "content": "Assigned this issue to <name>",
  "tags": [
    ["e", "<issue id>", "", "root"],
    ["a", "30617:<owner>:<repo>"],
    ["p", "<assignee>"],
    ["t", "assignment"],
    ["prior", "<id of the assignment event this follows>"]
  ]
}
```

Unassignment uses `t: unassignment`. One event names 1 to 50 people. `prior` is written only when
someone assigns or unassigns themselves.

This is Buzz's existing pattern for changing an issue: **a readable kind 1 comment plus tags that a
smarter client folds into state.** #7052 follows it, and a client that ignores the tags just sees a
comment.

How the current assignees are computed (`commands/issues.rs:143`; the old desktop matches):

1. Sort by `created_at`, then id.
2. The issue author and repository owner may assign anyone. Anyone else may only assign themselves.
   Other events are ignored.
3. Apply self-assignments without `prior`, then author and owner events, then self-assignments whose
   `prior` names the latest applied event for that person. A wrong `prior` is ignored.

The order in step 3 stops a volunteer from overriding the owner by post-dating an event.

### Editing and deleting

**Editing:** no format exists. Kind 1621 is not replaceable (`crates/buzz-core/src/kind.rs:933`), so
republishing makes a second issue.

**Deleting:** the CLI has no command, but the pieces exist. The relay accepts a NIP-09 deletion
(kind 5) with `["e", "<issue id>"]` from the issue's author, or from the human who owns the agent
that wrote it (`crates/buzz-relay/src/handlers/side_effects.rs:532`). That must be its only `e` or
`a` tag (`ingest.rs:3176`). The new app treats an issue
deleted by its own author as not found (*new app* `src/features/repos/destinations.ts:268`).

## Who is trusted for status

| Reader | Trusted signers | Latest wins by | Matches status to issue by |
|---|---|---|---|
| NIP-34 | issue author, maintainers | `created_at` | |
| New app | issue author, owner, announcement's `maintainers` | `created_at`, then lowest id | exactly one `e` tag marked `root`; any `a` tag must match the repo |
| Old desktop | issue author, owner | `created_at` | any `e` tag; fetched by `a` tag |
| #7052 | issue author, owner | `created_at`, then **highest** id | any `e` tag |

New app: `src/features/repos/destinations.ts:226`. Old desktop: `projectIssues.mjs:51`.

## Where Buzz disagrees with itself

- **Anyone can appear to close an issue** (block/buzz#8339). The CLI publishes a status signed by
  anyone and reports success. Readers ignore it unless the signer is trusted.
- **A status without an `a` tag was invisible in the old desktop,** which fetched by `a`. The CLI
  writes one whenever the repo flags are omitted. The new app fetches by `e`, so it sees them.
- **Maintainers** count for status in the new app, but not for assignment in the CLI or for anything
  in #7052. block/buzz#8648 fixes the CLI's assignment rule. Its desktop half changes deleted files.
- **Ties:** the new app prefers the lowest id, as NIP-01 does for replaceable events. #7052 prefers
  the highest. Two statuses in the same second could read differently.
- **Assignments and transitions show as ordinary comments** in the new app, which does not know them.

## Relay limits that constrain the schema

From `crates/buzz-relay/src/handlers/ingest.rs`, unless noted.

1. **Unknown kinds are refused** ("restricted: unknown event kind", line 759). The accepted list
   (line 643) has no 1111, 1985, 30301 or 30302. Of the kinds that could carry our data, it accepts
   1, 5, 7, 1621, 1630 to 1633, 30023 (long-form notes), 30078 and 30621 (Buzz project groupings),
   and in a channel 9 (chat), 45001 and 45003 (forum).
2. **Unknown tags are accepted** on kind 1621 and kind 1, as far as this reading found.
3. **`e` tags on issues and statuses affect who can see them**
   (`crates/buzz-db/src/store/git_visibility.rs`). The relay follows every `e` tag whose marker is
   absent, empty, `root` or `reply`. If a target is missing from that relay, or is not itself a
   NIP-34 event, the event is hidden. The chain may be at most 16 deep and 128 events in total. An `e`
   tag with another marker is not followed. Nor is a tag with another name, except that a `q` tag on
   a 1631 status is, whatever its marker.
4. **`a` tags on issues do too.** With two repositories, a reader must be able to see both.
5. **Only single-letter tags can be queried,** as in NIP-01. A tag such as `depends-on` cannot be
   asked for, so "what does this block?" means fetching every issue and inverting the links. #7052's
   description calls its `depends-on` tags "indexed"; the relay does not index them.
6. **`#t` is filtered after the page limit.** A query for `t: assignment` can come back short or
   empty while matches exist. `#e` and `#a` are applied before the limit
   (`crates/buzz-relay/src/handlers/req.rs:1478`), so query by those and filter the rest locally. The
   old desktop's comment saying `#a` is also applied late is out of date for Buzz at this commit, but
   not for older Buzz: at ef2aa1ae (2026-09-19), which geekinasuit's relay runs, `#a` is matched after
   the limit (roadmap R-9).
7. **Timestamps must be within 15 minutes of the relay's clock** (line 2810). Importing issues with
   their original dates is not possible through the normal path.
8. **A private repository's data is hidden in two ways.** NIP-34 kinds are hidden by the repository
   filter in `git_visibility.rs`, which lets every other kind through. Kinds that must name a channel
   in an `h` tag (`requires_h_channel_scope`, line 939), such as 9 (chat) and 45001 and 45003 (forum
   posts and comments), are readable only by that channel's readers. Kinds 1, 30023 and 30078 get
   neither protection: they cannot be tied to a channel (`is_global_only_kind`, line 849) and are not
   author-only.

## New app limits that constrain the schema

From *new app* `src/features/repos/destinations.ts`.

1. **An issue with 500 related events stops opening.** It counts every comment, status and deletion
   that `e`-tags the issue, then fails with "unavailable" (line 268). A design that writes a kind 1
   event for every drag on a board would break busy issues in Buzz. The count includes everyone's
   events, so anyone who can post to the relay can do this to an issue on purpose. With relay limit
   6, enough comments can also hide assignments and transitions from a client that asks by `#t`.
2. **The issue list stops at 100** (line 349). It sets a `truncated` flag, which the page does not
   show.
3. **Every kind 1 or 1111 event that `e`-tags the issue appears in its discussion.** An event that
   `e`-tags two issues appears in both. State changes therefore need text a person can read.

## What the new app's signer allows

The new app holds the user's key and its agents' keys. An agent it launches never sees a key (*new
app* `src/features/agent-harness/acp/process.ts:60`), but the app signs as that agent, so the agent is
the author of what it files. The CLI can be paired with the app instead of holding a key, and then
signs as the user (*new app* `src-tauri/src/credential_service/mod.rs`). Events that the CLI signs this way go through a policy that refuses any kind not on its list,
with no prompt to approve one (*new app* `src-tauri/src/credential_service/policy.rs`).

The policy does not cover the app's own MCP tools, which agents also get. Some of those publish kind
5 (*new app* `src/buzz-mcp/tools.ts:941`), but none was found that deletes an issue or publishes
kind 1. Which kinds a plugin may publish was not checked.

| Kinds | Result |
|---|---|
| 1621, 1630 to 1633, 9, 45001, 45003, 30023, 30078 | signed |
| 1 (comments, assignments, #7052 transitions) | refused |
| 5 (deleting), 30621 | refused |

A program that holds its own key is not affected. Whether waggleboard signs through Buzz or holds a
key is a question for #4, and it decides which kinds #3 can use.

## block/buzz#7052

Open and based on an older `main`. It changes only the CLI and SDK, so the desktop removal does not
affect it.

**Dependencies** are tags on the issue, one per dependency:

```json
["depends-on", "<issue id>"]
```

- Set only at creation, because kind 1621 cannot change.
- Released only while the latest trusted status is 1631 (resolved). **Closing a dependency as 1632
  leaves its dependents blocked** until someone trusted marks it resolved.
- A dependency must be in the same repository.

**Transitions** are kind 1 events, following the assignment pattern:

```json
{
  "kind": 1,
  "content": "<required reason>",
  "tags": [
    ["e", "<issue id>", "", "root"],
    ["a", "30617:<owner>:<repo>"],
    ["t", "task-transition"],
    ["from", "implementation"],
    ["to", "quality-gate"],
    ["prior", "<previous transition id>"],
    ["gate", "tests"]
  ]
}
```

- State names are 1 to 64 lowercase letters, digits and hyphens. There is no fixed list.
- The issue must have the label `graph`. Since labels cannot change, **an existing issue can never
  be opted in.**
- Trusted signers: author, owner, and current assignees. Removing an assignee also discards
  their earlier transitions, and every later one by anyone, because the chain (next item) breaks.
- Each event must name the previous one in `prior` and start from its `to` state, or it is ignored.
  If two people act at once, the earlier event wins and the other is dropped.
- It does not touch 1630 to 1633. An issue can be in state `done` and still be Open in Buzz.
- The command reads at most 1000 of the repository's issues. In a larger repository, older ones fail
  as not found.

There is no parent/child, ordering, edit, or way to add or remove a dependency later.

## What upstream has asked for

| Issue | Asks for | Suggested shape |
|---|---|---|
| block/buzz#2990 | Editing | Revision events, like PR updates (kind 1619) |
| block/buzz#7491 | Editing; comments in CLI output | A replaceable kind, or a revision event |
| block/buzz#6725 | Deleting | Kind 5 from the author |
| block/buzz#3728 | Parent/child, blocked-by, real In Progress | Asks maintainers; unanswered in its text |
| block/buzz#2934 | A board | Columns are the four statuses |

## Consequences for #3

Input to the schema, not decisions:

- Buzz's "readable kind 1 event plus tags" pattern passes the relay and degrades to a comment, but
  it is not a safe default. Buzz's signer refuses it, it may be readable outside a private
  repository, comment spam can hide it, and it adds discussion noise and counts toward the 500-event
  ceiling. Kinds 30023 and 30078 get past the signer but have the same privacy gap. Two options were
  found that avoid both problems:
  - Extra tags on 1621 and 1630 to 1633. But an issue's tags are fixed at creation, so changes after
    that must travel in status events.
  - Channel kinds, such as 9, posted in the repository's own channel. These can be posted any time and
    do not count toward the 500-event ceiling. But they need a channel, appear there as chat or forum
    posts, and cannot reply to the issue with an `e` tag, because the relay requires the parent to be
    in the same channel (`ingest.rs:1214`).
- Relationships need a form that can change after creation, so `depends-on` at creation is not
  enough. Adding and removing links as events, while still reading #7052's tags, would cover both.
- Frequent changes, such as board order, should not `e`-tag the issue.
- Parent and blocked-by links must avoid unmarked, `root` and `reply` `e` tags on 1621 and 1630 to
  1633, and `q` tags on 1631.
- A workflow state should also publish the matching 1630 to 1633 status, so Buzz shows something
  true.
- Trust should include maintainers, matching NIP-34 and the new app.

Two further questions go to the plan in #4:

- **What "visible in Buzz" means now.** The app is read-only for issues, so waggleboard would be the
  main way to edit them, rather than an addition to Buzz's own panel.
- **Plugins.** The new app has a plugin system that can add whole pages. A waggleboard plugin is a
  possible UI. The API is an unstable preview, and plugins run unsandboxed (*new app*
  `docs/plugins.md`).

## Not established

- None of the relay or signer behaviour was tested live. Relay limits 1 and 3, and the signer, matter
  most.
- Whether Buzz's mobile app will show issues. Its code (block/buzz-mobile) names none of these kinds today.
- Whether kinds 30023, 30078 or 30621 could carry board order. The relay accepts them, and 30621 allows
  unknown tags, but its `a` tags must name repositories and Buzz's signer refuses it. The rules for the other two were not read.
- Whether Buzz plans to bring issue editing to the new app.
- Whether data about a private repository leaks (relay limit 8). The code suggests that comments,
  assignments and #7052 transitions (kind 1) do, as would anything we put in 30023 or 30078, and that
  channel kinds do not. Test this before putting state in any of them.
