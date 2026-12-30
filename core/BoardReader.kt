package com.geekinasuit.waggleboard.core

import com.geekinasuit.agency.nostr.NostrEvent
import com.geekinasuit.agency.nostr.verify

/**
 * Builds the board of one repository from the events fetched for it: the event schema plan's reader
 * rules (thoughts/shared/plans/2026-12-10-event-schema.md, §EVENT reader rules, §TRUST, §STATES,
 * §ORDER). Where the plan follows the Buzz app (block/buzz-app 1833c8e9), so does this, as cited below.
 *
 * Takes events in any order and with duplicates; reads no network and no clock. Before anything else
 * it drops events the Buzz app's parser would refuse ([buzzParses]) and events whose signature does
 * not verify over their id, so no rule below trusts a pubkey that did not sign. The id may be either
 * of the two forms clients compute: the JSON-encoder form Buzz uses ([BuzzEventId]), or NIP-01's
 * literal form, which agency computes. They differ only for strings holding a control character
 * below 0x20 other than `\n`, `\r`, `\t`, `\b` and `\f`, which both forms escape the same way; Buzz drops the literal form of such an event, and
 * this reads it. Accepting both cannot make one signed id stand for two events: literal text never
 * holds a `\u` escape and JSON-encoder text never holds a raw control character, so a text valid in
 * both forms decodes to the same fields. Neither form gives an id to a string holding an unpaired
 * surrogate (agency's refuses to encode it rather than writing `?`), so no text stands for another
 * that way either. Events this does not understand are ignored.
 */
object BoardReader {
  fun read(repo: RepoAddress, events: Collection<NostrEvent>): Board {
    val verified = events.filter(::accepts).distinctBy { it.id }
    val trustedForRepo = setOf(repo.owner) + maintainers(repo, verified)
    val statuses = verified.filter { it.kind in STATUS_KINDS }

    val cards =
      verified
        .filter { it.kind == ISSUE_KIND && repo.coordinate in it.values("a") }
        .map { issue ->
          val trusted = trustedForRepo + issue.pubkey
          val latest =
            statuses
              .filter { it.pubkey in trusted && belongsTo(it, issue, repo) }
              .reduceOrNull(::newer)
          Card(issue.id, issue.pubkey, issue.createdAt, title(issue), latest?.let(::stateOf) ?: initialState(issue))
        }

    val byState = cards.groupBy { it.state }
    return Board(repo, State.entries.associateWith { state -> byState[state].orEmpty().sortedWith(BOARD_ORDER) })
  }

  /**
   * The maintainers the owner's newest announcement of [repo] ([RepoAddress.isAnnouncedBy]) names:
   * every value after the tag name in every `maintainers` tag that looks like a pubkey. The Buzz app
   * reads them the same way (src/features/repos/destinations.ts), newest announcement winning.
   */
  private fun maintainers(repo: RepoAddress, events: List<NostrEvent>): Set<String> {
    val announcement = events.filter(repo::isAnnouncedBy).reduceOrNull(::newer) ?: return emptySet()
    return announcement.tags
      .filter { it.firstOrNull() == "maintainers" }
      .flatMap { it.drop(1) }
      .filter { PUBKEY.matches(it) }
      .toSet()
  }

  /**
   * Whether [status] is about [issue] in [repo]: exactly one `e` tag marked `root`, naming the issue, and
   * no `a` tag naming anything but this repository. A status without an `a` tag counts; Buzz's CLI
   * writes one without its repository flags. Schema reader rule 2.
   */
  private fun belongsTo(status: NostrEvent, issue: NostrEvent, repo: RepoAddress): Boolean {
    val roots = status.tags.filter { it.size >= 4 && it[0] == "e" && it[3] == "root" }
    // Every raw `a` tag, as the Buzz app checks them: a bare ["a"] names no repository, so it fails.
    val aTags = status.tags.filter { it.firstOrNull() == "a" }
    return roots.size == 1 && roots[0][1] == issue.id && aTags.all { it.getOrNull(1) == repo.coordinate }
  }

  /**
   * The column a status puts its issue in: the last usable `["wb","state",…]` tag, if its state is
   * published as this status's kind; otherwise the kind's own state (schema §STATES).
   */
  private fun stateOf(status: NostrEvent): State {
    val tagged =
      status.tags
        .filter { it.size >= 3 && it[0] == "wb" && it[1] == "state" }
        .mapNotNull { State.fromTagValue(it[2]) }
        .lastOrNull { it.published == status.kind }
    return tagged ?: KIND_STATE.getValue(status.kind)
  }

  /** With no status: triage if the issue was created with the label `draft` in any case, else todo. */
  private fun initialState(issue: NostrEvent): State =
    if (issue.values("t").any { it.equals("draft", ignoreCase = true) }) State.TRIAGE else State.TODO

  /** The `subject` tag; without one, the first non-blank line of the body. */
  private fun title(issue: NostrEvent): String =
    issue.values("subject").firstOrNull()
      ?: issue.content.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
      ?: ""

  /** Later `created_at` wins; on a tie the lower id, so arrival order cannot change the result. As the
   * Buzz app's `newer` (src/features/relay/events.ts). */
  private fun newer(current: NostrEvent, candidate: NostrEvent): NostrEvent =
    if (candidate.createdAt > current.createdAt || (candidate.createdAt == current.createdAt && candidate.id < current.id)) {
      candidate
    } else {
      current
    }

  /**
   * Whether [read] would find [repo] announced in [events]: an event it accepts that
   * [RepoAddress.isAnnouncedBy]. A board read without one has no maintainers and may be of a
   * repository that is not there.
   */
  fun isAnnounced(repo: RepoAddress, events: Collection<NostrEvent>): Boolean =
    events.any { accepts(it) && repo.isAnnouncedBy(it) }

  /** Whether [read] uses [event] at all: Buzz's parser takes it and its signature verifies. */
  private fun accepts(event: NostrEvent): Boolean = buzzParses(event) && (BuzzEventId.verifies(event) || event.verify())

  /**
   * Whether the Buzz app's event parser accepts [event] (`wireEvent`, src/features/relay/events.ts): a
   * `created_at` that is a non-negative JavaScript safe integer, a kind from 0 to 65535, and an id,
   * pubkey and signature in lowercase hex. The parser's checks on JSON types are met by [NostrEvent]'s
   * own. agency's signature check decodes uppercase hex, and an id covers any `created_at`, so without this check the
   * board could show what Buzz drops.
   */
  private fun buzzParses(event: NostrEvent): Boolean =
    event.createdAt in 0..MAX_SAFE_INTEGER &&
      event.kind in 0..65535 &&
      LOWER_HEX_64.matches(event.id) &&
      LOWER_HEX_64.matches(event.pubkey) &&
      LOWER_HEX_128.matches(event.sig)

  /** The second element of each tag named [name], leaving out missing and empty ones, as the Buzz
   * app's `values` (src/features/repos/destinations.ts). */
  private fun NostrEvent.values(name: String): List<String> =
    tags.filter { it.size >= 2 && it[0] == name && it[1].isNotEmpty() }.map { it[1] }

  private const val ISSUE_KIND = Kinds.ISSUE
  private val KIND_STATE =
    mapOf(Kinds.OPEN to State.TODO, Kinds.RESOLVED to State.DONE, Kinds.CLOSED to State.CANCELLED, Kinds.DRAFT to State.TRIAGE)
  private val STATUS_KINDS = Kinds.STATUSES.toSet()

  /** JavaScript's `Number.MAX_SAFE_INTEGER`, the largest `created_at` the Buzz app accepts. */
  private const val MAX_SAFE_INTEGER = 9_007_199_254_740_991L

  private val LOWER_HEX_64 = Regex("^[0-9a-f]{64}$")
  private val LOWER_HEX_128 = Regex("^[0-9a-f]{128}$")

  /** Pubkeys as the Buzz app accepts them in `maintainers` (`entityHex`, src/features/repos/routes.ts).
   * An uppercase one passes but can never match a signer, as in Buzz. */
  private val PUBKEY = Regex("^[0-9a-fA-F]{64}$")

  /** Schema §ORDER: oldest first, then lower id. */
  private val BOARD_ORDER = compareBy<Card>({ it.createdAt }, { it.issueId })
}
