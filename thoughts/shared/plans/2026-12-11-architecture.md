# Architecture, stack and first increment

Plan for [#4](https://github.com/geekinasuit/waggleboard/issues/4), 2026-12-11. The operator accepted
D-4 to D-6 as recommended on 2026-12-13. It starts the [roadmap](roadmap.md), which holds the milestones and the registers of
decisions (D-n), open questions (O-n) and risks (R-n). The event schema is
[2026-12-10-event-schema.md](2026-12-10-event-schema.md); this plan does not change it.

## Summary

1. **Waggleboard runs on the user's machine first.** A local process signs in to the relay and
   publishes through the Buzz app, as the user. A hosted service could only read, or would need its
   own key, which readers do not trust.
2. **The core is pure.** It turns a list of events into board state and does no input or output. It
   is tested without a relay, which is what CI can run.
3. **Recommended stack: Kotlin on the JVM,** reusing geekinasuit's existing Nostr code, with HTML
   rendered by the server. TypeScript throughout is the main alternative.
4. **First increment: a read-only board** of one repository on geekinasuit's relay, in a browser on
   localhost. A card moves when its issue's status changes in Buzz.
5. **Nothing has been run against a relay.** What is known comes from reading Buzz's code and
   geekinasuit's infra repo.

## What constrains the design

Each is from source; the research agents' notes are not in the repo, so references point at the code.

- **Every read needs a relay login.** Buzz's relay refuses a subscription until the client completes
  NIP-42 AUTH (block/buzz `crates/buzz-relay/src/handlers/req.rs`). On a members-only relay the key
  must also be a member.
- **geekinasuit's relay is members-only and on the tailnet.** It runs on bigboi, is reachable only by
  the operator's devices, and pins Buzz at `ef2aa1ae` (2026-09-19). Its members are the operator and
  one agent key (infra `docs/buzz-relay-admin.md`, `machines/bigboi/units/buzz-relay.yml`).
- **That Buzz revision accepts kind 1619** like an issue (`ingest.rs` at `ef2aa1ae`), so decision D-2
  holds there. **It has no private-repository hiding:** `git_visibility.rs` came later. On this relay,
  every member can read every repository's issues.
- **A local program can sign as the user through the Buzz app.** The app's credential provider takes
  requests on `127.0.0.1` from a program the user pairs in Buzz. It signs relay logins (22242), HTTP
  logins (27235), and kinds 1619, 1621, 1630 to 1633 and 30078, with no prompt. It refuses deletion
  (5), comments (1) and repository announcements (30617) (block/buzz-app
  `src-tauri/src/credential_service/policy.rs`; block/buzz `docs/local-credential-provider.md`).
- **A browser cannot use it.** The provider refuses any request with an `Origin` header, so a web page
  must go through a local process.
- **Readers trust only the author, the owner and listed maintainers** (schema plan, Trust). Anything
  waggleboard signs with a key of its own is ignored unless that key is a maintainer.
- **Agents sign as themselves.** An agent the Buzz app launches gets its own key through the provider,
  never its owner's. Its state changes count only if it is a maintainer.
- **The UI is JavaScript whatever the core is.** A browser board needs it for dragging cards, and a Buzz
  app plugin is a single `plugin.js` using React.

## Decisions for the operator

These are D-4 to D-6 in the roadmap. D-1 to D-3 are the schema decisions you accepted on 2026-12-11.

**D-4. Where does waggleboard run?** Recommended: on the user's machine.

| Option | For | Against |
|---|---|---|
| Local process (recommended) | signs as the user, so its changes are trusted; needs no new key or relay member; works with a private repository | one per user; needs the Buzz app running and paired; no Windows support in the provider |
| Hosted service with its own key | one board for everyone, reachable from a phone | key must be a relay member and a maintainer of every repository, or its changes are ignored; it can read every member's issues; runs on bigboi, already short of memory (INFRA-133) |
| Hosted, read-only; writes from each user's browser (NIP-07) | shared board | Buzz app has no NIP-07; the user needs a separate browser extension holding their key |

A hosted read-only board can come later without changing the core.

**D-5. Which stack?** Recommended: Kotlin on the JVM. The real choice is whether the core shares a
language with the UI.

| Option | For | Against |
|---|---|---|
| Kotlin/JVM; HTML from the server (recommended) | reuses agents-oss's tested Nostr code (event format and signing, a reconnecting relay client; Apache-2.0); geekinasuit's main Bazel language; matches the ticket tool | its relay login signs only with a key held in the process, so pairing with Buzz (D-6) needs a signer interface added in agents-oss or a login of our own; core cannot run in a browser or a Buzz plugin; agents-oss pins Bazel 8.4.2 and rules_kotlin 2.1.9, against our Bazel 9.1.0; dragging cards later needs some JavaScript |
| TypeScript throughout (Node and browser; nostr-tools, as the Buzz app uses) | one language for core, UI and a later plugin | no geekinasuit repo builds TypeScript under Bazel yet; nothing to reuse; rules_js tests need a recipe |
| Rust (Buzz's own crates as git dependencies) | Buzz's event builders and its credential-provider client already written | Buzz's crates are unpublished and pull in its workspace; Buzz pins two `nostr` versions; the UI is still separate |

Kotlin/JS and Kotlin Multiplatform are not usable under Bazel, and Rust in the browser has no working
Bazel example, so neither closes the gap.

**D-6. How does the local process sign in and publish?** Recommended: pair with the Buzz app.

| Option | For | Against |
|---|---|---|
| Pair with the Buzz app (recommended) | signs as the user; no key on disk | needs the Buzz app; the app pairs only with a `wss://` relay, and ours is `ws://` until TLS is enabled; never tried with our relay's older Buzz (O-1) |
| A key of its own, made a relay member | works without the Buzz app | readers ignore its changes; an infra change to add the member |
| The user's own key in a file | works without the Buzz app | a key in plain sight on disk |

The third is the fallback for the first increment, which only reads. The operator owns our relay, so
their key is already a member, and the demo's CLI steps use it anyway.

## Shape

```
waggleboard (one process, on the user's machine)
  core     events in → board state out; schema rules; no input/output
  relay    login, subscribe, publish; signing through a Signer
  signer   Buzz app provider | key file
  api      HTTP JSON on localhost; also the CLI's commands
  ui       HTML pages from the api; a small script later for dragging
```

- **core** implements the schema plan's reader rules and state table. Its tests are fixtures: lists of
  events, expected boards. Fixtures follow what Buzz's CLI and builders write, cited per fixture.
- **relay** fetches by the schema's rules: statuses by `e`, revisions by `a`. It reloads on request;
  live updates come later.
- **api** is the contract the UI, the CLI and later an agent tool use. The UI uses nothing else.
- **Separation:** core knows nothing of relays; relay knows nothing of boards; ui talks only to api.
  This is the brief's "app, API and UI stay separate".

## First increment: read-only board

**What it is.** `waggleboard serve --relay <url> --repo <owner pubkey>:<repo id>` serves a page on
localhost with a column per state (triage, todo, in progress, in review, done, cancelled), cards in
the fixed order, and a link from each card to its issue in Buzz. `waggleboard board` prints the same
board as JSON. Reload to update.

**Out of scope:** writing anything, links, edits, manual order, live updates, hosting.

**Definition of done**

- The core covers the schema's state rules, each with a fixture test: newest trusted status wins,
  lowest id on a tie; untrusted statuses ignored; the `state` tag used only on a matching kind; the
  `draft` label at creation; a status without an `a` tag; a status naming another repository.
- A test runs the whole process against an in-process fake relay in `bazel test //...`. agents-oss has
  one, but it is visible only inside that repository: either open it up there or write a small one.
- Sign-in works through the Buzz app's provider, or the operator's own key if O-1 rules it out.
- Mutation-checked: breaking the tie rule or the trust rule fails a test.
- The demo below has been given.

**Demo**

1. The operator creates a test repository on geekinasuit's relay with Buzz's CLI (`buzz repos create`),
   signed with their own key. The Buzz app's signer refuses repository announcements, and no way was
   found for a person to create one in the app; its only path is an agent tool, which would make the
   agent the owner.
2. Issues and statuses are added with Buzz's CLI, including one closed from the CLI.
3. `waggleboard serve` runs on the operator's machine. If our relay has TLS by then (O-1), the operator
   approves the pairing in Buzz. Otherwise it runs with the operator's own key, as the CLI steps already
   do; the operator owns the relay, so that key is a member. (Pairing has since been deferred: the
   roadmap's D-6, as amended, and D-16. The demo uses the key file.)
4. The board shows each issue in its column.
5. The operator closes another issue with Buzz's CLI and reloads: its card is in `cancelled`.

Buzz's CLI signs only with a key in its environment (`BUZZ_PRIVATE_KEY`), so steps 1, 2 and 5 use the
operator's key directly; only step 3 shows the path with no key on disk. The CLI cannot write the
`state` tag, and every demo event is the operator's, so the in-progress and in-review columns and the
rule ignoring untrusted statuses are shown by the fixture tests, not the demo.

**Likely pull requests.** Each leaves `bazel test //...` green:

1. Kotlin toolchain and the agents-oss dependency, with a trivial test. This settles R-4.
2. Core: events to board, with the fixtures.
3. Relay access and the provider signer, tested against a fake relay. Includes a relay login that
   takes a signer, in agents-oss or here.
4. CLI, HTTP API and HTML board.

## Testing

- CI is GitHub Actions and cannot reach the tailnet. Relay tests there use a fake relay only.
- Tests against a real relay are run by hand, before a release and for the demo. They are the schema
  plan's tests and come before any code that writes. Narrowed by the roadmap's D-17: each kind of write
  waits for the tests about what it writes.

## Not decided here

Questions for the operator are in the roadmap: which Buzz client you run and whether it pairs with our
relay (O-1), hosting (O-2), tickets on waggleboard (O-3), agents (O-4), a Buzz plugin (O-5),
channel-limited credentials (O-6) and which relay runs the schema's tests (O-7). Later decisions are in the
roadmap's register: O-4 is answered (D-14), and pairing is deferred (D-6 as amended, D-16).
