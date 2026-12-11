<!--COMPRESSED v1; source:2026-12-09-nip34-client-survey.md-->
§META
date:2026-12-09 ticket:#1 feeds:#3 status:research(nothing run, no relay queried; agent survey, then claims behind §SUMMARY+§FOR_3 checked against source except [unchecked]); buzz itself=report for #2

§ABBREV
gw=gitworkshop.dev hw=Headway(damus-io/notedeck crates/headway) buzz=block/buzz

§SUMMARY
1 outside buzz editing has a working convention, no NIP: title+labels=kind 1985, body=1624; ngit+gw+hw all do; newest title wins everywhere, labels differ on newer adds|replaces; hw sees only issues on its own boards, NOT ordinary repo issues
2 buzz relay REFUSES 1985, 1624, 1111(comments)→no single format both storable on a buzz relay AND changes title|labels in ngit|gw; =main question for #3
3 only hw links issues(parent/child, blocked-by); no NIP|draft found
4 hw kind numbers COLLIDE w/ buzz: 30620 30621 30622→copy the design, not the numbers
5 boards: 2 incompatible designs, draft NIP(30301/30302) + hw; buzz relay refuses the draft's too
6 extra data mostly degrades cleanly(clients ignore unknown kinds+tags); exceptions §TRAPS

§SOURCES
ngit 288b2a0a82a41bd2c10ffedfda0288ea4ee6feca(v3.3.0, code) | gw dc36db64f6a2cca29d109829eabaf0a49d4bf4da(v3.1.0, code but OLD: project now on a nostr git server, site v4.5.1, GitHub mirror lags) | hw 34ae46d8f46612c2a11fec7817e848d357bb9d80(code) | gittr 2851e7e761ae921ca3a1c05ea35877084f0f82b2(kanban code; docs for rest) | BudaBit(Pleb5/flotilla-budabit) e613990da5cc967039eba2cdb2f89204a2eac941(nostr-git-core library only) | nak(page summary, weakest) | nips 7b2b4633a305db26e8356bb5454a6c190ad6083e

§LOCATIONS (issue | status | edits+labels | permission; ties)
ngit: src/bin/ngit/sub_commands/issue_create.rs:123 | same dir issue_status.rs:133, src/lib/git_events.rs:1346 | set_subject.rs:122(same dir), git_events.rs:1112 labels :1216 title :1319 body | same fns; src/lib/event_ordering.rs:22
gw: src/factories/IssueFactory.ts | StatusChangeFactory.ts, src/lib/nip34.ts:1075 | IssueLabelFactory.ts IssueSubjectRenameFactory.ts CoverNoteFactory.ts | nip34.ts:1118 :1424 :1699(body); :1418
hw(crates/headway/src/event/): build.rs | none found | reduce.rs:777 | load.rs:269 reduce.rs:189 :575(links); :1258
gittr: docs/NIPS_AND_EVENT_KINDS.md(all), ui/src/lib/projects/kanban-nip.ts; permission ?
BudaBit(packages/nostr-git-core/src/events/): nip34/issues.ts | nip34/status-resolver.ts | nip32/nip32.ts | status-resolver.ts

§CAPABILITY
| | ngit | gw | hw | gittr | BudaBit lib |
|---|---|---|---|---|---|
| Issue belongs to | repo 30617 | repo | BOARD 30619 | repo | repo |
| Close/reopen | 1630–1633 | 1630–1633 | none found | 1630–1633 | 1630–1633 |
| Comments | 1111 | 1111, reads older | 1111 | 1111 | 1111 |
| Edit title | 1985 #subject | same | same | 1985, namespace not stated | ? |
| Add label | 1985 #t adds | adds | REPLACES | 1985 | adds |
| Remove label | delete own 1985 | same | publish new set | ? | `del` marker |
| Edit body | 1624 REPLACES in default view | PINNED ABOVE original | REPLACES | 1624 off by default | 1624 |
| Delete issue | none | kind 5 by author | "deleted" column | ? | ? |
| Parent/child | none | none | 30621 | none | ? |
| Blocked-by | none | none | 30624 | none | ? |
| More states | none | "deleted" | columns | columns | ? |
| Board+order | none | none | 30619, 30620, 30622 | 30301, 30302 | ? |
?=not established; nak+n34: create|close|reply only; Kanbanstr=draft kanban NIP's own client [unchecked]

§TRUST (status from | same-second tie)
NIP-34 author+maintainers | unspecified; ngit author+confirmed maintainers+moderators | lower id; gw author+maintainers | first seen; BudaBit owner+maintainers, author for anything BUT 1631 | higher id; nak repo owner only [unchecked] | none
title|label|body edits in ngit+gw: issue author+maintainers(ngit: +confirmed moderators); gw title tie→higher id(≠its statuses); hw edits+links tie→higher author key
hw reads ONLY issues w/ a 30619 `a` tag(crates/headway/src/event/parse.rs:450)→never an ordinary repo issue
hw depends on board: normally ENCRYPTED→any team-key holder may change anything, + plaintext from board owner only; older unencrypted board→owner's plaintext only + 1111 from anyone; →hw ignores a plaintext 1985|1624|link from anyone but the board owner

§BASE_SHAPES (tags)
1621: ngit `a` per maintainer(w/ relay) subject t* alt `p` per maintainer; gw one a, p owner, subject t alt; hw ["a","30619:…"] subject; gittr(docs) always a r p subject
1630–1633: ngit ["e",issue,relay,"root"] alt p* a* ["r",root commit]; gw ["e",issue,"","root"] a* alt p*; hw none found; gittr(docs) e root, p owner+author, optional a r k
 issue matched by: gw root e; ngit any tag holding the id; BudaBit any e | any a the issue also has
1111(ngit src/bin/ngit/sub_commands/comment.rs:62): ["E",issue,relay,author] ["K","1621"] ["P",author,relay] + ["e",parent,relay,parent author] ["k",parent kind] ["p",parent author]

§EDIT_SHAPES
title 1985: ["L","#subject"] ["l",title,"#subject"] ["e",issue,relay] ["p",issue author] (ngit src/bin/ngit/sub_commands/set_subject.rs:122)
labels 1985: ["L","#t"] + ["l",label,"#t"]*; body 1624: content=text, same e+p
combining: newest title wins(ngit+gw+hw; separate events for title|labels, hw misreads a 1985 w/ both); ngit+gw union labels(ngit src/lib/git_events.rs:1094)→can't remove the issue's own labels|someone else's; hw newest=complete set; 1624: ngit default text view(src/bin/ngit/sub_commands/issue_list.rs:474; JSON has both)+hw show it INSTEAD of the body, gw pins above the original(src/pages/IssuePage.tsx:303)→must hold the WHOLE body
→publish complete label set each time=suits all 3 when adding(where hw reads the event at all, §TRUST); removing=new set + kind 5 on own older label events, still can't remove everything

§LINK_SHAPES (hw only; crates/headway/src/event/build.rs; normally inside encrypted kind-1081 envelopes→few public examples)
30621 ["d",child] ["e",child] ["parent",parent]; no parent=detached
30624 ["d",blocked] ["e",blocked] ["blocked-by",blocker]*; whole set; none=unblocked
addressable: same d replaces, but PER AUTHOR→two trusted people each hold a copy, reader takes newest
other issue in a NAMED tag not e→other clients don't mistake it; cost: relays can't search named tags→"what does this block"=load everything
also 30625 related; 1985 namespaces #priority #due #estimate

§BOARD_SHAPES
draft NIP-100(nips#1665; Kanbanstr, gittr): 30301 ["d",board] ["title"] ["col",id,name,order] ["p",maintainer]; 30302 ["d",card] ["a","30301:owner:board"] ["s",column] ["rank","10"] ["k","1621"] ["e",issue]
 k+e=tracker card following an issue; takes column from tracked event's own `s` tag if present; open since 2025-01 w/ objections [unchecked]; gittr adds repo a tag, moves card to done when issue resolved|closed
hw: 30619 ["d",board] ["title"] ["col",id,name,"terminal"?]; 30620 ["d","board:issue"] ["a","30619:owner:board"] ["e",issue] ["col",id] ["rank","m"]; 30622 ["d","container:issue"] ["e",issue] ["rank","m"]=2nd ordering separate from column position, container=board|parent issue→can order a parent's children
 rank=fractional text→one move=one event; terminal=done column; moving a card doesn't close the issue elsewhere

§SPECS
merged: NIP-34(silent on edit, delete, links, boards, ties) NIP-22(1111) NIP-32(1985; doesn't mention title edits) NIP-09(kind 5, own events only)
open PRs: #1665 kanban 30301/30302; [unchecked:] #1804 kanban 37733/37734, order in board event; #1767 tasks 35000–35002+1500–1502, workflow state on any event; #2068 assignee+priority as 1985; #2324 maintainer|moderator roles
no draft found for issue links|body edits(partial search→likely, not certain)

§TRAPS
1 ngit applies a status to any issue whose id is in ANY tag(git_events.rs:1346)→status must not mention a second issue
2 ngit applies a 1985|1624 to every issue it e-tags(gw: every e for 1624, only root e for 1985)→one issue per event
3 gw: author's kind 5 w/ issue as root e=issue deleted(src/lib/nip34.ts:1398)→never add the issue to a kind 5 deleting something else
4 issue deletion may not reach ngit(asks for deletions by repo, src/lib/client.rs:4625)→also publish 1632
5 BudaBit `del` marker reads as ADD in ngit+gw→don't write
6 same-second ties differ→replacement strictly later
7 issue w/o 30617 a tag not found by repo clients(hw's affected)
8 BudaBit ignores author's own 1631; maintainer's counts
9 BudaBit library matches a status to any issue sharing an `a` w/ it(issues.ts statusMatchesRoot)→given a whole repo's statuses, one hits every issue; whether app filters first unchecked

§BUZZ_RELAY (block/buzz a40d5ead7161ef0595ae45da05540b8455103597; ingest.rs:643, kind.rs)
accepted: 1621 1630–1633 5 | refused: 1111 1985 1624 30301 30302 30619 30624 30625 | ALREADY BUZZ'S: 30620=workflow definition, 30621=project grouping, 30622=DM visibility(refused from clients)

§FOR_3 (inputs, not decisions)
FIRST choice=where each addition is stored:
 (1) buzz relay, as tags on accepted kinds: one place, buzz can fetch it; no other client understands it
 (2) another relay, conventions above: ngit reads the relays in the repo announcement(src/lib/client.rs:3994)→finds them only if listed there, issue probably must be there too; gw's relay choice ?; buzz doesn't see it, our readers need both relays
 (3) ask buzz to accept 1111, 1985, 1624: reasonable request, depends on upstream + operator approval to post; covers comments titles labels bodies, NOT links|boards
all three: close|reopen 1630–1633(high); workflow state also publishes nearest 1630–1633
option 1: NO existing convention fits(buzz relay refuses their kinds)→#3 designs tags on accepted kinds; conventions show only what data is needed
options 2+3, closest convention(confidence): title 1985 #subject(high; ngit+gw agree, hw where it reads the event); labels 1985 #t complete set(high add, medium remove); comment 1111(high except buzz itself=kind 1); body 1624 full text(medium; replaces in some, sits above in others)
option 2 only: parent|blocked-by hw shape, OTHER numbers(medium, 1 impl); board order one event per card + fractional rank(medium; interop→draft NIP); workflow state=board column|draft NIP `s` tag(low)

§NOT_ESTABLISHED
gw current code beyond parts listed; gittr trust rules; BudaBit app vs library; whether hw publishes statuses outside code read; whether anyone uses hw links|draft kanban beyond authors
