# Survey: what NIP-34 clients do about issue edits, links, states and boards

Research for [#1](https://github.com/geekinasuit/waggleboard/issues/1), 2026-12-09. Feeds the event
schema (#3). Buzz itself is covered by the report for
[#2](https://github.com/geekinasuit/waggleboard/issues/2).

## Summary

1. **Outside Buzz, editing has a working convention, though no NIP.** Titles and labels change with
   kind 1985 events; bodies get a kind 1624 event. ngit, gitworkshop and Headway all do this. The
   newest title wins everywhere; for labels they differ on whether a newer event adds or replaces.
   Headway sees only issues on its own boards, though, not ordinary repository issues.
2. **Buzz's relay refuses those kinds.** It accepts neither 1985, 1624 nor 1111 (comments). So no
   single format can both be stored on a Buzz relay and change an issue's title or labels in ngit or
   gitworkshop. This is the main question for #3.
3. **Only one client links issues to each other.** Headway has parent/child and blocked-by. No NIP
   or draft covers them, as far as this search found.
4. **Headway's kind numbers collide with Buzz's.** 30620, 30621 and 30622 mean other things there.
   The design is worth copying; the numbers are not.
5. **Boards have two incompatible designs,** a draft NIP (30301 and 30302) and Headway's. Buzz's
   relay refuses the draft's kinds too.
6. **Extra data mostly degrades cleanly,** because clients ignore kinds and tags they do not know.
   The exceptions are listed under "Traps".

## What was read

| Client | What it is | Commit | Evidence |
|---|---|---|---|
| ngit (DanConwayDev/ngit-cli) | command line | `288b2a0a82a41bd2c10ffedfda0288ea4ee6feca` (v3.3.0) | code |
| gitworkshop.dev | web | `dc36db64f6a2cca29d109829eabaf0a49d4bf4da` (v3.1.0) | code, but **old** |
| Headway (damus-io/notedeck, `crates/headway`) | issue board app | `34ae46d8f46612c2a11fec7817e848d357bb9d80` | code |
| gittr (arbadacarbaYK/gittr) | web | `2851e7e761ae921ca3a1c05ea35877084f0f82b2` | kanban code; docs for the rest |
| BudaBit (Pleb5/flotilla-budabit) | web | `e613990da5cc967039eba2cdb2f89204a2eac941` | its `nostr-git-core` library only |
| nak (fiatjaf/nak) | command line | master, 2026-12-09 | a page summary; weakest |
| NIPs | specs | `7b2b4633a305db26e8356bb5454a6c190ad6083e` | text |

Nothing was run and no relay was queried. An agent did the survey. The claims the summary and the
"Consequences" section rest on were then checked against source, except where marked [unchecked].

The gitworkshop clone is out of date: the project now lives on a nostr git server, the site reports
v4.5.1, and the GitHub mirror lags. Everything below about gitworkshop is from the old clone.

### Where to look in each client

| Client | Issues | Statuses | Edits and labels | Who may edit; ties |
|---|---|---|---|---|
| ngit | `src/bin/ngit/sub_commands/issue_create.rs:123` | `src/bin/ngit/sub_commands/issue_status.rs:133`, `src/lib/git_events.rs:1346` | `src/bin/ngit/sub_commands/set_subject.rs:122`; `src/lib/git_events.rs:1112` (labels), `:1216` (title), `:1319` (body) | same functions; `src/lib/event_ordering.rs:22` |
| gitworkshop | `src/factories/IssueFactory.ts` | `src/factories/StatusChangeFactory.ts`, `src/lib/nip34.ts:1075` | `src/factories/IssueLabelFactory.ts`, `IssueSubjectRenameFactory.ts`, `CoverNoteFactory.ts` | `src/lib/nip34.ts:1118`, `:1424`, `:1699` (body); `:1418` |
| Headway | `crates/headway/src/event/build.rs` | none found | `crates/headway/src/event/reduce.rs:777` | `crates/headway/src/event/load.rs:269`, `reduce.rs:189`, `:575` (links); `:1258` |
| gittr | `docs/NIPS_AND_EVENT_KINDS.md` | same | same; kanban in `ui/src/lib/projects/kanban-nip.ts` | not established |
| BudaBit | `packages/nostr-git-core/src/events/nip34/issues.ts` | `status-resolver.ts`, beside it | `packages/nostr-git-core/src/events/nip32/nip32.ts` | `status-resolver.ts` |

## Client by capability

| | ngit | gitworkshop | Headway | gittr | BudaBit library |
|---|---|---|---|---|---|
| Issue belongs to | repo (`30617`) | repo | **a board (`30619`)** | repo | repo |
| Close / reopen | 1630–1633 | 1630–1633 | none found | 1630–1633 | 1630–1633 |
| Comments | 1111 | 1111, reads older kinds | 1111 | 1111 | 1111 |
| Edit title | 1985 `#subject` | 1985 `#subject` | 1985 `#subject` | 1985; namespace not stated | not established |
| Add label | 1985 `#t`, adds | 1985 `#t`, adds | 1985 `#t`, **replaces** | 1985 | 1985 `#t`, adds |
| Remove label | delete own 1985 | delete own 1985 | publish a new set | not established | `del` marker |
| Edit body | 1624, **replaces** in the default view | 1624, **pinned above** the original | 1624, **replaces** | 1624, off by default | 1624 |
| Delete issue | none | kind 5 by author | a "deleted" column | not established | not established |
| Parent/child | none | none | **30621** | none | not established |
| Blocked-by | none | none | **30624** | none | not established |
| More states | none | "deleted" | board columns | board columns | not established |
| Board and order | none | none | 30619, 30620, 30622 | 30301, 30302 | not established |

nak creates, closes and replies to issues, and has none of the rest. n34 (codeberg.org/awiteb/n34) is
similar. Kanbanstr (vivganes/kanbanstr) is the draft kanban NIP's own client. [unchecked]

### Who is trusted, and what wins a tie

| | Status trusted from | Same-second tie |
|---|---|---|
| NIP-34 | issue author, maintainers | unspecified |
| ngit | author, confirmed maintainers and moderators | lower id |
| gitworkshop | author, maintainers | whichever it saw first |
| BudaBit | owner, maintainers; **author for anything but 1631** | higher id |
| Headway | no statuses found | edits and links: higher author key |
| nak [unchecked] | repo owner only | none |

Titles, labels and bodies may be edited by the issue's author or a maintainer in ngit and
gitworkshop, and by a confirmed moderator in ngit. For titles, gitworkshop's tie goes to the higher
id, unlike its statuses.

**Headway reads only issues on its own boards.** It drops any issue without a `30619` `a` tag
(`crates/headway/src/event/parse.rs:450`), so it never shows an ordinary repository issue.

**Headway depends on the board.** Its boards are normally encrypted, and anyone holding the team's
key may change anything. On an encrypted board it also reads plaintext events, but only the board
owner's. An older, unencrypted board reads only its owner's events, plus comments (1111) from anyone.
So Headway ignores a plaintext 1985, 1624 or link event from anyone but the board's owner.

## Event shapes

### Issues, statuses and comments

Tags each client writes, beyond the content:

| | Issue (1621) | Status (1630–1633) |
|---|---|---|
| ngit | `a` per maintainer (with relay), `subject`, `t` per label, `alt`, `p` per maintainer | `["e", <issue>, <relay>, "root"]`, `alt`, `p`…, `a`…, `["r", <root commit>]` |
| gitworkshop | one `a`, `p` (owner), `subject`, `t`, `alt` | `["e", <issue>, "", "root"]`, `a`…, `alt`, `p`… |
| Headway | `["a", "30619:…"]`, `subject` | none found |
| gittr (docs) | always `a`, `r`, `p`, `subject` | `e` marked "root", `p` (owner, author); optional `a`, `r`, `k` |

Which issue a status belongs to is also read differently. gitworkshop takes the root `e` tag; ngit
takes any tag holding the id; BudaBit takes any `e` tag, or any `a` tag the issue also has.

A comment, from ngit (`src/bin/ngit/sub_commands/comment.rs:62`). Capitals name the issue; lower case
names what is being replied to:

```json
{
  "kind": 1111,
  "tags": [
    ["E", "<issue>", "<relay>", "<issue author>"], ["K", "1621"], ["P", "<issue author>", "<relay>"],
    ["e", "<parent>", "<relay>", "<parent author>"], ["k", "<parent kind>"], ["p", "<parent author>"]
  ]
}
```

### Edits (kinds 1985 and 1624)

Title, from ngit (`src/bin/ngit/sub_commands/set_subject.rs:122`):

```json
{
  "kind": 1985,
  "content": "",
  "tags": [
    ["L", "#subject"],
    ["l", "<new title>", "#subject"],
    ["e", "<issue id>", "<relay>"],
    ["p", "<issue author>"]
  ]
}
```

Labels use `["L", "#t"]` and one `["l", "<label>", "#t"]` per label. A body is kind 1624, with the
text as content and the same `e` and `p`.

How readers combine several:

- **The newest title wins** in ngit, gitworkshop and Headway. Use separate events for titles and
  labels: Headway misreads a 1985 that holds both.
- **ngit and gitworkshop add labels together** (`ngit src/lib/git_events.rs:1094`). Nobody can remove
  a label in the issue itself, or one someone else added.
- **Headway takes the newest as the complete set.**
- **A 1624 stands in for the body in ngit and Headway.** ngit's default text view shows it instead of
  the original (`src/bin/ngit/sub_commands/issue_list.rs:474`); its JSON output has both. gitworkshop
  pins it above the original, which stays (`src/pages/IssuePage.tsx:303`). So a 1624 must hold the
  whole body, never a fragment or a note about it.

So publishing the complete label set each time suits all three when adding, where Headway reads the
event at all (see above). Removing needs a new set, plus deletion (kind 5) of your own older label
events, and still cannot remove everything.

### Links (Headway only)

Headway is the only implementation, and normally wraps these in encrypted envelopes (kind 1081), so
public examples are few.

`crates/headway/src/event/build.rs`:

```json
{ "kind": 30621, "tags": [["d", "<child>"], ["e", "<child>"], ["parent", "<parent>"]] }
{ "kind": 30624, "tags": [["d", "<blocked>"], ["e", "<blocked>"], ["blocked-by", "<blocker>"]] }
```

- Each is addressable: publishing again with the same `d` replaces it. With no `parent` tag, the
  child is detached. With no `blocked-by` tags, the issue is unblocked.
- `blocked-by` events hold the whole set.
- The other issue goes in a named tag, not `e`, so other clients do not mistake the event for
  something about that issue. The cost is that relays cannot search named tags, so "what does this
  block?" means loading everything.
- Addressable events are replaced per author. Two trusted people each have their own copy, and the
  reader takes the newest.

Headway also has 30625 for "related", and 1985 namespaces `#priority`, `#due` and `#estimate`.

### Boards

**Draft NIP-100**, [nostr-protocol/nips#1665](https://github.com/nostr-protocol/nips/pull/1665),
implemented by Kanbanstr and gittr:

```json
{ "kind": 30301, "tags": [["d", "<board>"], ["title", "…"], ["col", "<id>", "<name>", "<order>"], ["p", "<maintainer>"]] }
{ "kind": 30302, "tags": [["d", "<card>"], ["a", "30301:<owner>:<board>"], ["s", "<column>"], ["rank", "10"], ["k", "1621"], ["e", "<issue id>"]] }
```

The `k` and `e` make a "tracker" card that follows an existing issue. The draft says such a card
takes its column from the tracked event's own `s` tag if it has one. The PR has been open since
January 2025, with objections. [unchecked]

gittr adds an `a` tag naming the repository, and moves a card to done when its issue is resolved or
closed.

**Headway:**

```json
{ "kind": 30619, "tags": [["d", "<board>"], ["title", "…"], ["col", "<id>", "<name>", "terminal"]] }
{ "kind": 30620, "tags": [["d", "<board>:<issue>"], ["a", "30619:<owner>:<board>"], ["e", "<issue>"], ["col", "<id>"], ["rank", "m"]] }
{ "kind": 30622, "tags": [["d", "<container>:<issue>"], ["e", "<issue>"], ["rank", "m"]] }
```

30622 is a second ordering, separate from the position in a column. Its container is a board or a
parent issue, so it can order a parent's children.

`rank` is fractional text: a card moved between `m` and `n` gets something in between, so one move
writes one event. `terminal` marks a done column. Moving a card does not close the issue for any
other client.

## Specs and drafts

| Spec | Status | Covers |
|---|---|---|
| NIP-34 | merged | issues, four statuses. Nothing on editing, deleting, links, boards or ties |
| NIP-22 | merged | comments, kind 1111 |
| NIP-32 | merged | labels, kind 1985. Does not mention using them to edit titles |
| NIP-09 | merged | deletion, kind 5, own events only |
| [#1665](https://github.com/nostr-protocol/nips/pull/1665) | open | kanban, 30301 and 30302 |
| [#1804](https://github.com/nostr-protocol/nips/pull/1804) | open | kanban, 37733 and 37734, order kept in the board event [unchecked] |
| [#1767](https://github.com/nostr-protocol/nips/pull/1767) | open | tasks, 35000–35002 and 1500–1502; adds a workflow state to any event [unchecked] |
| [#2068](https://github.com/nostr-protocol/nips/pull/2068) | open | assignee and priority as 1985 labels [unchecked] |
| [#2324](https://github.com/nostr-protocol/nips/pull/2324) | open | maintainer and moderator roles [unchecked] |

No draft was found for issue links or body edits. The search was partial, so this is likely but not
certain.

## Traps

Things that would misbehave in existing clients:

1. **ngit applies a status to any issue whose id is in any tag of it,** whatever the tag's name
   (`src/lib/git_events.rs:1346`). A status must not mention a second issue.
2. **ngit applies a 1985 or 1624 to every issue it `e`-tags.** gitworkshop does so for a 1624, but
   takes only the root `e` tag for a 1985. One issue per event.
3. **gitworkshop treats an author's kind 5 with the issue as its root `e` tag as deleting the issue**
   (`src/lib/nip34.ts:1398`). Never add the issue to a kind 5 that deletes something else.
4. **Deleting an issue may not reach ngit.** It asks for deletions by repository, not by issue
   (`src/lib/client.rs:4625`). Closing it as well (1632) covers that.
5. **BudaBit's `del` label marker reads as "add" in ngit and gitworkshop,** which ignore the fourth
   element. Do not write it.
6. **Two events in the same second resolve differently in different clients.** Make each replacement
   strictly later than what it replaces.
7. **An issue without a `30617` `a` tag is not found** by clients that list a repository's issues.
   Headway's are affected.
8. **An author marking their own issue resolved is ignored by BudaBit.** A maintainer's is not.
9. **BudaBit's library matches a status to any issue sharing an `a` tag with it** (`issues.ts`,
   `statusMatchesRoot`). Handed a whole repository's statuses, it would apply one to every issue.
   Whether the app filters them first was not checked.

## What Buzz's relay would accept

Checked against block/buzz `a40d5ead7161ef0595ae45da05540b8455103597`: its accepted-kind list
(`crates/buzz-relay/src/handlers/ingest.rs:643`) and kind names (`crates/buzz-core/src/kind.rs`).

| Convention | Kind | Buzz relay |
|---|---|---|
| Issue, status, deletion | 1621, 1630–1633, 5 | accepted |
| Comment | 1111 | refused |
| Label and title edit | 1985 | refused |
| Body edit | 1624 | refused |
| Draft NIP board and card | 30301, 30302 | refused |
| Headway board | 30619 | refused |
| Headway placement | 30620 | **already Buzz's workflow definition** |
| Headway parent | 30621 | **already Buzz's project grouping** |
| Headway work order | 30622 | **already Buzz's DM visibility; refused from clients** |
| Headway blocked-by, related | 30624, 30625 | refused |

## Consequences for #3

Input to the schema, not decisions.

The choice to make first is **where each addition is stored**:

1. **On the Buzz relay, as tags on kinds it accepts.** Stays in one place, where Buzz can fetch it.
   No other NIP-34 client would understand it.
2. **On another relay, in the conventions above.** ngit reads the relays in the repository's
   announcement (`src/lib/client.rs:3994`), so it finds these events only if that relay is listed
   there; the issue itself probably has to be on it too. How gitworkshop chooses relays was not
   established. Buzz does not see the additions, and our readers must use both relays.
3. **Ask Buzz to accept 1111, 1985 and 1624.** These are the standard or common kinds, so it is a
   reasonable request, but it depends on upstream and needs the operator's approval to post. It
   covers comments, titles, labels and bodies, but not links or boards.

Closing and reopening use 1630–1633 under all three, with high confidence. The rest differs:

**Under option 1, no existing convention fits.** Buzz's relay refuses the kinds they all use, so #3
would have to design tags on accepted kinds. The conventions still show what data is needed.

**Under options 2 and 3:**

| Need | Closest convention | Available under | Confidence |
|---|---|---|---|
| Edit title | 1985 `#subject` | 2, 3 | high; ngit and gitworkshop agree, as does Headway where it reads the event |
| Change labels | 1985 `#t`, always the complete set | 2, 3 | high for adding, medium for removing |
| Comment | 1111 | 2, 3 | high, except that Buzz itself uses kind 1 |
| Edit body | 1624 holding the full new body | 2, 3 | medium; replaces the body in some clients, sits above it in others |
| Parent, blocked-by | Headway's shape, with other kind numbers | 2 | medium; one implementation |
| Board order | one event per card with a fractional rank | 2 | medium; for interop, the draft NIP instead |
| Workflow state | a board column, or the draft NIP's `s` tag | 2 | low; nothing common |

Under any option, a workflow state should also publish the nearest of 1630–1633, since few other
clients read anything else.

## Not established

- gitworkshop's current code, beyond the parts listed.
- gittr's trust rules, and what BudaBit's app does as opposed to its library.
- Whether Headway publishes statuses outside the code read.
- Whether anyone uses Headway's links or the draft kanban kinds beyond their authors.
