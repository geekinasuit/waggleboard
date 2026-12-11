# Event schema for waggleboard's additions

Plan for [#3](https://github.com/geekinasuit/waggleboard/issues/3), 2026-12-10. Proposed; the operator
decides. Evidence is in the two research reports: [Buzz](../research/2026-12-09-buzz-issue-events.md)
and [other clients](../research/2026-12-09-nip34-client-survey.md).

## Summary

1. **A workflow state is a normal status event** (kinds 1630 to 1633) with an extra tag. "In review" is
   an Open status that says more. Any client sees the correct open or closed status.
2. **Links and edits are revision events,** kind 1619. NIP-34 defines that kind as an update to a
   pull request; block/buzz#2990 suggests the same approach for editing issues. Buzz accepts and
   signs it, hides it with a private repository, and does not mistake it for a status.
3. **Links and edits do not show outside waggleboard.** Buzz's relay refuses the events other clients
   use for edits, and only one other client has links.
4. **Manual board order waits** for a live test. Until then, every board sorts by a fixed rule.
5. **Nothing has been tested on a live relay.** The tests under "Before writing" come first. A read-only
   board needs none of this.

## Decisions for the operator

**A. Where do the additions live?** Recommended: on the Buzz relay.

| Option | For | Against |
|---|---|---|
| Buzz relay (recommended) | one relay; needs no change to Buzz; respects private repositories | only waggleboard understands the additions |
| A second relay, with other clients' kinds | ngit and gitworkshop could show edited titles and labels | another service; must copy Buzz's private-repository rules; issues must be there too |
| Ask Buzz to accept 1111, 1985 and 1624 | the cleanest format for edits | waits on upstream; covers no links, states or boards |

The third can be pursued alongside the first. It needs your approval of the exact request.

**B. Which events carry links and edits?** Recommended: kind 1619.

| Option | For | Against |
|---|---|---|
| Kind 1619 (recommended) | cannot change an issue's status anywhere | borrows a kind meant for pull requests and leaves out tags NIP-34 gives it, so Buzz could start refusing it |
| Status events | used as intended, so unlikely to be refused | each must repeat the current status, so an edit that crosses with a close reopens the issue in Buzz and other clients |
| Messages in the repository's channel | ordinary Buzz data | each change appears as a chat or forum post; needs a channel |

If Buzz starts refusing 1619, status events are the fallback.

**C. Does closing a blocker as "won't do" (1632) unblock what waits on it?** Recommended: yes.
block/buzz#7052 says no, which leaves dependents stuck. The cost is that its CLI and waggleboard will
sometimes disagree about whether an issue is blocked.

**Not needed yet: who signs.** Whether waggleboard signs through Buzz or holds a key is #4's decision.
These events work either way. Only comments (kind 1) and deletion (kind 5) depend on it, because
Buzz's signer refuses both.

## Event shapes

A state change:

```json
{
  "kind": 1630,
  "content": "Ready for review",
  "tags": [
    ["e", "<issue id>", "", "root"],
    ["a", "30617:<owner>:<repo>"],
    ["p", "<owner>"], ["p", "<issue author>"],
    ["wb", "state", "in-review"]
  ]
}
```

A revision:

```json
{
  "kind": 1619,
  "content": "",
  "tags": [
    ["E", "<issue id>"],
    ["a", "30617:<owner>:<repo>"],
    ["wb", "title", "New title"],
    ["wb", "blocked-by", "add", "<other issue id>"]
  ]
}
```

| Field | Tag | On | Kept as |
|---|---|---|---|
| State | `["wb", "state", "<state>"]` | status | part of the status |
| Parent | `["wb", "parent", "set", "<issue id>"]` or `["wb", "parent", "clear"]` | revision, or the issue itself | newest wins |
| Blocked by | `["wb", "blocked-by", "add" or "remove", "<issue id>"]` | revision | newest wins, per blocker |
| Label | `["wb", "label", "add" or "remove", "<label>"]` | revision | newest wins, per label |
| Title | `["wb", "title", "<title>"]` | revision | newest wins |
| Body | `["wb", "body"]`; the event's content is the whole new body | revision | newest wins |

Rules for writers:

1. **A state change has one `e` tag,** marked `root`, and one `a` tag naming the issue's repository. The
   new Buzz app ignores a status with a second root or another repository.
2. **A state change names no other issue.** ngit applies a status to any issue whose id is the second
   element of any tag.
3. **A revision has no `c`, `clone`, `p`, `P` or lower-case `e` tag.** Without the first two it is not a
   valid pull request update, so other clients skip it. Without the rest it should notify nobody.
4. **A state change has the `p` tags Buzz writes:** the owner, plus the issue's author, as NIP-34 shows.
5. **Date each event now, or one second after the newest trusted event it replaces,** whichever is
   later. Events from untrusted people do not count.

An issue can name several repositories; ngit writes one `a` tag per maintainer. Waggleboard always reads
an issue as part of the one repository being viewed, as the new Buzz app does. In this plan "the
issue's repository", its owner and its maintainers mean that one.

Rules for readers:

1. **Fetch statuses by `e` and revisions by `a`.** Buzz's CLI can write a status with no `a`. The relay
   applies an `E` filter only after its page limit, so asking by `E` can miss revisions.
2. **A status belongs to an issue** if it has exactly one `e` tag marked `root`, naming the issue, and no
   `a` tag naming another repository. This is the new Buzz app's rule.
3. **A revision belongs to an issue** if it has exactly one `E` tag, naming the issue, and exactly one
   `a` tag, naming the issue's repository.
4. **Ignore a `wb` tag that cannot be parsed or is on the wrong kind,** and keep the rest of the event. If
   one event sets the same thing twice, the last tag wins.

## Who may change what

The issue's author, the repository's owner, and the maintainers listed in its announcement may
change anything. Everyone else's status events and revisions are ignored. This matches NIP-34 and the
new Buzz app.

Assignees get no extra rights, unlike in #7052. A workflow state is a status, and Buzz ignores an
assignee's status, so the two would disagree.

Conflicts: the newest `created_at` wins, and in a tie the lowest id, as in the new Buzz app. So:

- **Two people changing an issue at once** can undo each other, as they can in Buzz. Waggleboard fetches
  the issue's events immediately before publishing, and asks first if what is being changed has
  changed. A replaced title or body stays in the history.
- **A trusted person with a fast clock** can date an event up to 15 minutes ahead, the relay's limit.
  Until that time passes, anything another tool publishes loses to it, and still does afterwards.
  Waggleboard flags such an event.

## Workflow states

| State | Published as | New Buzz app shows |
|---|---|---|
| `triage` | 1633 | Draft |
| `todo` | 1630 | Open |
| `in-progress` | 1630 | Open |
| `in-review` | 1630 | Open |
| `done` | 1631 | Done |
| `cancelled` | 1632 | Closed |

The list is fixed for now. "Blocked" is not a state; it is computed from links.

To find an issue's state, take the newest trusted status. If it has a `state` tag that matches its
kind, that is the state. Otherwise the kind decides, with Open meaning `todo`. With no status at all,
an issue created with the label `draft` (in any case) is `triage`, as in the new Buzz app, and any other is `todo`. Later
label changes do not affect this.

So closing an issue from Buzz's CLI moves its card to `cancelled`, and reopening it moves the card to
`todo`, with no special handling.

## Relationships

Both issues must be in the same repository, as in #7052. Links across repositories could reveal
private issues, and whether an issue is ready would depend on who is looking. Readers ignore a link to
an issue that is not in the repository being viewed.

A link is stored on the child or the blocked issue only. The other direction is found by loading the
repository's revisions and inverting the links, since the relay cannot search these tags.

- **At creation:** `["depends-on", "<issue id>"]`, as in #7052, and
  `["wb", "parent", "set", "<issue id>"]`, both as tags on the kind 1621 issue. Never an `e` tag: an
  unresolvable one hides the issue.
- **Later:** revisions. A `blocked-by remove` also cancels a `depends-on` from creation.
- **Ready to start:** in `todo`, and every blocker is `done` or `cancelled` (decision C). A blocker that
  cannot be found, for example because it was deleted, does not block and is shown as missing.
- **Cycles:** writers refuse to create one. If one appears, every issue in a parent cycle is shown
  with no parent. A blocking cycle is only flagged; the rule above still decides what is ready.

## Edits and deletion

**Edits** are revisions with a `title`, `body` or `label` tag. The original stays in the issue and in
other clients, which is the main weakness of this option. Waggleboard shows "edited", with the
original available.

**Deleting:** publish a kind 5 with the issue as its only `e` tag and no `a`. Only the author, or the
human who owns the agent that wrote it, can do this. First set `cancelled`, so clients that miss
deletions show it closed. An agent's owner who is not otherwise trusted on the issue cannot, so those
clients keep showing it open. Where deleting is not possible, as through Buzz's signer, the choice is
to cancel.

## Board order

Cards in a column sort oldest first by creation date, then by id. Nothing is published.

Manual order must not use status events or revisions. The new Buzz app stops opening an issue at 500
related events, and both count. Dragging cards would use those up.

The proposal for manual order, to be built only if test 6 passes, is one kind 30078 event per person
per repository:

```json
{
  "kind": 30078,
  "content": "{\"<issue id>\": [\"m\", 1765432100]}",
  "tags": [
    ["d", "waggleboard:order:30617:<owner>:<repo>"],
    ["a", "30617:<owner>:<repo>"]
  ]
}
```

- **Shape:** for each card, its rank and when it was set. Ranks sort as text, so a card moved between
  `m` and `n` gets something in between. Unranked cards follow, in the fixed sort.
- **Who:** the repository's owner and maintainers. An issue's author may not order the whole board.
- **Conflicts:** per card, the newest time wins, and in a tie the lowest rank. A time later than its
  event's `created_at` counts as `created_at`, and is corrected to that when next saved. A move is
  timed at least a second after the time it replaces. Equal ranks fall back to the fixed sort.
- **Degrades:** no other client reads it.
- **Public repositories only,** because outsiders could read it. Private ones keep the fixed sort.

The main doubt is that Buzz uses this kind for its own read markers.

## How each addition degrades

"Buzz Desktop" in the ticket was deleted upstream on 2026-12-08. The new Buzz app takes its place here.

| Addition | New Buzz app | Old desktop | ngit | gitworkshop |
|---|---|---|---|---|
| State | nearest status | nearest status, unless a maintainer set it | nearest status | nearest status |
| Parent, blocked-by | not shown | not shown | not shown | not shown |
| Title, body, labels | original shown | original shown | original shown | original shown |
| Deletion by the author | not found | not established | closed | deleted |
| Board order | not shown | not shown | not shown | not shown |

- ngit and gitworkshop see any of this only if they read the Buzz relay, which was not established.
- `ngit issue list` shows only Open issues by default, so it leaves out `triage`.
- BudaBit ignores an author marking their own issue done unless they are also a maintainer.
- Revisions count as activity in the old desktop's project summary. ngit does not fetch them for
  issues. gitworkshop fetches this kind alongside comments, and what it would display was not checked.

## Compatibility with block/buzz#7052

| #7052 | waggleboard |
|---|---|
| `depends-on` tags | read and written at creation, in the same form |
| Adding or removing a dependency later | added here; #7052 does not see it |
| Released only by 1631 | released by 1631 or 1632 (decision C) |
| Transitions (kind 1) | shown as history, not used as state; never written |
| `graph` label | preserved, with no meaning here |
| Ties go to the highest id | lowest id |
| Trusts author and owner; assignees for transitions | author, owner and maintainers |

Transitions are not written because Buzz's signer refuses kind 1, they appear readable outside a
private repository, and they leave the issue Open in every client even when `done`. They are not read
as state for the last reason: an issue would be in two states at once.

## Before writing

Test on a relay the operator approves, using a throwaway repository. A failure of 1, 2 or 3 reopens
decisions A and B, and a failure of 4 reopens B.

1. The relay accepts both event shapes, and an issue created with links, and returns them unchanged.
2. A non-member cannot read either on a private repository.
3. Buzz's signer signs both.
4. The new Buzz app shows the right status, and revisions do not change or break the issue's page.
5. Fetching revisions by `a` returns all of them, across more than one page.
6. Kind 30078 accepts waggleboard's data without disturbing Buzz's read markers.

A credential limited to certain channels cannot publish either event, so agents that hold one cannot
use waggleboard.

## Not covered

- Comments and assignment, which stay as Buzz writes them. Both are kind 1, so they depend on who signs.
- Configurable states, priorities, due dates and milestones.
