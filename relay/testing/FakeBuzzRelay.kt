package com.geekinasuit.waggleboard.relay.testing

import com.geekinasuit.agency.nostr.NostrEvent
import com.geekinasuit.agency.nostr.parseEvent
import com.geekinasuit.agency.nostr.serialize
import com.geekinasuit.agency.nostr.verify
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.util.HexFormat
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.java_websocket.WebSocket
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.server.WebSocketServer

/**
 * A relay that answers as Buzz's does, for tests of waggleboard's relay access. It binds a free port
 * on 127.0.0.1; point a client at [url].
 *
 * What it copies from Buzz's relay, at block/buzz ef2aa1ae (2026-09-19, the Buzz our relay runs):
 * - Login (crates/buzz-relay/src/connection.rs, handlers/auth.rs): it sends `["AUTH", <challenge>]`
 *   as soon as a connection opens, a new challenge per connection. A login from a key not in
 *   [members] gets `OK false "restricted: not a relay member"`; one that fails its checks gets
 *   `"auth-required: verification failed"`; a second login on the connection gets
 *   `"auth-required: already authenticated"` or `"auth-required: authentication already failed"`.
 * - Reading before login (handlers/req.rs): a NOTICE and
 *   `["CLOSED", <id>, "auth-required: not authenticated"]`.
 * - Queries (handlers/req.rs, crates/buzz-db/src/store/event.rs): each filter of a REQ is its own
 *   query, cut to its `limit` or [pageCap] (Buzz: 1,000), whichever is smaller, newest `created_at`
 *   first and lowest id first among equals, with `until` inclusive; the results are merged without
 *   duplicates, then EOSE. It reads `kinds`, `#<letter>` tags, `until` and `limit`: what agency's
 *   `NostrFilter` sends.
 * - Which tags are matched before the cut (`filter_to_query_params` in handlers/req.rs): `#e`, `#p`
 *   with one value, and `#d` when every kind in the filter is 30000–39999. Every other tag filter,
 *   `#a` among them, is matched only on the events that survived the cut, so a page can come back
 *   short, or empty, while older matching events are stored.
 * - A failed query (handlers/req.rs): EOSE, as if the page were complete. See [failQueries].
 *
 * Publishing (EVENT) is not copied from Buzz; its handler was not read. Here an event is answered
 * with NIP-01's `OK`: refused with `auth-required: not authenticated` before login, `invalid: …` when
 * it is not an event or its id (NIP-01's form) or signature fails, the test's message after
 * [refuseEvents]; otherwise stored and accepted. An addressable event does not replace an older one
 * here, as Buzz's does; readers take the newest anyway.
 *
 * Not checked against Buzz: Buzz verifies a login's challenge, relay URL, time and signature in its
 * buzz-auth crate, which was not read. This fake requires the challenge and the exact [url] in the
 * login's tags and a valid signature, and has no time window. A key refused as a non-member may try
 * again on the same connection here; a negative `limit` fails the REQ here; a refused REQ
 * ([refuseRequests]) carries whatever reason the test gives; a REQ's filters' results come here in
 * filter order, each filter's newest first. Not copied: Buzz closes a
 * connection that has not logged in within 5 seconds; live delivery after EOSE; its channel access,
 * which it applies before the cut; its visibility checks after the cut (`event_visible_to_reader`),
 * none of which applies to the kinds a board reads (30617, 1621, 1630–1633); newer Buzz's
 * private-repository filter, part of the query there, absent here; its checks on what is published
 * (tests [store] events).
 *
 * Every filter is read whole before any event is matched: a key it does not read, or a value of the
 * wrong type (a `kinds` entry that is not a whole number, a tag value that is not a string, a tag
 * letter outside a–z and A–Z), fails the REQ with a CLOSED and is recorded in [errors], so a test
 * can't pass by the fake ignoring part of a query. It is a test double: whether a real Buzz relay
 * agrees is checked against that relay, by hand (roadmap R-5).
 */
class FakeBuzzRelay(
  private val members: Set<String>,
  private val pageCap: Int = BUZZ_PAGE_CAP,
) : AutoCloseable {
  private val stored = ConcurrentHashMap<String, NostrEvent>()
  private val received = CopyOnWriteArrayList<Req>()
  private val failures = CopyOnWriteArrayList<String>()
  private val started = CountDownLatch(1)
  @Volatile private var startError: Exception? = null
  @Volatile private var refusal: String? = null
  /** Null: no query fails. Empty: every query fails. Otherwise a query asking for one of these kinds fails. */
  @Volatile private var failingKinds: Set<Long>? = null
  @Volatile private var eoseWithheld = false
  @Volatile private var hangsUp = false
  @Volatile private var eventRefusal: String? = null

  /** A REQ from a logged-in client, as it was sent. */
  data class Req(val subscriptionId: String, val filters: List<JsonElement>)

  private sealed interface Login {
    data class Pending(val challenge: String) : Login

    data class Authenticated(val pubkey: String) : Login

    data object Failed : Login
  }

  private class Session(@Volatile var login: Login)

  private val server =
    object : WebSocketServer(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), 0)) {
      override fun onStart() = started.countDown()

      override fun onOpen(conn: WebSocket, handshake: ClientHandshake) {
        val challenge = newChallenge()
        conn.setAttachment(Session(Login.Pending(challenge)))
        conn.send(frame("AUTH", challenge))
      }

      override fun onMessage(conn: WebSocket, message: String) = answer(conn, conn.getAttachment(), message)

      override fun onClose(conn: WebSocket, code: Int, reason: String?, remote: Boolean) = Unit

      override fun onError(conn: WebSocket?, ex: Exception) {
        if (conn == null) {
          startError = ex
          started.countDown()
        } else {
          failures += "connection error: $ex"
        }
      }
    }

  init {
    server.isReuseAddr = true
    server.isDaemon = true
    server.start()
    check(started.await(10, TimeUnit.SECONDS)) { "the fake relay did not start" }
    startError?.let { throw IllegalStateException("the fake relay did not start", it) }
  }

  val url: String = "ws://127.0.0.1:${server.port}"

  /** Hold [events], as if they had been published; an id already held is kept once. */
  fun store(vararg events: NostrEvent) {
    for (event in events) stored.putIfAbsent(event.id, event)
  }

  /**
   * Answer every later REQ with `["CLOSED", <id>, message]` and no events: a relay refusing the
   * subscription. Which reasons Buzz sends here was not read from its source; the message is the
   * test's.
   */
  fun refuseRequests(message: String) {
    refusal = message
  }

  /**
   * Fail later queries as Buzz does when its database errors: no events, then EOSE. The client cannot
   * tell this from a complete page with nothing in it. With [kinds], only a REQ asking for one of them
   * fails; with none, every REQ does.
   */
  fun failQueries(vararg kinds: Int) {
    failingKinds = kinds.map { it.toLong() }.toSet()
  }

  /** Send a later REQ's events but never its EOSE: a relay that stops answering part-way. */
  fun withholdEose() {
    eoseWithheld = true
  }

  /** Close the connection when a later REQ arrives from a logged-in client, sending nothing. */
  fun hangUpOnRequest() {
    hangsUp = true
  }

  /** Answer every later valid EVENT from a logged-in client with `OK false message`, storing nothing. */
  fun refuseEvents(message: String) {
    eventRefusal = message
  }

  /** Every event held: stored by the test or published and accepted. */
  fun events(): List<NostrEvent> = stored.values.toList()

  /** Every REQ from a logged-in client, in the order they came: refused and failed ones too. */
  fun requests(): List<Req> = received.toList()

  /** Messages the fake could not handle, and why; a test that expects none should check this is empty. */
  fun errors(): List<String> = failures.toList()

  override fun close() = server.stop(1_000)

  private fun answer(conn: WebSocket, session: Session, message: String) {
    var subscriptionId: String? = null
    try {
      val frame = Json.parseToJsonElement(message).jsonArray
      when (frame[0].jsonPrimitive.content) {
        "AUTH" -> login(conn, session, frame[1].toString())
        "REQ" -> {
          subscriptionId = frame[1].jsonPrimitive.content
          request(conn, session, subscriptionId, frame.drop(2))
        }
        "CLOSE" -> Unit
        "EVENT" -> publish(conn, session, frame[1].toString())
        else -> fail(conn, null, "unsupported message ${frame[0]}")
      }
    } catch (e: Exception) {
      fail(conn, subscriptionId, "could not handle $message: $e")
    }
  }

  private fun fail(conn: WebSocket, subscriptionId: String?, why: String) {
    failures += why
    if (subscriptionId != null) conn.send(frame("CLOSED", subscriptionId, "error: $why"))
    else conn.send(frame("NOTICE", "error: $why"))
  }

  private fun login(conn: WebSocket, session: Session, eventText: String) {
    val event = parseEvent(eventText)
    val verdict =
      when (val login = session.login) {
        is Login.Authenticated -> "auth-required: already authenticated"
        Login.Failed -> "auth-required: authentication already failed"
        is Login.Pending ->
          when {
            event == null || !verifies(event, login.challenge) -> {
              session.login = Login.Failed
              "auth-required: verification failed"
            }
            event.pubkey !in members -> "restricted: not a relay member"
            else -> {
              session.login = Login.Authenticated(event.pubkey)
              null
            }
          }
      }
    val ok = buildJsonArray {
      add(JsonPrimitive("OK"))
      add(JsonPrimitive(event?.id ?: ""))
      add(JsonPrimitive(verdict == null))
      add(JsonPrimitive(verdict ?: ""))
    }
    conn.send(ok.toString())
  }

  private fun publish(conn: WebSocket, session: Session, eventText: String) {
    val event = parseEvent(eventText)
    val verdict =
      when {
        event == null -> "invalid: not an event"
        session.login !is Login.Authenticated -> "auth-required: not authenticated"
        !event.verify() -> "invalid: bad id or signature"
        else -> eventRefusal ?: null.also { stored.putIfAbsent(event.id, event) }
      }
    val ok = buildJsonArray {
      add(JsonPrimitive("OK"))
      add(JsonPrimitive(event?.id ?: ""))
      add(JsonPrimitive(verdict == null))
      add(JsonPrimitive(verdict ?: ""))
    }
    conn.send(ok.toString())
  }

  private fun verifies(event: NostrEvent, challenge: String): Boolean =
    event.kind == 22242 && event.verify() && tag(event, "challenge") == challenge && tag(event, "relay") == url

  private fun request(conn: WebSocket, session: Session, subscriptionId: String, filters: List<JsonElement>) {
    if (session.login !is Login.Authenticated) {
      conn.send(frame("NOTICE", "auth-required: authenticate before subscribing"))
      conn.send(frame("CLOSED", subscriptionId, "auth-required: not authenticated"))
      return
    }
    received += Req(subscriptionId, filters)
    if (hangsUp) {
      conn.close()
      return
    }
    val decoded =
      try {
        filters.map { decode(it) }
      } catch (e: IllegalArgumentException) {
        fail(conn, subscriptionId, e.message ?: e.toString())
        return
      }
    refusal?.let {
      conn.send(frame("CLOSED", subscriptionId, it))
      return
    }
    val failing = failingKinds
    val fails = failing != null && (failing.isEmpty() || decoded.any { filter -> filter.kinds?.any { it in failing } ?: true })
    if (!fails) {
      val sent = mutableSetOf<String>()
      for (event in decoded.flatMap { query(it) }) {
        if (sent.add(event.id)) conn.send("[\"EVENT\",${JsonPrimitive(subscriptionId)},${event.serialize()}]")
      }
    }
    if (!eoseWithheld) conn.send(frame("EOSE", subscriptionId))
  }

  /** A filter read whole: null means the key was absent and matches everything. */
  private class Filter(val kinds: Set<Long>?, val tags: Map<String, Set<String>>, val until: Long?, val limit: Long?)

  private fun decode(element: JsonElement): Filter {
    val filter = element as? JsonObject ?: throw IllegalArgumentException("a filter that is not an object: $element")
    var kinds: Set<Long>? = null
    val tags = mutableMapOf<String, Set<String>>()
    var until: Long? = null
    var limit: Long? = null
    for ((key, value) in filter) {
      when {
        key == "kinds" -> kinds = value.array(key).map { it.wholeNumber(key) }.toSet()
        key == "until" -> until = value.wholeNumber(key)
        key == "limit" -> limit = value.wholeNumber(key).also { require(it >= 0) { "a negative limit: $it" } }
        isTagKey(key) -> tags[key.substring(1)] = value.array(key).map { it.text(key) }.toSet()
        else -> throw IllegalArgumentException("the fake relay does not read '$key'")
      }
    }
    return Filter(kinds, tags, until, limit)
  }

  private fun query(filter: Filter): List<NostrEvent> {
    val limit = minOf(filter.limit ?: pageCap.toLong(), pageCap.toLong()).toInt()
    val (inQuery, afterCut) = filter.tags.entries.partition { (name, values) -> queriedOn(name, values, filter.kinds) }
    return stored.values
      .filter { matches(it, filter) && inQuery.all { (name, values) -> hasTag(it, name, values) } }
      .sortedWith(compareByDescending<NostrEvent> { it.createdAt }.thenBy { it.id })
      .take(limit)
      .filter { event -> afterCut.all { (name, values) -> hasTag(event, name, values) } }
  }

  /** Whether Buzz puts a tag filter into its database query rather than matching it after the cut. */
  private fun queriedOn(name: String, values: Set<String>, kinds: Set<Long>?): Boolean =
    when (name) {
      "e" -> true
      "p" -> values.size == 1
      "d" -> !kinds.isNullOrEmpty() && kinds.all { it in 30_000L..39_999L }
      else -> false
    }

  private fun matches(event: NostrEvent, filter: Filter): Boolean =
    (filter.kinds == null || event.kind.toLong() in filter.kinds) && (filter.until == null || event.createdAt <= filter.until)

  private fun hasTag(event: NostrEvent, name: String, values: Set<String>): Boolean =
    event.tags.any { it.size >= 2 && it[0] == name && it[1] in values }

  private fun JsonElement.array(key: String): JsonArray =
    this as? JsonArray ?: throw IllegalArgumentException("'$key' is $this, not an array")

  private fun JsonElement.wholeNumber(key: String): Long =
    (this as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
      ?: throw IllegalArgumentException("'$key' holds $this, not a whole number")

  private fun JsonElement.text(key: String): String =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content
      ?: throw IllegalArgumentException("'$key' holds $this, not a string")

  private fun tag(event: NostrEvent, name: String): String? = event.tags.firstOrNull { it.size >= 2 && it[0] == name }?.get(1)

  private fun isTagKey(key: String) = key.length == 2 && key[0] == '#' && (key[1] in 'a'..'z' || key[1] in 'A'..'Z')

  private fun newChallenge(): String = HexFormat.of().formatHex(ByteArray(16).also { SecureRandom().nextBytes(it) })

  private fun frame(vararg parts: String): String = buildJsonArray { parts.forEach { add(JsonPrimitive(it)) } }.toString()

  companion object {
    /** Buzz's `DEFAULT_MAX_PAGE_LIMIT`, which it also advertises as NIP-11 `limitation.max_limit`. */
    const val BUZZ_PAGE_CAP = 1_000

  }
}
