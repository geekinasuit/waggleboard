# waggleboard

Issue tracking for Buzz and Nostr: an open-source app with its own API and UI, built on the
NIP-34 issue events Buzz already uses, so issues stay visible in Buzz Desktop and other NIP-34
clients. It adds what Buzz's issues lack today: edits, parent/child and blocked-by
relationships, workflow states, and a board.

Status: early. The plans are in [thoughts/shared/plans](thoughts/shared/plans), and work on the first
increment, a read-only board, has started (#11).

Build and test with Bazel ([bazelisk](https://github.com/bazelbuild/bazelisk) recommended):

```
bazel test //...
```

- Founding brief: [docs/brief.md](docs/brief.md)
- Contributor and agent guide: [AGENTS.md](AGENTS.md)
- Tickets: [GitHub issues](https://github.com/geekinasuit/waggleboard/issues)

Licensed under the Apache License 2.0; see [LICENSE](LICENSE).
