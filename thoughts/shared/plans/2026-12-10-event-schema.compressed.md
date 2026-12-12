<!--COMPRESSED v1; source:2026-12-10-event-schema.md-->
§META
date:2026-12-10 ticket:#3(geekinasuit/waggleboard) status:proposed(operator decides)
evidence: thoughts/shared/research/2026-12-09-buzz-issue-events + 2026-12-09-nip34-client-survey

§ABBREV
rev=revision event(kind 1619 carrying `wb` tags) newapp=block/buzz-app 7052=block/buzz#7052

§GOAL
schema for what waggleboard adds to NIP-34 issues: relationships, edits+deletion, workflow states, board order

§APPROACH
state=normal status event(1630–1633)+extra tag(in-review=Open status that says more)→any client sees correct open/closed
links+edits=rev, kind 1619(NIP-34: PR update; block/buzz#2990 suggests same approach for editing issues): Buzz accepts+signs it, hides it w/ a private repo, doesn't mistake it for a status
links+edits NOT visible outside waggleboard(relay refuses others' edit kinds; only one other client has links)
manual board order waits for live test; fixed sort until then
NOTHING live-tested; §TESTS first; read-only board needs none of this

§DECISIONS(operator)
A where additions live; rec=Buzz relay
| Option | For | Against |
|---|---|---|
| Buzz relay(rec) | one relay; needs no change to Buzz; respects private repos | only waggleboard understands additions |
| second relay, others' kinds | ngit+gitworkshop could show edited titles/labels | another service; must copy Buzz's private-repo rules; issues must be there too |
| ask Buzz to accept 1111,1985,1624 | cleanest for edits | waits on upstream; no links/states/boards |
third can run alongside first; needs operator approval of exact request
B which events carry links+edits; rec=1619
| Option | For | Against |
|---|---|---|
| 1619(rec) | can't change an issue's status anywhere | borrows a PR kind + omits tags NIP-34 gives it→Buzz could start refusing it |
| status events | used as intended→unlikely refused | each must repeat current status→edit crossing w/ a close reopens the issue in Buzz+others |
| messages in repo's channel | ordinary Buzz data | each change shows as chat/forum post; needs a channel |
Buzz starts refusing 1619→fallback=status events
C does closing a blocker as 1632 unblock dependents? rec=yes(7052=no→stuck dependents); cost: its CLI + waggleboard sometimes disagree on blocked
NOT needed yet: who signs(Buzz vs own key)=#4; these events work either way; only comments(kind 1)+deletion(kind 5) depend on it(Buzz signer refuses both)

§EVENT
state change:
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
revision:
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
| State | `["wb","state","<state>"]` | status | part of the status |
| Parent | `["wb","parent","set","<issue id>"]` or `["wb","parent","clear"]` | rev, or the issue itself | newest wins |
| Blocked by | `["wb","blocked-by","add" or "remove","<issue id>"]` | rev | newest wins, per blocker |
| Label | `["wb","label","add" or "remove","<label>"]` | rev | newest wins, per label |
| Title | `["wb","title","<title>"]` | rev | newest wins |
| Body | `["wb","body"]`; event content=whole new body | rev | newest wins |
writer rules:
1 state change: one `e`(root)+one `a`(issue's repo): newapp ignores a 2nd root|other repo
2 state change names no other issue: ngit applies a status to any issue whose id is any tag's 2nd element
3 rev has no `c`|`clone`|`p`|`P`|lower-case `e`: w/o first two=not a valid PR update→others skip it; w/o the rest should notify nobody
4 state change has the `p` tags Buzz writes: owner + issue author(as NIP-34 shows)
5 date = now | 1s after newest TRUSTED event it replaces, whichever later; untrusted events don't count
an issue can name several repos(ngit: one `a` per maintainer); always read it as part of the ONE repo being viewed(=newapp); "issue's repo", its owner+maintainers mean that one
reader rules:
1 fetch statuses by `e`, revs by `a`: Buzz CLI can write a status w/o `a`; relay applies `E` filter only after its page limit→can miss revs
2 status belongs to issue: exactly one root `e`=issue + no `a` naming another repo(=newapp)
3 rev belongs to issue: exactly one `E`=issue + exactly one `a`=issue's repo
4 ignore a wb tag unparseable|on the wrong kind, keep the rest; one event sets same thing twice→last tag wins

§TRUST
author+repo owner+announcement's maintainers may change anything; others' status events+revs ignored(=NIP-34+newapp)
assignees: no extra rights(unlike 7052): state is a status, Buzz ignores an assignee's status→would disagree
conflicts: newest created_at; tie→lowest id(=newapp); so:
- two people changing an issue at once can undo each other(as in Buzz); waggleboard fetches its events right before publishing, asks first if what is being changed has changed; replaced title|body stays in history
- trusted fast clock: event ≤15min ahead(relay limit); until then anything another tool publishes loses to it, + still does afterwards; waggleboard flags such an event

§STATES
| State | Published as | newapp shows |
|---|---|---|
| triage | 1633 | Draft |
| todo | 1630 | Open |
| in-progress | 1630 | Open |
| in-review | 1630 | Open |
| done | 1631 | Done |
| cancelled | 1632 | Closed |
fixed list for now; "blocked"=computed, not a state
resolve: newest trusted status; `state` tag matching its kind→that; else kind decides(Open=todo); no status: CREATED w/ label `draft`(any case)→triage(as newapp) | else todo; later label changes don't affect this
→CLI close moves card to cancelled, reopen to todo, no special handling

§RELATIONSHIPS
both issues in the same repo(as 7052): cross-repo links could reveal private issues + make ready depend on who's looking; readers ignore a link to an issue not in the repo being viewed
stored on child|blocked issue only; inverse=load repo's revs+invert(relay can't search these tags)
at creation, on the 1621: `["depends-on","<id>"]`(as 7052) + `["wb","parent","set","<id>"]`; NEVER `e`(unresolvable one hides the issue)
later: revs; `blocked-by remove` also cancels a creation `depends-on`
ready: in todo, every blocker done|cancelled(decision C); unfindable blocker(e.g. deleted) doesn't block, shown missing
cycles: writers refuse; if present: all in a parent cycle shown parentless; blocking cycle only flagged(ready rule still decides)

§EDITS
rev + title|body|label tag; original stays in issue+other clients(main weakness); waggleboard shows "edited"+original
delete: kind 5, issue as only `e`, no `a`; only author|human owner of authoring agent; first set cancelled(for clients that miss deletions; an agent's owner not otherwise trusted can't→those clients keep showing it open); deleting impossible(e.g. via Buzz signer)→cancel

§ORDER
column sort: creation date oldest first, then id; nothing published
manual order NOT via status events|revs(newapp stops opening an issue at 500 related events, both count; drags use them up)
manual order proposal(build only if test 6 passes): one kind 30078 per person per repo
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
shape: per card, rank + set-time; ranks sort as text(between m and n→something in between); unranked follow in fixed sort
who: owner+maintainers(issue author may not order the whole board)
conflicts: per card newest time, tie→lowest rank; time later than event's created_at counts as created_at + is corrected to that when next saved; a move is timed ≥1s after the time it replaces; equal ranks→fixed sort
degrades: no other client reads it
public repos only(outsiders could read it); private→fixed sort
main doubt: Buzz uses the kind for read markers

§DEGRADE
"Buzz Desktop" deleted upstream 2026-12-08→newapp takes its place
| Addition | newapp | Old desktop | ngit | gitworkshop |
|---|---|---|---|---|
| State | nearest status | nearest status, unless a maintainer set it | nearest status | nearest status |
| Parent, blocked-by | not shown | not shown | not shown | not shown |
| Title, body, labels | original | original | original | original |
| Deletion by author | not found | not established | closed | deleted |
| Board order | not shown | not shown | not shown | not shown |
- ngit+gitworkshop see any of it only if they read the Buzz relay(not established)
- `ngit issue list` default=Open only→leaves out triage
- BudaBit ignores an author marking own issue done unless also maintainer
- revs count as activity in old desktop's project summary; ngit doesn't fetch them for issues; gitworkshop fetches the kind alongside comments, display not checked

§7052
| 7052 | waggleboard |
|---|---|
| depends-on tags | read + written at creation, same form |
| add/remove dependency later | added here; 7052 doesn't see it |
| released only by 1631 | 1631 or 1632(decision C) |
| transitions(kind 1) | shown as history, not state; never written |
| graph label | preserved, no meaning |
| ties: highest id | lowest id |
| trusts author+owner; assignees for transitions | author+owner+maintainers |
transitions not written: signer refuses kind 1; appear readable outside a private repo; leave issue Open everywhere even when done; not read as state for the last reason(two states at once)

§TESTS(before writing; on a relay approved by the operator, throwaway repo; failure of 1|2|3 reopens decisions A+B, of 4 reopens B)
1 relay accepts both shapes + an issue created w/ links, returns them unchanged
2 non-member can't read either on a private repo
3 Buzz signer signs both
4 newapp shows right status; revs don't change|break the issue's page
5 fetching revs by `a` returns all, across >1 page
6 30078 accepts our data w/o disturbing Buzz read markers
channel-limited credential can't publish either event→agents holding one can't use waggleboard

§NOTCOVERED
comments+assignment(stay as Buzz writes; both kind 1→depend on who signs); configurable states, priorities, due dates, milestones
