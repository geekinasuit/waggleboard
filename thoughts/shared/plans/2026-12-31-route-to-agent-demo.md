# Route to the agent demo: an agent and a person share one board

Plan, 2026-12-31. Status: accepted by the operator 2026-12-31. Base: main at fb91c5bf (all of M1's code
merged; its demo pending, #11).

It names the first point at which waggleboard does something real for two kinds of user, and the
shortest route there. It re-cuts the roadmap's M2, M3 and M5; the [roadmap](roadmap.md) records the
decisions (D-14 to D-17).

## The target

On geekinasuit's relay, in a throwaway repository the operator owns:

1. The operator files a few issues with Buzz's CLI.
2. An agent (a Claude Code session) with its own key, listed as a maintainer of the repository, runs
   waggleboard's CLI (each command with its relay, repository and key-file flags): `waggleboard board`
   to see the work, then `waggleboard move <issue> in-progress`, later `in-review`.
3. The operator has `waggleboard serve` open in a browser and sees the card move on reload. People move
   cards too, from the page (a button per state, no dragging yet) or the CLI: for example when a ticket
   needs a review, a clarification, or an action only a person can take. Each card shows who moved it
   last, and when.
4. The same issues show the matching status in the Buzz app on our relay, now over `wss://`, so
   nothing is private to waggleboard. The app has four statuses (Draft, Open, Done, Closed), so To do,
   In progress and In review all show there as Open.

What it proves: the write path works on a real relay; an agent and a person share one board; the
additions degrade cleanly in Buzz (brief, Constraints).

Not in it: links and edits (M4), "what can I pick up" (needs blocked-by, M4), dragging, live updates,
pairing with the Buzz app's signer (D-6 stays on key files), private repositories (O-7), manual order
(M6).

## Decisions taken for this route

- **Agent trust (answers O-4; D-14).** The agent's pubkey goes in the `maintainers` tag of the
  repository's announcement, which the core already reads (D-8). No schema change. A maintainer may
  change anything on every issue of the repository (schema, Who may change what): every status now,
  and titles, bodies and links once M4 lands. So list an agent only on a repository it may fully edit;
  for the demo, a throwaway one. Buzz's CLI has no flag for that tag; the owner publishes it once with
  `buzz raw publish --kind 30617`, resending every existing tag, since an addressable event replaces
  the whole stored one. A waggleboard command that adds a maintainer and keeps the other tags is
  deferred until doing it by hand proves error-prone.
- **No silently ignored move (D-15).** Readers ignore a status from a key that is not the owner, a
  maintainer or the issue's author. So `move`, and the page's buttons, check the signing key against the
  same rule before publishing, and refuse with a message naming the fix (ask the owner to list the key)
  and a non-zero exit.
- **Who moved it (D-15).** A card shows the pubkey and role (owner, maintainer, author) of the status
  that put it in its column, and its time. Profile names are not looked up.
- **TLS on our relay (step toward O-1; D-16).** The demo's Buzz-app half needs `wss://`, because the
  app saves only `wss://` and `https://` communities. TLS goes on at the same host and port,
  `buzz.geekinasuit.com:3000`, since a new address would be a new, empty community. That is an infra
  change: existing `ws://` clients, waggleboard's `--relay` included, move to `wss://` with it. O-1
  stays open until the app is shown to work with our relay's Buzz of 2026-09-19. Waggleboard keeps
  signing with a key file; pairing (D-6) is deferred.
- **Milestones re-cut (D-17).** See the roadmap's milestone table.

## Live tests before code that writes

The architecture plan (Testing) puts all of the schema plan's relay tests before any code that writes.
This route narrows that rule (D-17): **each kind of write waits for the relay tests about what it
writes, and code that writes waits for them before it first publishes to a live relay.** Status writes
wait for tests 1 and 4 (status part) and the maintainers check below; links and edits (M4) wait for
the rest of tests 1 and 4 (revisions, and an issue created with links) and for tests 2, 3 and 5;
manual order (M6) waits for test 6. The status writer and publish code (steps 6 and 7) are tested
only against fixtures and the fake relay, so they may be built after test 1; `move` (step 8) is the
first code that publishes live, and waits for all of the probe.

The probe needs no throwaway publisher: Buzz's CLI publishes any kind with
`buzz raw publish --kind <k> --tag <json> …`, signed with its own key (block/buzz `crates/buzz-cli`,
`RawCmd::Publish`). Whether it accepts kinds 1630–1633 with a `wb` tag is checked as the probe's
first act; if it does not, the probe falls back to a test-only publisher.

The probe runs the schema plan's "Before writing" tests that a status write depends on:

- **Test 1, status part.** The relay accepts statuses carrying `["wb","state",…]` and returns them
  unchanged. Needs no TLS. Gates the writer (step 6).
- **The `maintainers` tag, waggleboard's half.** On the demo repository, list the agent's key as above,
  publish a status signed by it, and confirm waggleboard's reader trusts it. That tag stays for the
  demo. Needs no TLS, but needs the agent's key and its relay membership first (step 4a's
  prerequisites, below). Gates the rest of agent setup (step 9).
- **Test 4, status part, and the Buzz app's half of the maintainers check.** The Buzz app shows the
  matching Draft / Open / Done / Closed, including for a status signed by the listed maintainer. Needs
  TLS. Gates `move` and the page's buttons (step 8).

Per the schema plan, a failure of test 1 reopens decisions A and B (D-1, D-2); a failure of test 4
reopens B. The rest of tests 1 and 4 (revisions, and an issue created with links) and tests 2, 3 and 5
go to M4; test 6 to M6. Results go in `thoughts/shared/research/`.

## Route

Each step leaves `bazel test //...` green.

| # | Step | Kind | Depends on |
|---|------|------|------------|
| 1 | M1: `serve`, HTTP API, HTML board, card link to Buzz | done (fb91c5bf) | – |
| 2 | M1 demo with the operator; close #11 | demo | 1 |
| 3 | TLS on our relay at `buzz.geekinasuit.com:3000`; clients moved to `wss://` | infra PR, operator-run | 2, or the demo moved to `wss://` |
| 4a | Probe: test 1 and waggleboard's half of the maintainers check. First, the agent's key and its relay membership (operator-run) | manual + research PR | – |
| 4b | Probe: test 4 and the Buzz app's half of the maintainers check, with 4a's key and status | manual + research PR | 3, 4a |
| 5 | Write-path plan: status builder, publish, `move`, POST, page buttons, trust check, actor on card | plan PR | 4a, O-8 |
| 6 | Status writer in core: kinds 1630–1633 with the `wb` state tag, signed in the JSON-encoder id form (D-12); fixture-tested and read back by the core | PR | 5 |
| 7 | Publish in relay: send, wait for the relay's OK, fail loudly on refusal; fake-relay tests | PR | 6 |
| 8 | `waggleboard move`, POST on the API, buttons on the card, the trust check, actor on the card; whole-process test against the fake relay | PR | 7, 4b |
| 9 | Agent setup: the agent's key file where its session can read it (the tag is already set by 4a); a short agent how-to (commands, exit codes, the board's JSON) | ops + doc PR | 4a |
| 10 | The agent demo | demo | 8, 9 |

Steps 2 and 4a can run in parallel, as can 6–7 and 9. Step 3 changes the relay's address scheme for
every client, so it lands after the M1 demo, or the demo uses `wss://`.

## For the write-path plan (step 5)

Requirements it must meet or explicitly decline:

- **A move that passes the trust check can still lose.** `move` dates its status by the schema's writer
  rule 5: now, or one second after the newest trusted status, whichever is later. A status published
  at the same moment by someone else can still win (newest `created_at`, then lowest id), so `move` also
  reads back and fails loudly when its status did not win.
- **POST on `serve` signs with the key `serve` was started with.** Local programs are not guarded
  (BoardServer's own documentation), so an agent on the same machine could move cards as the operator,
  and the card would name the operator. Address it, or accept it in writing.
- **O-8, a state for "waiting on a person".** Answer it before this plan, since a new state is a
  schema addition.

## Risks on this route

- R-1: our relay's Buzz of 2026-09-19 may treat statuses differently from the December Buzz the schema
  was checked against; step 4 is where that shows.
- R-6: Buzz upstream may change status handling underneath us.
- R-8: a failed status query reads as "no statuses"; during the demo a card could sit in an earlier
  column with no error. Known, not fixed on this route.
- R-7: every relay member can read the demo repository. Use a throwaway one.
- The TLS change touches every client of our relay at once (step 3).
