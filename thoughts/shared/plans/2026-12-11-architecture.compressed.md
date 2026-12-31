<!--COMPRESSED v1; source:2026-12-11-architecture.md-->
§META
date:2026-12-11 ticket:#4(geekinasuit/waggleboard) status:accepted(operator accepted D-4..D-6 as recommended 2026-12-13)
starts roadmap.md(milestones, D-n, O-n, R-n); schema=2026-12-10-event-schema.md, unchanged here

§ABBREV
newapp=block/buzz-app provider=newapp's local credential provider(src-tauri/src/credential_service/; spec block/buzz docs/local-credential-provider.md) ourrelay=geekinasuit's buzz relay agentsoss=geekinasuit/agents-oss agency/nostr

§GOAL
architecture+stack+first demoable increment for waggleboard

§SUMMARY
1 runs on user's machine first: local process logs in + publishes via newapp AS the user; hosted service could only read|needs own key readers don't trust
2 core pure: events in→board state out, no I/O; tested w/o relay(=what CI can run)
3 rec stack: Kotlin/JVM reusing agentsoss Nostr code, HTML rendered by server; main alternative TypeScript throughout
4 first increment: read-only board of one repo on ourrelay, browser on localhost; card moves when issue's status changes in Buzz
5 nothing run against a relay; known from reading Buzz's code + infra repo

§CONTEXT [from source; research agents' notes not in repo→refs point at code]
- every read needs NIP-42 AUTH: relay refuses REQ until login(block/buzz crates/buzz-relay/src/handlers/req.rs); members-only relay→key must be a member too
- ourrelay: members-only, tailnet, on bigboi, reachable only by operator's devices, pins Buzz ef2aa1ae(2026-09-19); members=operator+one agent key(infra docs/buzz-relay-admin.md, machines/bigboi/units/buzz-relay.yml)
- ef2aa1ae accepts 1619 like an issue(ingest.rs @ef2aa1ae)→D-2 holds; NO private-repo hiding(git_visibility.rs came later)→every member reads every repo's issues
- local program can sign AS user via provider: 127.0.0.1, paired in Buzz; signs 22242 relay login, 27235 HTTP login, 1619 1621 1630–1633 30078 w/o prompt; refuses 5 deletion, 1 comments, 30617 repo announcement(policy.rs)
- browser can't: provider refuses any request w/ `Origin` header→web page goes through a local process
- readers trust author+owner+listed maintainers only(schema §TRUST)→waggleboard's own key ignored unless maintainer
- agents sign as themselves: newapp-launched agent gets own key via provider, never owner's→its state changes count only if maintainer
- UI=JavaScript whatever core is: browser board needs it for dragging; Buzz plugin=single plugin.js w/ React

§DECISIONS(operator; =roadmap D-4..D-6; D-1..D-3=schema decisions accepted 2026-12-11)
D-4 where does it run; rec=user's machine
| Option | For | Against |
|---|---|---|
| local process(rec) | signs as user→changes trusted; no new key|relay member; works w/ private repo | one per user; needs newapp running+paired; provider has no Windows |
| hosted, own key | one board for all, phone | key must be relay member + maintainer of every repo else ignored; reads every member's issues; bigboi short of memory(INFRA-133) |
| hosted read-only; writes from each browser(NIP-07) | shared board | newapp has no NIP-07; user needs separate browser extension holding key |
hosted read-only board can come later w/o changing core
D-5 stack; rec=Kotlin/JVM; real choice=does core share a language w/ UI
| Option | For | Against |
|---|---|---|
| Kotlin/JVM; HTML from server(rec) | reuses agentsoss tested Nostr code(event format+signing, reconnecting relay client; Apache-2.0); geekinasuit's main Bazel language; matches ticket tool | its relay login signs only w/ key held in-process→pairing(D-6) needs signer interface added in agentsoss|own login; core can't run in browser|Buzz plugin; agentsoss pins Bazel 8.4.2 + rules_kotlin 2.1.9 vs our Bazel 9.1.0; dragging later needs some JS |
| TypeScript throughout(Node+browser; nostr-tools as newapp) | one language for core, UI, later plugin | no geekinasuit repo builds TS under Bazel yet; nothing to reuse; rules_js tests need a recipe |
| Rust(Buzz's crates as git deps) | Buzz's builders + its provider client already written | crates unpublished, pull in its workspace; Buzz pins 2 `nostr` versions; UI still separate |
Kotlin/JS + KMP not usable under Bazel; Rust in browser has no working Bazel example→neither closes the gap
D-6 how does local process log in+publish; rec=pair w/ newapp
| Option | For | Against |
|---|---|---|
| pair w/ newapp(rec) | signs as user; no key on disk | needs newapp; app pairs only w/ wss:// relay, ours=ws:// until TLS enabled; never tried w/ ourrelay's older Buzz(O-1) |
| own key, made relay member | works w/o newapp | readers ignore its changes; infra change to add member |
| user's own key in a file | works w/o newapp | key in plain sight on disk |
3rd=fallback for first increment(only reads); operator owns ourrelay→key already a member; demo's CLI steps use it anyway

§APPROACH
```
waggleboard (one process, on the user's machine)
  core     events in → board state out; schema rules; no input/output
  relay    login, subscribe, publish; signing through a Signer
  signer   Buzz app provider | key file
  api      HTTP JSON on localhost; also the CLI's commands
  ui       HTML pages from the api; a small script later for dragging
```
core: schema reader rules + state table; tests=fixtures(event lists→expected boards); fixtures follow what Buzz CLI+builders write, cited per fixture
relay: fetch per schema(statuses by `e`, revs by `a`); reload on request; live updates later
api: contract UI, CLI, later agent tool use; UI uses nothing else
separation: core knows no relays; relay knows no boards; ui talks only to api(=brief "app, API, UI separate")

§INCREMENT1 read-only board
`waggleboard serve --relay <url> --repo <owner pubkey>:<repo id>`→localhost page, column per state(triage todo in-progress in-review done cancelled), fixed order, card links to issue in Buzz; `waggleboard board`=same as JSON; reload to update
out: writing, links, edits, manual order, live updates, hosting
§DONE
- core covers schema state rules, fixture test each: newest trusted status, lowest id on tie; untrusted ignored; `state` tag only on matching kind; `draft` label at creation; status w/o `a`; status naming another repo
- whole process vs in-process fake relay in `bazel test //...`; agentsoss has one but visible only inside that repo→open it up there|write a small one
- sign-in via provider, or operator's own key if O-1 rules it out
- mutation-checked: breaking tie|trust rule fails a test
- demo given
demo:
1 operator creates test repo on ourrelay w/ Buzz CLI(`buzz repos create`), signed w/ own key; provider refuses repo announcements + no human way found in newapp(only path=agent tool→agent would own it)
2 issues+statuses added w/ Buzz CLI, incl one closed from CLI
3 `waggleboard serve` on operator's machine; ourrelay has TLS by then(O-1)→operator approves pairing in Buzz; else operator's own key, as CLI steps already do(operator owns relay→key is a member); pairing since deferred(roadmap D-6 as amended, D-16)→demo uses key file
4 board shows each issue in its column
5 operator closes another w/ Buzz CLI, reloads→card in cancelled
Buzz CLI signs only w/ key in env(`BUZZ_PRIVATE_KEY`)→steps 1,2,5 use operator's key directly; only step 3 shows no-key-on-disk path; CLI can't write `state` tag + every demo event is operator's→in-progress|in-review columns + ignoring untrusted statuses shown by fixture tests, not demo
likely PRs(each leaves `bazel test //...` green):
1 Kotlin toolchain + agentsoss dep, trivial test→settles R-4
2 core: events→board, w/ fixtures
3 relay access + provider signer, vs a fake relay; incl relay login taking a signer(in agentsoss|here)
4 CLI, HTTP API, HTML board

§TESTING
CI=GitHub Actions, can't reach tailnet→relay tests there use a fake relay only
real-relay tests by hand, before a release + for demo; =schema plan's tests, before any code that writes; narrowed by roadmap D-17: each kind of write waits for tests about what it writes

§NOTDECIDED
in roadmap: which Buzz client operator runs + does it pair w/ ourrelay(O-1), hosting(O-2), tickets on waggleboard(O-3), agents(O-4), Buzz plugin(O-5), channel-limited credentials(O-6), which relay runs schema's tests(O-7); later decisions in roadmap register: O-4 answered(D-14), pairing deferred(D-6 as amended, D-16)
