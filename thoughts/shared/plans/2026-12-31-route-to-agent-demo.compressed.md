<!--COMPRESSED v1; source:2026-12-31-route-to-agent-demo.md-->
§META
date:2026-12-31 status:accepted by operator 2026-12-31 base:main fb91c5bf(M1 code merged; demo pending #11)
first point where waggleboard does something real for 2 kinds of user + shortest route; re-cuts roadmap M2 M3 M5; roadmap.md records decisions D-14..D-17

§GOAL
on geekinasuit relay, throwaway repo operator owns:
1 operator files issues w/ Buzz CLI
2 agent(Claude Code session) w/ own key, listed maintainer of repo, runs waggleboard CLI(each cmd w/ its relay, repo, key-file flags): `waggleboard board` then `waggleboard move <issue> in-progress`, later `in-review`
3 operator has `waggleboard serve` in browser, sees card move on reload; people move cards too, from page(button per state, no drag) or CLI(e.g. ticket needs review|clarification|action only a person can take); each card shows who moved it last + when
4 same issues show matching status in Buzz app on our relay, now over wss://→nothing private to waggleboard; app has 4 statuses(Draft Open Done Closed)→To do, In progress, In review all show as Open
proves: write path works on real relay; agent+person share one board; additions degrade cleanly in Buzz(brief, Constraints)
not in it: links+edits(M4); "what can I pick up"(blocked-by, M4); dragging; live updates; pairing w/ Buzz app signer(D-6 stays on key files); private repos(O-7); manual order(M6)

§APPROACH [decisions for this route]
agent trust(answers O-4; D-14): agent pubkey in repo announcement's `maintainers` tag, core already reads it(D-8); no schema change; maintainer may change anything on every issue of repo(schema, Who may change what): every status now, titles+bodies+links once M4 lands→list agent only on repo it may fully edit; demo=throwaway; Buzz CLI has no flag→owner publishes once w/ `buzz raw publish --kind 30617` resending every existing tag(addressable event replaces whole stored one); waggleboard add-maintainer command(keeps other tags) deferred until by-hand proves error-prone
no silently ignored move(D-15): readers ignore status from key not owner|maintainer|issue author→`move`+page buttons check signing key by same rule before publishing; refuse w/ message naming fix(ask owner to list key)+non-zero exit
who moved it(D-15): card shows pubkey+role(owner|maintainer|author) of status that put it in its column + its time; no profile-name lookup
TLS on our relay(step toward O-1; D-16): Buzz-app half needs wss://(app saves only wss://|https:// communities); same host+port buzz.geekinasuit.com:3000(new address=new empty community); infra change: existing ws:// clients incl waggleboard --relay move to wss://; O-1 open until app shown to work w/ our relay's Buzz 2026-09-19; waggleboard keeps key file, pairing(D-6) deferred
milestones re-cut(D-17): see roadmap milestone table

§LIVE_TESTS [before code that writes]
architecture plan(Testing): ALL schema relay tests before any code that writes; this route NARROWS it(D-17): each kind of write waits for relay tests about what it writes, + code that writes waits for them before first publishing to live relay; status writes→tests 1+4(status part)+maintainers check; links+edits(M4)→rest of 1+4(revisions, issue created w/ links) + 2 3 5; manual order(M6)→6; status writer+publish(steps 6 7) tested only vs fixtures+fake relay→may be built after test 1; `move`(step 8)=first code publishing live→waits for whole probe
no throwaway publisher needed: Buzz CLI publishes any kind w/ `buzz raw publish --kind <k> --tag <json> …` signed w/ its own key(block/buzz crates/buzz-cli RawCmd::Publish); probe's first act checks it accepts kinds 1630–1633 w/ `wb` tag; if not→test-only publisher
probe runs schema "Before writing" tests a status write needs:
- test 1 status part: relay accepts statuses w/ ["wb","state",…], returns unchanged; no TLS; gates writer(step 6)
- maintainers tag, waggleboard's half: on demo repo, list agent's key as above(tag stays for demo), publish status signed by it, confirm waggleboard reader trusts it; no TLS, but needs agent's key+its relay membership first(4a's prerequisites); gates rest of agent setup(step 9)
- test 4 status part + Buzz app's half of maintainers check: app shows matching Draft|Open|Done|Closed incl for status signed by listed maintainer; needs TLS; gates `move`+page buttons(step 8)
per schema plan: test 1 fails→reopens A+B(D-1 D-2); test 4 fails→reopens B; rest of tests 1+4(revisions, issue created w/ links) + tests 2 3 5→M4; test 6→M6; results→thoughts/shared/research/

§STEPS [each leaves `bazel test //...` green]
| # | Step | Kind | Depends on |
|---|------|------|------------|
| 1 | M1: serve, HTTP API, HTML board, card link to Buzz | done(fb91c5bf) | – |
| 2 | M1 demo w/ operator; close #11 | demo | 1 |
| 3 | TLS on our relay at buzz.geekinasuit.com:3000; clients→wss:// | infra PR, operator-run | 2, or demo moved to wss:// |
| 4a | probe: test 1 + waggleboard's half of maintainers check; first agent's key+its relay membership(operator-run) | manual+research PR | – |
| 4b | probe: test 4 + Buzz app's half of maintainers check, w/ 4a's key+status | manual+research PR | 3, 4a |
| 5 | write-path plan: status builder, publish, move, POST, page buttons, trust check, actor on card | plan PR | 4a, O-8 |
| 6 | status writer in core: kinds 1630–1633 w/ wb state tag, signed JSON-encoder id form(D-12); fixture-tested+read back by core | PR | 5 |
| 7 | publish in relay: send, wait for relay OK, fail loudly on refusal; fake-relay tests | PR | 6 |
| 8 | `waggleboard move`, POST on API, card buttons, trust check, actor on card; whole-process test vs fake relay | PR | 7, 4b |
| 9 | agent setup: agent's key file where its session can read it(tag already set by 4a); short agent how-to(commands, exit codes, board JSON) | ops+doc PR | 4a |
| 10 | agent demo | demo | 8, 9 |
parallel: 2+4a; 6–7+9; step 3 changes relay address scheme for every client→lands after M1 demo, or demo uses wss://

§FOR_WRITE_PATH_PLAN [must meet or explicitly decline]
move passing trust check can still lose: `move` dates status by schema writer rule 5(now, or 1s after newest trusted status, whichever later); status published same moment by someone else can still win(newest created_at, then lowest id)→`move` also reads back+fails loudly when its status didn't win
POST on serve signs w/ key serve started with; local programs not guarded(BoardServer docs)→agent on same machine could move cards as operator, card would name operator; address|accept in writing
O-8 state for "waiting on a person": answer before this plan(new state=schema addition)

§RISKS
R-1 our relay's Buzz 2026-09-19 may treat statuses differently from December Buzz schema was checked against; step 4 shows it
R-6 Buzz upstream may change status handling under us
R-8 failed status query reads as "no statuses"→during demo card could sit in earlier column w/ no error; known, not fixed on this route
R-7 every relay member reads demo repo→use throwaway
TLS change touches every client of our relay at once(step 3)
