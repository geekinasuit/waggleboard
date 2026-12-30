package com.geekinasuit.waggleboard.relay

import com.geekinasuit.agency.nostr.NostrEvent
import com.geekinasuit.waggleboard.core.BoardReader
import com.geekinasuit.waggleboard.core.Kinds
import com.geekinasuit.waggleboard.core.State
import com.geekinasuit.waggleboard.core.testing.BuzzEvents
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.AUTHOR
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.MAINTAINER
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.OTHER_REPO
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.OWNER
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.REPO
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.STRANGER
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.T0
import com.geekinasuit.waggleboard.relay.testing.FakeBuzzRelay
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RelayReaderTest {
  @get:Rule val folder = TemporaryFolder()

  private val relays = mutableListOf<FakeBuzzRelay>()
  private val relay = fake()
  private val announcement = BuzzEvents.announcement(maintainers = listOf(MAINTAINER.pubkey))

  @After
  fun tearDown() {
    for (relay in relays) {
      relay.close()
      assertEquals(emptyList<String>(), relay.errors())
    }
  }

  @Test
  fun readsWhatTheBoardNeedsAndNothingElse() {
    val reported = BuzzEvents.issue("Reported", createdAt = T0)
    val fixed = BuzzEvents.issue("Fixed", createdAt = T0 + 1)
    val closed = BuzzEvents.status(BuzzEvents.CLOSED, reported, createdAt = T0 + 10)
    // As Buzz's CLI writes a status without its repository flags: no `a` tag.
    val resolved = BuzzEvents.status(BuzzEvents.RESOLVED, fixed, signer = MAINTAINER, repo = null, createdAt = T0 + 11)
    val elsewhere = BuzzEvents.issue("Elsewhere", repo = OTHER_REPO)
    val elsewhereStatus = BuzzEvents.status(BuzzEvents.CLOSED, elsewhere)
    relay.store(announcement, reported, fixed, closed, resolved, elsewhere, elsewhereStatus)

    val events = events(reader().read(REPO))

    assertEquals(setOf(announcement, reported, fixed, closed, resolved), events.toSet())
    val board = BoardReader.read(REPO, events)
    assertEquals(listOf("Reported"), board.column(State.CANCELLED).map { it.title })
    assertEquals(listOf("Fixed"), board.column(State.DONE).map { it.title })
  }

  @Test
  fun readsIssuesBuzzWouldLeaveOffAPageAskedForByRepository() {
    // Buzz matches `#a` only after cutting a page, so with a page of three these newer issues of another
    // repository would fill it.
    val small = fake(pageCap = 3)
    val mine = BuzzEvents.issue("Mine", createdAt = T0)
    val theirs = (1..4).map { BuzzEvents.issue("Theirs $it", repo = OTHER_REPO, createdAt = T0 + 10 * it) }
    small.store(announcement, mine, *theirs.toTypedArray())
    val events = events(reader(small, pageSize = 3).read(REPO))
    assertEquals(setOf(announcement, mine), events.toSet())
  }

  @Test
  fun walksPastAFullPage() {
    val small = fake(pageCap = 3)
    val issues = (0 until 7).map { BuzzEvents.issue("Issue $it", createdAt = T0 + it) }
    val statuses = issues.mapIndexed { n, issue -> BuzzEvents.status(BuzzEvents.CLOSED, issue, createdAt = T0 + 100 + n) }
    small.store(announcement, *(issues + statuses).toTypedArray())

    val events = events(reader(small, pageSize = 3).read(REPO))

    assertEquals((listOf(announcement) + issues + statuses).toSet(), events.toSet())
    for (req in small.requests()) {
      assertEquals(1, req.filters.size)
      assertEquals("3", (req.filters.single() as JsonObject).getValue("limit").jsonPrimitive.content)
    }
  }

  @Test
  fun asksForStatusesAFewIssuesAtATime() {
    val issues = (0 until 5).map { BuzzEvents.issue("Issue $it", createdAt = T0 + it) }
    val statuses = issues.map { BuzzEvents.status(BuzzEvents.CLOSED, it) }
    relay.store(announcement, *(issues + statuses).toTypedArray())

    val events = events(reader(idsPerFilter = 2).read(REPO))

    assertEquals((listOf(announcement) + issues + statuses).toSet(), events.toSet())
    val asked =
      relay.requests().mapNotNull { (it.filters.single() as JsonObject)["#e"]?.jsonArray?.map { id -> id.jsonPrimitive.content } }
    assertTrue("$asked", asked.all { it.size <= 2 })
    assertEquals(issues.map { it.id }.toSet(), asked.flatten().toSet())
  }

  @Test
  fun failsWhenAPageCannotBeWalkedPast() {
    // A full page of issues in one second: `until` cannot ask for the rest of that second.
    val small = fake(pageCap = 3)
    small.store(announcement, *(0 until 4).map { BuzzEvents.issue("Issue $it", createdAt = T0) }.toTypedArray())
    assertFailure(reader(small, pageSize = 3).read(REPO), "a full page of kind 1621 events")
  }

  @Test
  fun failsWithoutTheOwnersAnnouncement() {
    relay.store(BuzzEvents.announcement(signer = STRANGER), BuzzEvents.issue("Orphan"))
    assertFailure(reader().read(REPO), "no announcement")
  }

  @Test
  fun failsWhenTheOwnersOnlyAnnouncementIsNotOneTheCoreAccepts() {
    // Matches the relay's `#d` query, but two `d` tags make it no announcement of REPO to the core.
    val twoIds = OWNER.sign(T0, Kinds.ANNOUNCEMENT, listOf(listOf("d", REPO.id), listOf("d", "other")), "")
    relay.store(twoIds, BuzzEvents.issue("Orphan"))
    assertFailure(reader().read(REPO), "no announcement")
  }

  @Test
  fun failsWhenTheOwnersOnlyAnnouncementIsForged() {
    // The owner's pubkey and the right `d` tag, but a signature the owner never made: the core drops it.
    val forged = announcement.copy(sig = "0".repeat(128))
    relay.store(forged, BuzzEvents.issue("Orphan"))
    assertFailure(reader().read(REPO), "no announcement")
  }

  @Test
  fun aFailedQueryIsNotReadAsAnEmptyRepository() {
    relay.store(announcement, BuzzEvents.issue("Hidden"))
    relay.failQueries()
    assertFailure(reader().read(REPO), "no announcement")
  }

  @Test
  fun aFailedStatusQueryReadsAsNoStatuses() {
    // The gap roadmap R-8 records: Buzz answers a failed query with EOSE, and nothing tells it apart.
    val issue = BuzzEvents.issue("Closed, but not on this read")
    relay.store(announcement, issue, BuzzEvents.status(BuzzEvents.CLOSED, issue))
    relay.failQueries(*Kinds.STATUSES.toIntArray())
    assertEquals(setOf(announcement, issue), events(reader().read(REPO)).toSet())
  }

  @Test
  fun refusesAPageLargerThanBuzzsCap() {
    assertThrows(IllegalArgumentException::class.java) { reader(pageSize = RelayReader.BUZZ_PAGE_CAP + 1) }
  }

  @Test
  fun failsForAKeyThatIsNotAMember() {
    relay.store(announcement)
    assertFailure(reader(key = keyFile(STRANGER)).read(REPO), "restricted: not a relay member")
  }

  @Test
  fun failsWhenARequestIsRefused() {
    relay.store(announcement)
    relay.refuseRequests("restricted: insufficient scope")
    assertFailure(reader().read(REPO), "restricted: insufficient scope")
  }

  @Test
  fun failsWhenTheRelayStopsAnswering() {
    relay.store(announcement)
    relay.withholdEose()
    assertFailure(reader(timeout = Duration.ofMillis(500)).read(REPO), "did not finish")
  }

  @Test
  fun failsWhenTheRelayHangsUp() {
    relay.hangUpOnRequest()
    assertFailure(reader().read(REPO), "connection")
  }

  @Test
  fun failsWhenNothingAnswersTheConnection() {
    ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { silent ->
      val read = RelayReader("ws://127.0.0.1:${silent.localPort}", { KeyFile.read(keyFile(OWNER)) }, Duration.ofMillis(500)).read(REPO)
      assertFailure(read, "connect")
    }
  }

  @Test
  fun failsWhenTheKeyCannotBeRead() {
    val missing = folder.root.toPath().resolve("absent")
    assertFailure(reader(key = missing).read(REPO), "key")
  }

  @Test
  fun readsTwiceInARow() {
    relay.store(announcement, BuzzEvents.issue("Again"))
    val reader = reader()
    assertEquals(events(reader.read(REPO)).toSet(), events(reader.read(REPO)).toSet())
  }

  @Test
  fun aControlCharacterReachesTheBoard() {
    // Signed as Buzz signs it, so the board must read the id in Buzz's form.
    val issue = BuzzEvents.issue("Coloured \u001b[31mlog\u001b[0m", signer = AUTHOR)
    relay.store(announcement, issue)
    val board = BoardReader.read(REPO, events(reader().read(REPO)))
    assertEquals(listOf("Coloured \u001b[31mlog\u001b[0m"), board.cards.map { it.title })
  }

  private fun fake(pageCap: Int = FakeBuzzRelay.BUZZ_PAGE_CAP): FakeBuzzRelay =
    FakeBuzzRelay(members = setOf(OWNER.pubkey), pageCap = pageCap).also { relays += it }

  private fun reader(
    to: FakeBuzzRelay = relay,
    key: Path = keyFile(OWNER),
    timeout: Duration = Duration.ofSeconds(10),
    pageSize: Int = FakeBuzzRelay.BUZZ_PAGE_CAP,
    idsPerFilter: Int = RelayReader.IDS_PER_FILTER,
  ) = RelayReader(to.url, { KeyFile.read(key) }, timeout, pageSize, idsPerFilter)

  private var keys = 0

  private fun keyFile(signer: BuzzEvents.Signer): Path {
    val path = folder.root.toPath().resolve("key-${keys++}")
    Files.writeString(path, signer.secretKey + "\n")
    Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))
    return path
  }

  private fun events(read: RelayReader.Read): List<NostrEvent> =
    when (read) {
      is RelayReader.Read.Events -> read.events
      is RelayReader.Read.Failed -> throw AssertionError("the read failed: ${read.reason}")
    }

  private fun assertFailure(read: RelayReader.Read, expected: String) {
    assertTrue("$read", read is RelayReader.Read.Failed && read.reason.contains(expected))
  }
}
