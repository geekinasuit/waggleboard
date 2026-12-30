package com.geekinasuit.waggleboard.relay

import com.geekinasuit.agency.nostr.AuthResult
import com.geekinasuit.agency.nostr.ConnectResult
import com.geekinasuit.agency.nostr.NostrEvent
import com.geekinasuit.agency.nostr.NostrFilter
import com.geekinasuit.agency.nostr.RelayConfig
import com.geekinasuit.agency.nostr.RelayConnection
import com.geekinasuit.agency.nostr.RelayMessage
import com.geekinasuit.agency.nostr.SecretKeyHex
import com.geekinasuit.agency.nostr.SubscribeResult
import com.geekinasuit.agency.nostr.UntilPager
import com.geekinasuit.waggleboard.core.BoardReader
import com.geekinasuit.waggleboard.core.Kinds
import com.geekinasuit.waggleboard.core.RepoAddress
import java.time.Duration
import java.time.Instant

/**
 * Reads the events a board of one repository is built from, from a Buzz relay: the owner's
 * announcement of the repository, its issues, and their statuses. It returns every one the relay gives
 * or says why it could not, with one gap it cannot see, below: a query Buzz's database failed. It
 * decides nothing about the events: the core checks every one (roadmap D-9).
 *
 * Each [read] opens one connection and logs in (NIP-42) with a key from [key], called once per read:
 * agency's connection zeroes its key when it closes, so a key is never used twice. Until waggleboard
 * can sign through the Buzz app that key is the operator's own, read from a file ([KeyFile]; roadmap
 * D-6).
 *
 * What it asks for, as Buzz's relay answers at block/buzz ef2aa1ae, the Buzz of 2026-09-19 that our
 * relay runs (crates/buzz-relay/src/handlers/req.rs, `filter_to_query_params`;
 * crates/buzz-db/src/store/event.rs):
 * - announcements (30617) by `#d`, which Buzz queries on for those kinds;
 * - every issue (1621) on the relay, keeping those whose `a` tag names the repository. That Buzz
 *   matches `#a` only on the page it has already cut, so asking by `#a` can return a short or empty
 *   page while older issues of the repository are stored, and the walk would end without them. Buzz
 *   at a40d5ead (December 2026) queries on `#a` too; reading every issue is correct on both, and costs
 *   more only on the older one (roadmap R-9);
 * - statuses (1630–1633) by `#e`, [idsPerFilter] issues at a time. Not by `#a`: Buzz's CLI writes
 *   statuses without one.
 *
 * Each REQ carries one filter with a `limit` of [pageSize], Buzz's page cap, and is walked back with
 * `until` ([UntilPager]) until a page gets no lower. A walk that cannot get past a full page, which
 * [pageSize] events stamped in one second or two adjacent ones cause, fails the read. So does a CLOSED, a refused login, a
 * dropped connection, or not finishing within [timeout].
 *
 * Buzz answers a query its database failed with EOSE, as if the page were complete. A read with no
 * announcement from the owner fails, which catches that for the first query. A later query that fails
 * goes unseen: a failed issue query reads as "no issues", a failed status query as "no statuses", a
 * failed later page as the end of the walk (roadmap R-8).
 *
 * Buzz also checks channel access and some kinds' visibility. At ef2aa1ae it checks channel access
 * before the cut, and none of the kinds it checks after the cut is one asked for here; it has no
 * private-repository filter. At a40d5ead that filter (crates/buzz-db/src/store/git_visibility.rs) is
 * part of the query, before the cut. So none of these checks shortens a page.
 */
class RelayReader(
  private val relayUrl: String,
  private val key: () -> SecretKeyHex,
  private val timeout: Duration = Duration.ofSeconds(30),
  private val pageSize: Int = BUZZ_PAGE_CAP,
  private val idsPerFilter: Int = IDS_PER_FILTER,
) {
  init {
    require(relayUrl.startsWith("ws://") || relayUrl.startsWith("wss://")) { "a relay URL starts ws:// or wss://, was '$relayUrl'" }
    // Above Buzz's cap, a page Buzz cut to the cap looks short, and a walk stalled on it reads as done.
    require(pageSize in 1..BUZZ_PAGE_CAP) { "a page holds 1 to $BUZZ_PAGE_CAP events (Buzz's cap), was $pageSize" }
    require(idsPerFilter >= 1) { "a filter must name at least one issue, was $idsPerFilter" }
  }

  /** What a [read] got. */
  sealed interface Read {
    /** Every event the relay gave, each once, in no particular order; see the class for what that can miss. */
    data class Events(val events: List<NostrEvent>) : Read

    /** Nothing usable came back; [reason] says why, with any relay text cut short and made printable. */
    data class Failed(val reason: String) : Read
  }

  fun read(repo: RepoAddress): Read {
    val deadline = Instant.now().plus(timeout)
    val secret =
      try {
        key()
      } catch (e: Exception) {
        return Read.Failed("could not read the key: ${e.message ?: e.javaClass.simpleName}")
      }
    val connection =
      try {
        RelayConnection(RelayConfig(relayUrl, secret))
      } catch (e: RuntimeException) {
        secret.clear()
        return Read.Failed("could not set up the connection: ${e.javaClass.simpleName}")
      }
    return try {
      Read.Events(Session(connection, deadline).read(repo))
    } catch (e: ReadFailed) {
      Read.Failed(e.message!!)
    } catch (e: RuntimeException) {
      Read.Failed("the read failed: ${e.javaClass.simpleName}: ${printable(e.message ?: "")}")
    } finally {
      connection.close()
    }
  }

  private class ReadFailed(reason: String) : Exception(reason)

  private inner class Session(private val connection: RelayConnection, private val deadline: Instant) {
    private var subscriptions = 0

    fun read(repo: RepoAddress): List<NostrEvent> {
      val connected = connection.connect(remaining())
      if (connected is ConnectResult.Failed) fail("could not connect to $relayUrl: ${printable(connected.detail)}")
      when (val login = connection.authenticate(remaining())) {
        AuthResult.Authenticated -> Unit
        is AuthResult.Refused -> fail("the relay refused the login: ${printable(login.message)}")
        is AuthResult.Failed -> fail("could not log in: ${printable(login.detail)}")
      }

      val announcements = walk(listOf(Kinds.ANNOUNCEMENT), mapOf('d' to listOf(repo.id)))
      if (!BoardReader.isAnnounced(repo, announcements)) {
        fail("no announcement of ${repo.id} by its owner: the repository is not on this relay, or the relay's query failed")
      }
      val issues = walk(listOf(Kinds.ISSUE)).filter { issue -> issue.tags.any { it.size >= 2 && it[0] == "a" && it[1] == repo.coordinate } }
      val statuses =
        issues.map { it.id }.distinct().chunked(idsPerFilter).flatMap { ids -> walk(Kinds.STATUSES, mapOf('e' to ids)) }
      return (announcements + issues + statuses).distinctBy { it.id }
    }

    /** Every event the relay gives for one filter, page by page. */
    private fun walk(kinds: List<Int>, tags: Map<Char, List<String>> = emptyMap()): List<NostrEvent> {
      val pager = UntilPager(pageSize)
      val events = LinkedHashMap<String, NostrEvent>()
      var until: Long? = null
      while (true) {
        for (event in page(NostrFilter(kinds = kinds, tags = tags, limit = pageSize, until = until))) {
          pager.saw(event.createdAt)
          events.putIfAbsent(event.id, event)
        }
        when (val next = pager.pageEnded()) {
          is UntilPager.Decision.Next -> until = next.until
          UntilPager.Decision.Done -> return events.values.toList()
          UntilPager.Decision.Stalled ->
            fail("a full page of kind ${kinds.joinToString()} events within two adjacent seconds; the rest cannot be asked for")
        }
      }
    }

    /** One REQ's events, up to its EOSE. */
    private fun page(filter: NostrFilter): List<NostrEvent> {
      val id = "wb-${++subscriptions}"
      val sent = connection.subscribe(id, listOf(filter), remaining())
      if (sent is SubscribeResult.Failed) fail("could not send a request: ${printable(sent.detail)}")
      val events = mutableListOf<NostrEvent>()
      while (true) {
        val message = connection.receive(remaining()) ?: fail(noAnswer())
        when (message) {
          is RelayMessage.Event -> if (message.subscriptionId == id) events += message.event
          is RelayMessage.Eose -> if (message.subscriptionId == id) break
          is RelayMessage.Closed -> if (message.subscriptionId == id) fail("the relay refused a request: ${printable(message.message)}")
          else -> Unit
        }
      }
      // Buzz keeps a subscription open after EOSE for live events; a failed CLOSE shows in the next send.
      connection.closeSubscription(id, remaining())
      return events
    }

    private fun noAnswer(): String =
      when {
        connection.hasFailed() -> "the connection failed: ${printable(connection.failureReason() ?: "no reason given")}"
        Thread.currentThread().isInterrupted -> "interrupted"
        else -> "the relay did not finish answering within $timeout"
      }

    private fun remaining(): Duration {
      val left = Duration.between(Instant.now(), deadline)
      if (left.isNegative || left.isZero) fail(noAnswer())
      return left
    }

    private fun fail(reason: String): Nothing = throw ReadFailed(reason)
  }

  /** Relay text in a reason: at most 200 characters, with control and format characters shown as `?`. */
  private fun printable(text: String): String =
    text.take(200).map { if (it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt()) '?' else it }.joinToString("")

  companion object {
    /**
     * Buzz's `DEFAULT_MAX_PAGE_LIMIT` (crates/buzz-db/src/store/event.rs), a constant; handlers/req.rs
     * clamps every filter's `limit` to it and its tests hold the NIP-11 `max_limit` equal to it.
     */
    const val BUZZ_PAGE_CAP = 1_000

    /** About 7 KB of ids per REQ; Buzz takes frames up to 512 KiB (`DEFAULT_MAX_FRAME_BYTES`). */
    const val IDS_PER_FILTER = 100
  }
}
