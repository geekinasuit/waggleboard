# Roadmap

Living document. Started by the [architecture plan](2026-12-11-architecture.md) (#4). Any PR that settles
a decision, answers a question or changes a risk updates this file in the same PR.

## Milestones

Each milestone is a demoable increment with its own ticket and definition of done.

| # | Milestone | Depends on | Status |
|---|---|---|---|
| M1 | Read-only board of one repository, on the user's machine | D-4, D-5, D-6, O-1 | code merged (fb91c5bf); demo pending (#11) |
| M2 | The relay tests a status write needs: the schema's tests 1 and 4 (status part) and the `maintainers` tag | M1's relay access; TLS on our relay for test 4 (D-16) | planned ([route](2026-12-31-route-to-agent-demo.md)) |
| M3 | Change state from the CLI and the board, by a person or an agent: `move`, buttons per state, the trust check, who moved a card; agent setup and how-to. Ends in the agent demo | M2's test 1 and maintainers check to start; all of M2 before `move` publishes; D-14, D-15 | planned ([route](2026-12-31-route-to-agent-demo.md)) |
| M4 | Links and edits: parent, blocked-by, title, body, labels; "what can I pick up"; first the rest of the schema's relay tests 1 and 4 (revisions, and an issue created with links), and tests 2, 3 and 5 | M3; a relay with private-repository hiding (O-7) | planned |
| M5 | Agent access beyond the CLI: an agent tool over the same API | M4 | planned |
| M6 | Manual card order; first the schema's relay test 6 | M3; test 6 passing | planned |
| M7 | Hosting, a Buzz plugin, a tickets backend | O-2, O-3, O-5 | questions only |

## Decision register

| ID | Decision | Status | Where |
|---|---|---|---|
| D-1 | Additions live on the Buzz relay | accepted 2026-12-11 | event schema, decision A |
| D-2 | Links and edits travel as kind 1619 revision events; status events if Buzz starts refusing 1619 | accepted 2026-12-11 | event schema, decision B |
| D-3 | Closing a blocker as "won't do" (1632) unblocks what waits on it | accepted 2026-12-11 | event schema, decision C |
| D-4 | Waggleboard runs on the user's machine first | accepted 2026-12-13 | architecture, D-4 |
| D-5 | Kotlin on the JVM, reusing agents-oss's Nostr code; HTML from the server | accepted 2026-12-13 | architecture, D-5 |
| D-6 | The local process signs in and publishes by pairing with the Buzz app, once that is possible (O-1). Until a later decision it signs with a key file, including after our relay gets TLS (D-16) | accepted 2026-12-13; amended 2026-12-31 | architecture, D-6 |
| D-7 | Bazel 8.4.2, as in agents-oss, until agents-oss and its rules build on Bazel 9 | accepted 2026-12-15 | R-4; #11 |
| D-8 | Maintainers are the `maintainers` tags of the owner's newest announcement of the repository, as the Buzz app reads them; with none, only the owner and each issue's author are trusted | accepted 2026-12-20 | #11, core |
| D-9 | The core verifies every event's id and signature itself and drops failures; it does not rely on the relay layer | accepted 2026-12-20 | #11, core |
| D-10 | Deletions (kind 5) are not read in M1: a deleted issue stays on the board until a later increment | accepted 2026-12-20 | #11, core |
| D-11 | Test fixtures are Kotlin builders copying Buzz's event builders, citing them, signed with fixed test keys | accepted 2026-12-20 | #11, core |
| D-12 | Write strictly compatible, read loosely: the core accepts an event whose id is in either form clients compute (JSON-encoder escaping, as Buzz's libraries do, or NIP-01's literal text, as agency does); a waggleboard writer must sign in the JSON-encoder form. The forms differ only for strings holding a control character below 0x20 other than `\n`, `\r`, `\t`, `\b` and `\f`. When such an event signed in the literal form reaches the reader, Buzz's clients drop it and waggleboard counts it: an issue shows, a status can move a card, and an owner announcement can change which maintainers are trusted. Whether Buzz's relay stores such an event at all is untested | accepted 2026-12-24 | #11, core; geekinasuit/agents-oss#365 |
| D-13 | A card links to its issue as `buzz://issue?id=<issue id>&owner=<owner pubkey>&d=<repo id>`: the form Buzz's CLI prints (block/buzz `crates/buzz-cli/src/links.rs:139-142` at 2d22982c), which the Buzz app opens (buzz-app `src/features/repos/routes.ts:30-70` at c6a701d2). A card gets no link when the app would refuse the repository id (1 to 64 of `[A-Za-z0-9._-]`, not starting with `.`, without `..`). The app's HTTPS form, `<community origin>/open/issue?…`, needs the community's HTTPS origin, which our relay lacks (O-1). The app resolves a link in the community the user has selected, so a link to our relay opens only once the app can save it as a community (O-1) | accepted 2026-12-30 | #11, api and ui |
| D-14 | Agents are trusted by listing their pubkeys in the `maintainers` tag of the repository's announcement (D-8); no schema change. Buzz's CLI has no flag for it, so the owner publishes it with `buzz raw publish --kind 30617`, resending every existing tag. A waggleboard command to add a maintainer is deferred until doing it by hand proves error-prone. Answers O-4 | accepted 2026-12-31 | route to the agent demo |
| D-15 | Waggleboard refuses to publish a state change its readers would ignore: `move` and the board's buttons check the signing key (owner, maintainer or the issue's author) first, and fail with the fix named. A card shows the pubkey and role of the status that put it in its column, and when; no profile names | accepted 2026-12-31 | route to the agent demo |
| D-16 | TLS on our relay at the same host and port, `buzz.geekinasuit.com:3000`, before the agent demo, so the Buzz app can save it as a community; existing `ws://` clients, waggleboard's `--relay` included, move to `wss://`. An infra change. Waggleboard still signs with a key file: pairing (D-6) stays out of scope | accepted 2026-12-31 | route to the agent demo; O-1 |
| D-17 | The agent demo comes before links and edits: M2 is cut to the relay tests a status write needs, M3 takes in M5's CLI slice, M4 and M6 run their own relay tests first. This narrows the architecture plan's rule that all of the schema's relay tests come before any code that writes: each kind of write waits for the tests about what it writes, before it first publishes to a live relay | accepted 2026-12-31 | route to the agent demo; architecture, Testing |
| D-18 | No state for "waiting on a person" for now: In review and To do cover it. One can be added later as a schema addition; a reader that does not know it shows the card as To do. Answers O-8 | accepted 2026-12-31 | O-8 |

## Open questions

- **O-1. Which Buzz client do you run, and when can it pair with our relay?** The credential provider
  exists only in the new Buzz app (block/buzz-app). That app saves only `wss://` or `https://`
  communities (`src/features/communities/destination.ts`), and pairing refuses a relay that is not a
  saved community (`credential_service/pairing.rs`). Our relay is `ws://`, with TLS designed but not
  enabled (infra `docs/buzz-relay-admin.md`). So pairing needs TLS on our relay at the same host and port,
  `buzz.geekinasuit.com:3000`: a different address would start a new, empty community. Whether the app
  then works with our relay's Buzz from 2026-09-19 is also unknown. Until both are settled, M1 uses the
  operator's own key. TLS is chosen (D-16); this stays open until it is live and the app is shown to
  work with our relay.
- **O-2. Hosting.** Is a shared, hosted board wanted, and where? bigboi is short of memory (INFRA-133).
  A hosted board needs its own relay member key and can read every repository on our relay.
- **O-3. geekinasuit's tickets on waggleboard.** The ticket tool's backends need a compare-and-swap
  version for each write. A relay cannot enforce one, the same as GitHub, whose version check is
  advisory. Worth doing after M4, if at all.
- **O-4. Agents.** Answered by D-14: agents are listed as maintainers. (The alternative was a schema
  rule trusting the agents of trusted owners, Buzz's NIP-OA `auth` tag, which other clients would not
  follow.)
- **O-5. A Buzz app plugin.** It could show a board inside Buzz. The plugin API is a preview, plugins
  are not sandboxed, they can only read, and the app stops showing an issue at 500 related events,
  which includes our revisions.
- **O-6. Channel-limited credentials.** The schema's tests include one for these. At both revisions,
  every NIP-42 login gets every scope (`buzz-auth/src/lib.rs`), so the test is probably moot. Whether
  some other path issues narrower tokens is unchecked.
- **O-7. Which relay runs M4's relay tests?** The schema's test 2 needs private-repository hiding, which our relay's
  Buzz from 2026-09-19 lacks; it arrived on 2026-12-09. Either upgrade geekinasuit's relay (an infra
  change), or run those tests on a throwaway relay at a newer Buzz. A throwaway relay shows only that
  the schema works on newer Buzz: revisions on our relay also need its upgrade, because its Buzz
  fetches by `a` unreliably (R-9). (Before D-17 cut M2 to the status tests, this was M2's question.)
- **O-8. A state for "waiting on a person"?** Answered by D-18: not for now. (A ticket may need a
  review, a clarification, or an action only a person can take; In review covers part of it. Deferring
  is cheap: a reader that does not know a state shows a kind 1630 status's card as To do (schema,
  Workflow states; the core's `stateOf`).)

## Risks

- **R-1. Our relay and the research differ.** The schema was checked against Buzz from December, our
  relay runs Buzz from September. Kind 1619 is accepted in both; anything else the schema relies on
  is checked again before the write that depends on it: status writes in M2, revisions in M4, order in
  M6.
- **R-2. Buzz may refuse kind 1619 later.** Fallback is status events (D-2).
- **R-3. The credential provider is young.** It is desktop-only and has no Windows support. Its spec
  lets it ask the user about sensitive kinds; the app refuses them without asking.
- **R-4. agents-oss's versions differ from ours.** Partly settled: M1's first pull request found that
  the agents-oss dependency does not build on Bazel 9.1.0, for two reasons. The rules_android 0.6.4
  that rules_kotlin and rules_jvm_external pull in needs a repository Bazel 9 removed; and with a newer
  rules_android, agents-oss's own build fails, because it uses the native `java_test`, which Bazel 9
  dropped. So waggleboard uses agents-oss's Bazel 8.4.2 (D-7). Still open: logging in through the Buzz
  app's signer. agents-oss's `RelayConnection` (v0.3.0) signs the NIP-42 login only with a key it holds,
  and has no signer interface on purpose (its rule A4-7, in `RelayConfig`'s documentation). So pairing
  (D-6) needs a login written in waggleboard, or a change agents-oss would have to agree to. M1's relay
  access logs in with the operator's key, read from a file.
- **R-5. CI cannot reach the relay.** Real-relay tests are manual.
- **R-6. Buzz's issue work has stopped upstream.** The new Buzz app only reads issues, so waggleboard
  becomes the main way to change them, and Buzz may change underneath it.
- **R-7. No private-repository hiding on our relay.** Every member reads every repository's issues
  until the relay is upgraded, and the schema's private-repository test (now M4's) cannot run there
  (O-7).
- **R-8. A failed query looks complete.** Buzz answers a query its database failed with EOSE, as if the
  page were complete (`handlers/req.rs` at ef2aa1ae). The reader fails when the owner's announcement is
  missing, which catches that for its first query. A later failed query goes unseen: a failed status
  query reads as "no statuses", and the board shows cards in their earlier columns with no error; a
  failed issue query or later page reads as fewer issues.
- **R-9. Our relay's Buzz matches most tag filters after cutting a page.** At ef2aa1ae, the Buzz of
  2026-09-19 our relay runs, the query includes `#e`, a single `#p`, and `#d` when every kind is
  30000–39999 (`filter_to_query_params` in `handlers/req.rs`); every other tag, `#a` among them, is
  matched on the page already cut. A REQ by `#a` can come back short or empty while older matching
  events are stored. Buzz at a40d5ead (December) puts `#a` in the query too, so upgrading the relay
  (O-7) lifts this. Until then the reader asks for every issue on the relay and keeps the
  repository's, which costs more as the relay holds more issues (and a read that cannot finish within
  its deadline, 30 seconds by default, fails), and the event schema's rule to fetch
  revisions by `a`, and its relay test 5, meet the same limit. On either version, any member can make
  every read fail by publishing a page's worth (1,000) of issues within two adjacent seconds, which
  `until` cannot page past.
