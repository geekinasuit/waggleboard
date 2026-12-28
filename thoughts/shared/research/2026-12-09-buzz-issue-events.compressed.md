<!--COMPRESSED v1; source:2026-12-09-buzz-issue-events.md-->
§META
date:2026-12-09 ticket:#2 feeds:#3 status:research(code reading only; nothing run on a relay; example events derived from builders, not captured)

§ABBREV
buzz=block/buzz app=block/buzz-app(new desktop/web app) old=old desktop(buzz before 9e8529ab4) O=repo owner pubkey R=repo d tag
ING=crates/buzz-relay/src/handlers/ingest.rs SDK=crates/buzz-sdk/src/builders.rs CLI=crates/buzz-cli/src/commands/issues.rs DEST=src/features/repos/destinations.ts(in app)

§SUMMARY
1 desktop app named in brief deleted from buzz 2026-12-08(buzz#9563); replacement=app: issues READ-ONLY(no create|edit|assign|status change|board; list shows no status)
2 interop=4 targets w/ different rules: CLI(writes), app(reads), relay(accepts|refuses), app signer(signs|refuses for tools using a Buzz identity through it); old=origin of assignment format + un-upgraded users
3 relay REFUSES unknown kinds: 1111(NIP-22), 1985(NIP-32), 30301|30302(kanban)→on a buzz relay additions MUST be tags on accepted kinds
4 unresolvable `e` tag on an issue can hide it from everyone→parent|blocked-by links NEVER unmarked|root|reply `e` on 1621
5 maintainer trust: app status yes; CLI assignment no; #7052 no
6 #7052 formats work on today's relay but limited; deps only at creation
7 app signer REFUSES kind 1(comments, assignments) + kind 5(deletion)→app-launched agents(via CLI) + paired CLI can't write either
8 private repo: kinds 1, 30023, 30078 appear readable by outsiders; relay hides NIP-34 kinds by repo + channel messages by channel, these are neither

§SOURCES
buzz main a40d5ead7161ef0595ae45da05540b8455103597 | old 2126845008695be4507a011170735fea1e2509e7 | app main 1833c8e95befcad319e50233750d818a8fd1f64b | #7052 67494c30890b7269305e6ab2678ad62b78a47f0d(open) | #8648 2b9f928b1a1f313888438f78e073aa49b9c7a255(open, description only) | block/buzz-mobile 02135e00225d2ec4866e0ca36484a78475897301(searched for issue kinds only) | NIP-34 nips 7b2b4633a305db26e8356bb5454a6c190ad6083e

§ISSUE_1621 (SDK:1534)
tags: ["a","30617:O:R"] ["p",O] ["p",other]* ["subject",title] ["t",label]* [+provenance]; content=markdown
a, owner p, subject always; title 1–256 bytes; body ≤64KiB builder, 256KiB relay; extra p=notify only, NOT assignees
provenance only when agent harness sets env: ["h",channel uuid](public) | ["buzz-origin-agent",name](private) (commands/mod.rs:54)
old: same + category label(default `issue`), no h; labels fixed at creation, no change event; app title=subject else first body line

§STATUS_1630-1633 (SDK:1800, CLI:525)
tags: ["e",issue,"","root"] [p O + a 30617:O:R only w/ --repo-owner+--repo-id] [r euc only w/ --euc] [p per --to] [h|buzz-origin-agent as on issue]; any CLI event +["auth",…] if owner attestation configured(crates/buzz-cli/src/client.rs:630)
| Kind | NIP-34 | CLI | old | app |
|---|---|---|---|---|
| none | Open | | Backlog or labels | Open(Draft if label draft) |
| 1630 | Open | open | Backlog or labels | Open |
| 1631 | Resolved | resolved, merged | Done | Done |
| 1632 | Closed | closed | Closed | Closed |
| 1633 | Draft | draft | Triage | Draft |
old label rules, in order, when open|absent: in-review|review→In Review; in-progress|active→In Progress; triage→Triage (old projectIssues.mjs:69); app DROPPED all, only checks `draft`

§COMMENT kind 1 (old hooks.ts:370 createProjectIssueComment)
tags: ["e",issue,"","root"] ["a",repo] p:owner,author,mentioned; no CLI issue-comment command(`buzz social publish --reply-to` reported working, buzz#7491)
NIP-34 says 1111; buzz uses 1 because relay refuses 1111; app reads both

§ASSIGNMENT kind 1 (SDK:1655)
tags: ["e",issue,"","root"] ["a",repo] ["p",assignee]{1..50} ["t","assignment"|"unassignment"] ["prior",id](self-ops only)
=buzz's existing pattern: readable kind-1 comment + tags a smarter client folds into state; #7052 follows it
reduce(CLI:143, old same): sort created_at,id → author|owner may act on anyone, others only self → apply self w/o prior, then author|owner, then self w/ prior==current head for that person(wrong prior ignored); order stops post-dating from overriding owner

§EDIT_DELETE
edit: no format; 1621 not replaceable(crates/buzz-core/src/kind.rs:933)
delete: no CLI command; relay accepts kind 5 ["e",issue] from author|human owning the authoring agent(side_effects.rs:532), that being its only e|a tag(ING:3176); app treats author-deleted issue as not found(DEST:268)

§STATUS_TRUST
| Reader | Trusted | Latest by | Matches by |
|---|---|---|---|
| NIP-34 | author, maintainers | created_at | |
| app(DEST:226) | author, owner, maintainers tag | created_at, then lowest id | exactly one e root; any a must match repo |
| old(projectIssues.mjs:51) | author, owner | created_at | any e; fetched by a |
| #7052 | author, owner | created_at, then HIGHEST id | any e |

§DISAGREEMENTS
- buzz#8339: CLI publishes status from anyone + reports success; readers ignore untrusted
- status w/o a tag invisible in old(fetched by a); CLI writes such when repo flags omitted; app fetches by e→sees it
- maintainers: app status yes, CLI assignment + #7052 no; #8648 fixes CLI assignment, its desktop half edits deleted files
- same-second ties: app lowest id, #7052 highest
- app shows assignments + transitions as ordinary comments

§RELAY_LIMITS (ING unless noted)
1 unknown kinds refused(:759); accepted list :643; usable: 1 5 7 1621 1630–1633 30023 30078 30621; in a channel 9(chat) 45001|45003(forum)
2 unknown tags accepted on 1621 + 1(as far as read)
3 e tags on issues|statuses gate visibility(crates/buzz-db/src/store/git_visibility.rs): follows every e w/ marker absent|""|root|reply; target missing on relay|not NIP-34→event hidden; ≤16 deep, ≤128 events total; other markers|tag names not followed, EXCEPT `q` on a 1631(any marker)
4 a tags too: two repos→reader must see both
5 only single-letter tags queryable→`depends-on` not; reverse lookup=fetch all + invert; #7052 "indexed" claim wrong for the relay
6 #t filtered after page limit→may come back short|empty; #e,#a before limit(req.rs:1478)→query by those; old's comment re #a out of date for buzz main here, NOT for older buzz: @ef2aa1ae(2026-09-19, geekinasuit's relay) #a matched after limit(roadmap R-9)
7 timestamps ±15min(:2810)→no backdated import
8 private repo hidden 2 ways: NIP-34 kinds by repo filter(git_visibility.rs, passes all others); kinds that must carry `h`(requires_h_channel_scope :939; 9 chat, 45001|45003 forum) readable only by that channel's readers. 1|30023|30078 get neither: can't be tied to a channel(is_global_only_kind :849), not author-only

§APP_LIMITS (DEST)
1 issue w/ 500 related events(comments+statuses+deletions e-tagging it) fails "unavailable"(:268)→no kind-1-per-board-drag design; counts everyone's events→anyone who can post can do it on purpose; w/ relay limit 6, comment flood also hides assignments|transitions from a client asking by #t
2 list stops at 100(:349), truncation not shown
3 every kind 1|1111 e-tagging the issue shows in discussion; e-tag two issues→shows in both→state changes need readable text

§APP_SIGNER (app src-tauri/src/credential_service/policy.rs)
app holds user's + its agents' keys; launched agent never sees one(app src/features/agent-harness/acp/process.ts:60) but app signs AS that agent→agent=author of what it files; CLI can be paired w/ app instead of holding a key→signs as user(app src-tauri/src/credential_service/mod.rs); events the CLI signs this way pass an allow-list, no approval prompt; NOT covered: app's own MCP tools agents also get(some publish kind 5, app src/buzz-mcp/tools.ts:941; none found deleting an issue|publishing kind 1); kinds a plugin may publish unchecked
signed: 1621 1630–1633 9 45001 45003 30023 30078 | refused: 1(comments, assignments, #7052 transitions) 5 30621
program w/ its own key unaffected; whether waggleboard signs via buzz|own key=#4 question, decides which kinds #3 can use

§PR_7052 (open; older main; CLI+SDK only→unaffected by desktop removal)
deps: ["depends-on",id]* on the issue; creation only; released only while latest trusted status=1631; dep closed as 1632→dependents stay blocked until a trusted 1631; same repo only
transition=kind 1: ["e",issue,"","root"] ["a",repo] ["t","task-transition"] ["from",s] ["to",s] ["prior",id]? ["gate",s]?; content=required reason
state=1–64 chars [a-z0-9-], no fixed list; issue needs label `graph`(labels immutable→existing issue can NEVER opt in); signers author|owner|current assignees(removing assignee discards their past transitions + every later one by anyone, chain breaks); reads ≤1000 repo issues→older ones fail as not found; each names previous in prior + starts from its to, else ignored(simultaneous: earlier wins, other dropped); doesn't touch 1630–1633→can be `done` yet Open in buzz
absent: parent/child, ordering, edit, later dep add|remove

§UPSTREAM_ASKS
#2990 edit: revision events like PR updates(1619) | #7491 edit: replaceable kind|revision event; comments in CLI | #6725 delete: kind 5 | #3728 parent/child, blocked-by, real In Progress; asks maintainers | #2934 board: columns=4 statuses

§FOR_3 (inputs, not decisions)
- readable kind 1 + tags: passes relay, degrades to a comment, but NOT a safe default: buzz signer refuses it, may be readable outside a private repo, comment spam can hide it, discussion noise + 500 ceiling; 30023|30078 pass the signer but same privacy gap; 2 options found avoiding both: (a) extra tags on 1621|1630–1633, but issue tags fixed at creation→later changes travel in status events; (b) channel kinds(e.g. 9) in the repo's own channel: any time, not in the 500 ceiling, but need a channel, show there as chat|forum posts, can't reply to the issue by `e`(parent must be in same channel, ING:1214)
- relationships must change after creation: add|remove events + still read #7052 tags
- frequent changes(board order) should NOT e-tag the issue
- parent|blocked-by avoid unmarked|root|reply e on 1621|1630–1633, q on 1631
- workflow state also publishes matching 1630–1633
- trust includes maintainers
for #4: app read-only→waggleboard would be the main way to edit issues; app plugin system(whole pages; unstable preview API, unsandboxed; app docs/plugins.md)=possible UI

§NOT_ESTABLISHED
no relay|signer behavior tested live(relay limits 1,3 + signer matter most); whether buzz mobile will show issues(block/buzz-mobile names none of these kinds today); whether 30023|30078|30621 could carry board order(accepted; 30621 allows unknown tags but a tags must name repos + buzz signer refuses it; others' rules unread); whether buzz plans issue editing in app
private-repo leak?(relay limit 8): code suggests comments|assignments|#7052 transitions(kind 1) + anything put in 30023|30078 leak, channel kinds don't; test before putting state in any
