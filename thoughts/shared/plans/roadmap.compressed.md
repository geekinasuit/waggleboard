<!--COMPRESSED v1; source:roadmap.md-->
§META
living doc; started by 2026-12-11-architecture.md(#4); any PR that settles a decision|answers a question|changes a risk updates this file in SAME PR

§MILESTONES(each=demoable increment w/ own ticket + DoD)
| # | Milestone | Depends on | Status |
|---|---|---|---|
| M1 | read-only board of one repo, on user's machine | D-4 D-5 D-6 O-1 | planned |
| M2 | schema's relay tests, on a relay operator approves | M1's relay access; relay w/ private-repo hiding(O-7) | planned |
| M3 | change state from board: drag card, publish status | M2 | planned |
| M4 | links+edits: parent, blocked-by, title, body, labels; "what can I pick up" | M3 | planned |
| M5 | agent access: CLI commands|agent tool over same API | M4 O-4 | planned |
| M6 | manual card order | M2's test 6 | planned |
| M7 | hosting, Buzz plugin, tickets backend | O-2 O-3 O-5 | questions only |

§DECISIONS
| ID | Decision | Status | Where |
|---|---|---|---|
| D-1 | additions live on Buzz relay | accepted 2026-12-11 | event schema, A |
| D-2 | links+edits=kind 1619 revs; status events if Buzz starts refusing 1619 | accepted 2026-12-11 | event schema, B |
| D-3 | closing blocker as 1632 unblocks dependents | accepted 2026-12-11 | event schema, C |
| D-4 | runs on user's machine first | accepted 2026-12-13 | architecture D-4 |
| D-5 | Kotlin/JVM reusing agents-oss Nostr code; HTML from server | accepted 2026-12-13 | architecture D-5 |
| D-6 | local process logs in+publishes by pairing w/ Buzz app; operator's own key until ourrelay has TLS(O-1) | accepted 2026-12-13 | architecture D-6 |
| D-7 | Bazel 8.4.2 as in agents-oss, until agents-oss+its rules build on Bazel 9 | accepted 2026-12-15 | R-4; #11 |
| D-8 | maintainers=`maintainers` tags of owner's newest announcement of the repo(as Buzz app); none→only owner+each issue's author trusted | accepted 2026-12-20 | #11, core |
| D-9 | core verifies every event's id+sig itself, drops failures; doesn't rely on relay layer | accepted 2026-12-20 | #11, core |
| D-10 | deletions(kind 5) not read in M1: deleted issue stays on board until later increment | accepted 2026-12-20 | #11, core |
| D-11 | test fixtures=Kotlin builders copying Buzz's event builders, citing them, signed w/ fixed test keys | accepted 2026-12-20 | #11, core |
| D-12 | write strictly compatible, read loosely: core accepts event id in either form clients compute(JSON-encoder escaping as Buzz's libraries, or NIP-01 literal text as agency); waggleboard writer must sign JSON-encoder form; forms differ only for strings w/ control char <0x20 other than `\n` `\r` `\t` `\b` `\f`→literal-signed such event reaching reader: Buzz clients drop it, waggleboard counts it(issue shows, status can move card, owner announcement can change trusted maintainers); whether Buzz relay stores it: untested | accepted 2026-12-24 | #11, core; geekinasuit/agents-oss#365 |
| D-13 | card links to its issue as `buzz://issue?id=<issue id>&owner=<owner pubkey>&d=<repo id>`(form Buzz CLI prints, block/buzz crates/buzz-cli/src/links.rs:139-142 @2d22982c; Buzz app opens it, buzz-app src/features/repos/routes.ts:30-70 @c6a701d2); no link when app would refuse `d`(1-64 of `[A-Za-z0-9._-]`, not starting `.`, no `..`); HTTPS `/open/issue` form needs community HTTPS origin(our relay none, O-1); app resolves link in selected community, so opens on our relay only once app can save it(O-1) | accepted 2026-12-30 | #11, api/ui |

§OPEN
O-1 which Buzz client does operator run + when can it pair w/ our relay? provider only in new Buzz app(block/buzz-app); app saves only wss://|https:// communities(src/features/communities/destination.ts); pairing refuses a relay not saved as community(credential_service/pairing.rs); our relay=ws://, TLS designed not enabled(infra docs/buzz-relay-admin.md)→pairing needs TLS on our relay at SAME host+port buzz.geekinasuit.com:3000(other address→new empty community); app vs our relay's Buzz 2026-09-19 also unknown; until both settled M1 uses operator's own key
O-2 hosting: shared hosted board wanted? where? bigboi short of memory(INFRA-133); needs own relay member key; can read every repo on our relay
O-3 geekinasuit tickets on waggleboard: ticket tool backends need compare-and-swap version per write; relay can't enforce(=GitHub, advisory); after M4 if at all
O-4 agents sign as themselves→state changes ignored unless maintainers; make them maintainers|add schema rule trusting agents of trusted owners(Buzz NIP-OA `auth` tag; other clients won't follow)
O-5 Buzz app plugin: board inside Buzz; plugin API=preview, not sandboxed, read-only; app stops showing an issue at 500 related events incl our revs
O-6 channel-limited credentials: schema tests include one; at both revisions every NIP-42 login gets every scope(buzz-auth/src/lib.rs)→test probably moot; other paths issuing narrower tokens unchecked
O-7 which relay runs M2? schema test 2 needs private-repo hiding, absent in our relay's Buzz 2026-09-19(arrived 2026-12-09); upgrade geekinasuit relay(infra change)|throwaway relay at newer Buzz

§RISKS
R-1 schema checked vs Buzz Dec, our relay runs Sept; 1619 accepted in both; rest rechecked in M2
R-2 Buzz may refuse 1619 later→status events(D-2)
R-3 provider young: desktop-only, no Windows; spec lets it ask user about sensitive kinds, app refuses w/o asking
R-4 agents-oss versions differ from ours; partly settled: M1's first PR found agents-oss dep doesn't build on Bazel 9.1.0, 2 reasons: rules_android 0.6.4(pulled in by rules_kotlin+rules_jvm_external) needs a repo Bazel 9 removed; w/ newer rules_android, agents-oss's own build fails(uses native `java_test`, dropped in Bazel 9)→waggleboard uses agents-oss's Bazel 8.4.2(D-7); still open: login via Buzz app's signer: agents-oss `RelayConnection`(v0.3.0) signs NIP-42 login only w/ key it holds, no signer interface on purpose(its rule A4-7, `RelayConfig` docs)→pairing(D-6) needs login written in waggleboard|change agents-oss must agree to; M1 relay access logs in w/ operator's key from a file
R-5 CI can't reach relay→real-relay tests manual
R-6 Buzz issue work stopped upstream; new app only reads issues→waggleboard=main way to change them; Buzz may change underneath
R-7 no private-repo hiding on our relay→every member reads every repo's issues until upgrade + M2's private-repo test can't run there(O-7)
R-8 failed query looks complete: Buzz answers query its DB failed w/ EOSE as if page complete(`handlers/req.rs` @ef2aa1ae); reader fails when owner's announcement missing→catches it for first query; later failed query unseen: failed status query reads as "no statuses"→cards in earlier columns, no error; failed issue query|later page reads as fewer issues
R-9 our relay's Buzz matches most tag filters after cutting a page: @ef2aa1ae(Buzz of 2026-09-19 our relay runs) query includes `#e`, single `#p`, `#d` when every kind 30000–39999(`filter_to_query_params`, `handlers/req.rs`); every other tag incl `#a` matched on page already cut→REQ by `#a` can come back short|empty while older matches stored; Buzz @a40d5ead(December) puts `#a` in query too→upgrading relay(O-7) lifts this; until then reader asks for every issue on relay + keeps repo's(cost grows w/ relay's issues; read not done within its deadline(default 30s) fails), schema's fetch-revs-by-`a` rule + its relay test 5 meet same limit; either version: any member can make every read fail: page's worth(1,000) of issues within 2 adjacent seconds, `until` can't page past
