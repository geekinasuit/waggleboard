package com.geekinasuit.waggleboard.relay.testing

import com.geekinasuit.agency.nostr.AuthResult
import com.geekinasuit.agency.nostr.ConnectResult
import com.geekinasuit.agency.nostr.NostrEvent
import com.geekinasuit.agency.nostr.NostrFilter
import com.geekinasuit.agency.nostr.PublishResult
import com.geekinasuit.agency.nostr.RelayConfig
import com.geekinasuit.agency.nostr.RelayConnection
import com.geekinasuit.agency.nostr.RelayMessage
import com.geekinasuit.agency.nostr.SecretKeyHex
import com.geekinasuit.agency.nostr.SubscribeResult
import com.geekinasuit.agency.nostr.authMessage
import com.geekinasuit.agency.nostr.buildAuthEvent
import com.geekinasuit.agency.nostr.parseRelayMessage
import com.geekinasuit.waggleboard.core.testing.BuzzEvents
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.OWNER
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.REPO
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.STRANGER
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.T0
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.time.Duration
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fake relay, driven mostly by agency's relay client (the client waggleboard's relay access
 * uses), and by a raw WebSocket client for frames agency's client cannot send.
 */
class FakeBuzzRelayTest {
  private val relay = FakeBuzzRelay(members = setOf(OWNER.pubkey))
  private val connections = mutableListOf<RelayConnection>()
  private val rawClients = mutableListOf<RawClient>()
  private var errorsExpected = false

  @After
  fun tearDown() {
    connections.forEach { it.close() }
    rawClients.forEach { it.close() }
    relay.close()
    if (!errorsExpected) assertEquals(emptyList<String>(), relay.errors())
  }

  // Login

  @Test
  fun aMemberLogsIn() {
    assertEquals(AuthResult.Authenticated, connect(OWNER).authenticate(TIMEOUT))
  }

  @Test
  fun aKeyThatIsNotAMemberIsRefused() {
    assertEquals(AuthResult.Refused("restricted: not a relay member"), connect(STRANGER).authenticate(TIMEOUT))
  }

  @Test
  fun aLoginForAnotherRelayFailsAndCannotBeRetried() {
    val client = raw()
    assertEquals(ok(false, "auth-required: verification failed"), client.logIn(relayUrl = "ws://elsewhere.example"))
    assertEquals(ok(false, "auth-required: authentication already failed"), client.logIn())
  }

  @Test
  fun aLoginWithABadSignatureFails() {
    val client = raw()
    val flipped = { e: NostrEvent -> e.copy(sig = e.sig.dropLast(1) + if (e.sig.last() == '0') "1" else "0") }
    assertEquals(ok(false, "auth-required: verification failed"), client.logIn(change = flipped))
  }

  @Test
  fun aSecondLoginIsRefused() {
    val client = raw()
    assertEquals(ok(true, ""), client.logIn())
    assertEquals(ok(false, "auth-required: already authenticated"), client.logIn())
  }

  @Test
  fun aRequestBeforeLoginIsClosed() {
    relay.store(BuzzEvents.issue("Hidden"))
    val answer = fetch(connect(OWNER), NostrFilter(kinds = listOf(1621)))
    assertEquals(Answer(emptyList(), closed = "auth-required: not authenticated"), answer)
  }

  // Queries

  @Test
  fun eventsComeNewestFirstThenLowestIdFirst() {
    val events = (0 until 4).map { BuzzEvents.issue("Issue $it", createdAt = T0 + it / 2) }
    relay.store(*events.toTypedArray())
    val answer = fetch(loggedIn(), NostrFilter(kinds = listOf(1621)))
    val expected = events.sortedWith(compareByDescending<NostrEvent> { it.createdAt }.thenBy { it.id })
    assertEquals(Answer(expected), answer)
  }

  @Test
  fun aPageIsCutToTheCapAndTheLimit() {
    val small = FakeBuzzRelay(members = setOf(OWNER.pubkey), pageCap = 2)
    small.use {
      it.store(*(0 until 5).map { n -> BuzzEvents.issue("Issue $n", createdAt = T0 + n) }.toTypedArray())
      val conn = loggedIn(it)
      assertEquals(listOf(T0 + 4, T0 + 3), times(fetch(conn, NostrFilter(kinds = listOf(1621)))))
      assertEquals(listOf(T0 + 4), times(fetch(conn, NostrFilter(kinds = listOf(1621), limit = 1))))
      assertEquals(listOf(T0 + 4, T0 + 3), times(fetch(conn, NostrFilter(kinds = listOf(1621), limit = 10))))
    }
  }

  @Test
  fun theDefaultCapIsBuzzs() {
    assertEquals(1_000, FakeBuzzRelay.BUZZ_PAGE_CAP)
    relay.store(*(0..1_000).map { BuzzEvents.issue("Issue $it", createdAt = T0 + it) }.toTypedArray())
    val conn = loggedIn()
    val page = times(fetch(conn, NostrFilter(kinds = listOf(1621))))
    assertEquals((1_000 downTo 1).map { T0 + it }, page)
    assertEquals(1_000, fetch(conn, NostrFilter(kinds = listOf(1621), limit = 1_001)).events.size)
  }

  @Test
  fun aLimitBeyondIntIsCappedNotWrapped() {
    val issue = BuzzEvents.issue("Only")
    relay.store(issue)
    val client = raw()
    client.logIn()
    client.send("[\"REQ\",\"big\",{\"kinds\":[1621],\"limit\":4294967296}]")
    assertEquals(RelayMessage.Event("big", issue), client.next())
    assertEquals(RelayMessage.Eose("big"), client.next())
  }

  @Test
  fun aKindBeyondIntMatchesNothingRatherThanWrapping() {
    relay.store(BuzzEvents.issue("Only"))
    val client = raw()
    client.logIn()
    // 4294968917 is 1621 plus 2^32.
    client.send("[\"REQ\",\"big\",{\"kinds\":[4294968917]}]")
    assertEquals(RelayMessage.Eose("big"), client.next())
  }

  @Test
  fun anEventStoredTwiceIsHeldOnce() {
    val newest = BuzzEvents.issue("Newest", createdAt = T0 + 1)
    val older = BuzzEvents.issue("Older")
    relay.store(newest, newest, older)
    assertEquals(Answer(listOf(newest, older)), fetch(loggedIn(), NostrFilter(kinds = listOf(1621), limit = 2)))
  }

  @Test
  fun aNegativeLimitFailsTheRequest() {
    errorsExpected = true
    val client = raw()
    client.logIn()
    client.send("[\"REQ\",\"neg\",{\"kinds\":[1621],\"limit\":-1}]")
    val closed = client.next() as RelayMessage.Closed
    assertEquals("neg", closed.subscriptionId)
    assertTrue(closed.message, closed.message.startsWith("error:"))
    assertEquals(1, relay.errors().size)
  }

  @Test
  fun untilIsAtOrBefore() {
    relay.store(*(0 until 3).map { BuzzEvents.issue("Issue $it", createdAt = T0 + it) }.toTypedArray())
    assertEquals(listOf(T0 + 1, T0), times(fetch(loggedIn(), NostrFilter(kinds = listOf(1621), until = T0 + 1))))
  }

  @Test
  fun tagFiltersAndKindsSelect() {
    val issue = BuzzEvents.issue("Mine")
    val elsewhere = BuzzEvents.issue("Theirs", repo = BuzzEvents.OTHER_REPO)
    val status = BuzzEvents.status(BuzzEvents.CLOSED, issue)
    relay.store(issue, elsewhere, status)
    val conn = loggedIn()
    assertEquals(
      Answer(listOf(issue)),
      fetch(conn, NostrFilter(kinds = listOf(1621), tags = mapOf('a' to listOf(REPO.coordinate)))),
    )
    assertEquals(
      Answer(listOf(status)),
      fetch(conn, NostrFilter(kinds = listOf(1630, 1631, 1632, 1633), tags = mapOf('e' to listOf(issue.id)))),
    )
  }

  @Test
  fun onlyTheTagsBuzzQueriesOnAreMatchedBeforeTheCut() {
    val small = FakeBuzzRelay(members = setOf(OWNER.pubkey), pageCap = 2)
    small.use {
      val mine = BuzzEvents.issue("Mine", notify = listOf(STRANGER.pubkey))
      val theirs = (1..2).map { n -> BuzzEvents.issue("Theirs $n", repo = BuzzEvents.OTHER_REPO, createdAt = T0 + n) }
      val myStatus = BuzzEvents.status(BuzzEvents.CLOSED, mine)
      val theirStatuses = theirs.map { issue -> BuzzEvents.status(BuzzEvents.CLOSED, issue, createdAt = T0 + 100) }
      val myAnnouncement = BuzzEvents.announcement()
      val otherAnnouncements =
        (1..2).map { n -> BuzzEvents.announcement(repo = BuzzEvents.OTHER_REPO, createdAt = T0 + n) }
      it.store(*(listOf(mine, myStatus, myAnnouncement) + theirs + theirStatuses + otherAnnouncements).toTypedArray())
      val conn = loggedIn(it)
      // `a` is matched after the newest two issues are taken: neither is in this repository.
      assertEquals(Answer(emptyList()), fetch(conn, NostrFilter(kinds = listOf(1621), tags = mapOf('a' to listOf(REPO.coordinate)))))
      // `e` is part of the query.
      assertEquals(Answer(listOf(myStatus)), fetch(conn, NostrFilter(kinds = listOf(1632), tags = mapOf('e' to listOf(mine.id)))))
      // `d` is part of the query when every kind is 30000–39999.
      assertEquals(
        Answer(listOf(myAnnouncement)),
        fetch(conn, NostrFilter(kinds = listOf(30617), tags = mapOf('d' to listOf(REPO.id)))),
      )
      // One `p` is part of the query; two are matched after the cut.
      val stranger = STRANGER.pubkey
      assertEquals(Answer(listOf(mine)), fetch(conn, NostrFilter(kinds = listOf(1621), tags = mapOf('p' to listOf(stranger)))))
      assertEquals(
        Answer(emptyList()),
        fetch(conn, NostrFilter(kinds = listOf(1621), tags = mapOf('p' to listOf(stranger, BuzzEvents.AUTHOR.pubkey)))),
      )
    }
  }

  @Test
  fun eachFilterIsItsOwnQueryWithItsOwnLimit() {
    val issues = (0 until 3).map { BuzzEvents.issue("Issue $it", createdAt = T0 + it) }
    val statuses = (0 until 2).map { BuzzEvents.status(BuzzEvents.CLOSED, issues[0], createdAt = T0 + 10 + it) }
    relay.store(*(issues + statuses).toTypedArray())
    val answer =
      fetch(
        loggedIn(),
        NostrFilter(kinds = listOf(1621), limit = 2),
        NostrFilter(kinds = listOf(1632), limit = 1),
        // Matches the newest status again, which comes once.
        NostrFilter(tags = mapOf('a' to listOf(REPO.coordinate)), limit = 1),
      )
    assertEquals(Answer(listOf(issues[2], issues[1], statuses[1])), answer)
  }

  @Test
  fun aKeyTheFakeDoesNotReadFailsTheRequest() {
    errorsExpected = true
    relay.store(BuzzEvents.issue("Recent"))
    val client = raw()
    client.logIn()
    client.send("[\"REQ\",\"since\",{\"kinds\":[1621],\"since\":0}]")
    assertEquals(RelayMessage.Closed("since", "error: the fake relay does not read 'since'"), client.next())
    assertEquals(listOf("the fake relay does not read 'since'"), relay.errors())
  }

  @Test
  fun aValueOfTheWrongTypeFailsTheRequestEvenWithNothingStored() {
    errorsExpected = true
    val client = raw()
    client.logIn()
    val filters =
      listOf("42", "{\"kinds\":42}", "{\"kinds\":[\"1621\"]}", "{\"#\u00e9\":[\"x\"]}", "{\"#a\":[1]}", "{\"until\":\"1\"}")
    for ((n, filter) in filters.withIndex()) {
      client.send("[\"REQ\",\"bad-$n\",$filter]")
      val answer = client.next()
      assertTrue("$filter: $answer", answer is RelayMessage.Closed && answer.message.startsWith("error:"))
    }
    assertEquals(filters.size, relay.errors().size)
    assertEquals(filters.size, relay.requests().size)
  }

  @Test
  fun aMalformedFrameGetsANotice() {
    errorsExpected = true
    val client = raw()
    client.send("not json")
    assertTrue(client.next() is RelayMessage.Notice)
    assertEquals(1, relay.errors().size)
  }

  // Failures

  @Test
  fun aRefusedRequestIsClosed() {
    relay.store(BuzzEvents.issue("Dropped"))
    relay.refuseRequests("restricted: insufficient scope")
    assertEquals(
      Answer(emptyList(), closed = "restricted: insufficient scope"),
      fetch(loggedIn(), NostrFilter(kinds = listOf(1621))),
    )
    assertEquals(1, relay.requests().size)
  }

  @Test
  fun aRefusedRequestIsStillReadWhole() {
    errorsExpected = true
    relay.refuseRequests("restricted: insufficient scope")
    val client = raw()
    client.logIn()
    client.send("[\"REQ\",\"bad\",{\"kinds\":42}]")
    val answer = client.next()
    assertTrue("$answer", answer is RelayMessage.Closed && answer.message.startsWith("error:"))
    assertEquals(1, relay.errors().size)
  }

  @Test
  fun aFailedQueryEndsAsIfComplete() {
    relay.store(BuzzEvents.issue("Lost"))
    relay.failQueries()
    assertEquals(Answer(emptyList()), fetch(loggedIn(), NostrFilter(kinds = listOf(1621))))
  }

  @Test
  fun aWithheldEndLeavesTheRequestOpen() {
    val issue = BuzzEvents.issue("Sent")
    relay.store(issue)
    relay.withholdEose()
    val conn = loggedIn()
    assertEquals(SubscribeResult.Sent, conn.subscribe("open", listOf(NostrFilter(kinds = listOf(1621))), TIMEOUT))
    assertEquals(RelayMessage.Event("open", issue), conn.receive(TIMEOUT))
    assertEquals(null, conn.receive(Duration.ofMillis(300)))
  }

  @Test
  fun aRelayCanHangUpOnARequest() {
    relay.hangUpOnRequest()
    val conn = loggedIn()
    assertEquals(SubscribeResult.Sent, conn.subscribe("gone", listOf(NostrFilter(kinds = listOf(1621))), TIMEOUT))
    assertEquals(null, conn.receive(TIMEOUT))
    assertTrue(conn.hasFailed())
  }

  // Publishing

  @Test
  fun aPublishedEventIsStoredAndServed() {
    val issue = BuzzEvents.issue("Published")
    val conn = loggedIn()
    assertEquals(PublishResult.Accepted, conn.publish(issue, TIMEOUT))
    assertEquals(listOf(issue), relay.events())
    assertEquals(Answer(listOf(issue)), fetch(conn, NostrFilter(kinds = listOf(1621))))
  }

  @Test
  fun anEventBeforeLoginIsRefused() {
    assertEquals(PublishResult.Rejected("auth-required: not authenticated"), connect(OWNER).publish(BuzzEvents.issue("Early"), TIMEOUT))
    assertEquals(emptyList<NostrEvent>(), relay.events())
  }

  @Test
  fun anEventWithABadSignatureIsRefused() {
    val issue = BuzzEvents.issue("Forged")
    val forged = issue.copy(sig = issue.sig.dropLast(1) + if (issue.sig.last() == '0') "1" else "0")
    assertEquals(PublishResult.Rejected("invalid: bad id or signature"), loggedIn().publish(forged, TIMEOUT))
    assertEquals(emptyList<NostrEvent>(), relay.events())
  }

  @Test
  fun aRelayCanRefuseEvents() {
    relay.refuseEvents("blocked: not here")
    assertEquals(PublishResult.Rejected("blocked: not here"), loggedIn().publish(BuzzEvents.issue("Refused"), TIMEOUT))
    assertEquals(emptyList<NostrEvent>(), relay.events())
  }

  // The wire

  @Test
  fun aControlCharacterSurvivesTheWire() {
    val issue = BuzzEvents.issue("Coloured log", body = "Build log:\n\u001b[31mFAILED\u001b[0m")
    relay.store(issue)
    assertEquals(Answer(listOf(issue)), fetch(loggedIn(), NostrFilter(kinds = listOf(1621))))
  }

  @Test
  fun theRelayRecordsWhatItAnswered() {
    fetch(loggedIn(), NostrFilter(kinds = listOf(1621), limit = 5))
    assertEquals("[{\"kinds\":[1621],\"limit\":5}]", relay.requests().single().filters.toString())
  }

  private data class Answer(val events: List<NostrEvent>, val closed: String? = null)

  private fun times(answer: Answer): List<Long> = answer.events.map { it.createdAt }

  private fun ok(accepted: Boolean, message: String) = Pair(accepted, message)

  private fun connect(signer: BuzzEvents.Signer, to: FakeBuzzRelay = relay): RelayConnection {
    val conn = RelayConnection(RelayConfig(to.url, SecretKeyHex.ofHexString(signer.secretKey)))
    connections += conn
    assertEquals(ConnectResult.Connected, conn.connect(TIMEOUT))
    return conn
  }

  private fun loggedIn(to: FakeBuzzRelay = relay): RelayConnection {
    val conn = connect(OWNER, to)
    assertEquals(AuthResult.Authenticated, conn.authenticate(TIMEOUT))
    return conn
  }

  private var subscriptions = 0

  /** Send one REQ and read until its EOSE or CLOSED. */
  private fun fetch(conn: RelayConnection, vararg filters: NostrFilter): Answer {
    val id = "sub-${subscriptions++}"
    assertEquals(SubscribeResult.Sent, conn.subscribe(id, filters.toList(), TIMEOUT))
    val events = mutableListOf<NostrEvent>()
    while (true) {
      when (val message = conn.receive(TIMEOUT)) {
        null -> throw AssertionError("no EOSE or CLOSED for $id; had ${events.size} events")
        is RelayMessage.Event -> if (message.subscriptionId == id) events += message.event
        is RelayMessage.Eose -> if (message.subscriptionId == id) return Answer(events)
        is RelayMessage.Closed -> if (message.subscriptionId == id) return Answer(events, message.message)
        else -> assertTrue("unexpected $message", message is RelayMessage.Notice || message is RelayMessage.Auth)
      }
    }
  }

  private fun raw(): RawClient = RawClient(relay.url).also { rawClients += it }

  /** A WebSocket client that sends any text, for frames agency's typed client won't build. */
  private class RawClient(private val url: String) : WebSocket.Listener {
    private val messages = LinkedBlockingQueue<String>()
    private val partial = StringBuilder()
    private val socket: WebSocket =
      HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(URI(url), this).get(10, TimeUnit.SECONDS)
    private val challenge = (next() as RelayMessage.Auth).challenge

    override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
      partial.append(data)
      if (last) {
        messages += partial.toString()
        partial.setLength(0)
      }
      webSocket.request(1)
      return null
    }

    fun send(text: String) {
      socket.sendText(text, true).get(10, TimeUnit.SECONDS)
    }

    fun next(): RelayMessage {
      val text = messages.poll(10, TimeUnit.SECONDS) ?: throw AssertionError("no message from the relay")
      return parseRelayMessage(text) ?: throw AssertionError("not a relay message: $text")
    }

    /**
     * Log in as the owner, with the login event passed through [change], and return the relay's
     * verdict as (accepted, message).
     */
    fun logIn(relayUrl: String = url, change: (NostrEvent) -> NostrEvent = { it }): Pair<Boolean, String> {
      send(authMessage(change(buildAuthEvent(OWNER.secretKey, relayUrl, challenge, T0, ZERO_AUX))))
      val ok = next() as RelayMessage.Ok
      return Pair(ok.accepted, ok.message)
    }

    fun close() = socket.abort()
  }

  private companion object {
    val TIMEOUT: Duration = Duration.ofSeconds(10)
    const val ZERO_AUX = "0000000000000000000000000000000000000000000000000000000000000000"
  }
}
