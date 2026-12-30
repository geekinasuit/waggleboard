package com.geekinasuit.waggleboard.core

import com.geekinasuit.agency.nostr.Bip340
import com.geekinasuit.agency.nostr.Nip01
import com.geekinasuit.agency.nostr.NostrEvent
import com.geekinasuit.agency.nostr.signEvent
import com.geekinasuit.agency.nostr.verify
import com.geekinasuit.waggleboard.core.testing.BuzzEvents
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.AUTHOR
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.CLOSED
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.DRAFT
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.MAINTAINER
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.OPEN
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.OTHER_REPO
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.OWNER
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.REPO
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.RESOLVED
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.STRANGER
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.T0
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.announcement
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.issue
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The event schema plan's reader rules (§TRUST, §STATES, §ORDER), one fixture each. */
class BoardReaderTest {
  private val MAX_SAFE_INTEGER = 9_007_199_254_740_991L

  private fun board(vararg events: NostrEvent) = BoardReader.read(REPO, events.toList())

  private fun stateOf(issue: NostrEvent, vararg events: NostrEvent): State {
    val card = board(issue, *events).cards.single { it.issueId == issue.id }
    return card.state
  }

  // Columns and cards

  @Test
  fun everyColumnIsPresentInOrderEvenWhenEmpty() {
    assertEquals(State.entries, board().columns.keys.toList())
    assertTrue(board().cards.isEmpty())
  }

  @Test
  fun cardCarriesTheIssue() {
    val issue = issue("Fix the hive", body = "It leaks.", createdAt = T0 + 5)
    val card = board(issue).cards.single()
    assertEquals(Card(issue.id, AUTHOR.pubkey, T0 + 5, "Fix the hive", State.TODO), card)
  }

  @Test
  fun titleWithoutSubjectIsTheFirstNonBlankBodyLine() {
    val issue = issue(subject = null, body = "\n  First line  \nsecond")
    assertEquals("First line", board(issue).cards.single().title)
  }

  @Test
  fun issueOfAnotherRepositoryIsNotOnTheBoard() {
    assertTrue(board(issue("Elsewhere", repo = OTHER_REPO)).cards.isEmpty())
  }

  @Test
  fun eventsThatAreNotIssuesAreNotCards() {
    val issue = issue("Real")
    val board = board(issue, announcement(), status(CLOSED, issue))
    assertEquals(listOf(issue.id), board.cards.map { it.issueId })
  }

  @Test
  fun sameIssueTwiceIsOneCard() {
    val issue = issue("Twice")
    assertEquals(1, board(issue, issue).cards.size)
  }

  // State without a status

  @Test
  fun issueWithoutStatusIsTodo() {
    assertEquals(State.TODO, stateOf(issue("New")))
  }

  @Test
  fun draftLabelAtCreationIsTriageInAnyCase() {
    assertEquals(State.TRIAGE, stateOf(issue("Rough", labels = listOf("bug", "Draft"))))
  }

  @Test
  fun statusOverridesTheDraftLabel() {
    val issue = issue("Rough", labels = listOf("draft"))
    assertEquals(State.TODO, stateOf(issue, status(OPEN, issue)))
  }

  // Which status wins

  @Test
  fun statusKindDecidesWithoutAStateTag() {
    val issue = issue("Kinds")
    assertEquals(State.TODO, stateOf(issue, status(OPEN, issue)))
    assertEquals(State.DONE, stateOf(issue, status(RESOLVED, issue)))
    assertEquals(State.CANCELLED, stateOf(issue, status(CLOSED, issue)))
    assertEquals(State.TRIAGE, stateOf(issue, status(DRAFT, issue)))
  }

  @Test
  fun newestTrustedStatusWins() {
    val issue = issue("Reopened")
    val closed = status(CLOSED, issue, createdAt = T0 + 60)
    val reopened = status(OPEN, issue, createdAt = T0 + 120)
    assertEquals(State.TODO, stateOf(issue, reopened, closed))
    assertEquals(State.CANCELLED, stateOf(issue, status(CLOSED, issue, createdAt = T0 + 180), reopened))
  }

  @Test
  fun sameSecondTieGoesToTheLowerId() {
    val issue = issue("Tied")
    val done = status(RESOLVED, issue, createdAt = T0 + 60)
    val closed = status(CLOSED, issue, createdAt = T0 + 60)
    assertNotEquals(done.id, closed.id)
    val expected = if (done.id < closed.id) State.DONE else State.CANCELLED
    assertEquals(expected, stateOf(issue, done, closed))
    assertEquals(expected, stateOf(issue, closed, done))
  }

  // Who is trusted

  @Test
  fun authorAndOwnerAreTrusted() {
    val issue = issue("Trusted")
    assertEquals(State.CANCELLED, stateOf(issue, status(CLOSED, issue, signer = AUTHOR)))
    assertEquals(State.CANCELLED, stateOf(issue, status(CLOSED, issue, signer = OWNER)))
  }

  @Test
  fun untrustedStatusIsIgnored() {
    val issue = issue("Hijack")
    assertEquals(State.TODO, stateOf(issue, status(CLOSED, issue, signer = STRANGER)))
  }

  @Test
  fun authorOfAnotherIssueIsNotTrustedOnThisOne() {
    val mine = issue("Mine")
    val theirs = issue("Theirs", signer = STRANGER, createdAt = T0 + 1)
    assertEquals(State.TODO, stateOf(mine, theirs, status(CLOSED, mine, signer = STRANGER)))
  }

  @Test
  fun untrustedStatusDoesNotBeatAnOlderTrustedOne() {
    val issue = issue("Hijack")
    val done = status(RESOLVED, issue, createdAt = T0 + 60)
    val reopened = status(OPEN, issue, signer = STRANGER, createdAt = T0 + 120)
    assertEquals(State.DONE, stateOf(issue, done, reopened))
  }

  @Test
  fun maintainerNamedByTheOwnersAnnouncementIsTrusted() {
    val issue = issue("Maintained")
    val closed = status(CLOSED, issue, signer = MAINTAINER)
    assertEquals(State.CANCELLED, stateOf(issue, announcement(maintainers = listOf(MAINTAINER.pubkey)), closed))
  }

  @Test
  fun maintainerIsNotTrustedWithoutAnAnnouncement() {
    val issue = issue("Maintained")
    assertEquals(State.TODO, stateOf(issue, status(CLOSED, issue, signer = MAINTAINER)))
  }

  @Test
  fun announcementSignedByAnyoneButTheOwnerNamesNoMaintainers() {
    val issue = issue("Maintained")
    val forged = announcement(signer = STRANGER, maintainers = listOf(MAINTAINER.pubkey))
    assertEquals(State.TODO, stateOf(issue, forged, status(CLOSED, issue, signer = MAINTAINER)))
  }

  @Test
  fun announcementWithASecondIdNamesNoMaintainers() {
    // The Buzz app takes an announcement only with exactly one `d` tag.
    val issue = issue("Maintained")
    val twoIds =
      OWNER.sign(T0, 30617, listOf(listOf("d", REPO.id), listOf("d", "other"), listOf("maintainers", MAINTAINER.pubkey)), "")
    assertEquals(State.TODO, stateOf(issue, twoIds, status(CLOSED, issue, signer = MAINTAINER)))
  }

  @Test
  fun announcementOfAnotherRepositoryNamesNoMaintainers() {
    val issue = issue("Maintained")
    val other = announcement(repo = OTHER_REPO, maintainers = listOf(MAINTAINER.pubkey))
    assertEquals(State.TODO, stateOf(issue, other, status(CLOSED, issue, signer = MAINTAINER)))
  }

  @Test
  fun newestAnnouncementDecidesTheMaintainers() {
    val issue = issue("Maintained")
    val named = announcement(maintainers = listOf(MAINTAINER.pubkey), createdAt = T0)
    val dropped = announcement(createdAt = T0 + 10)
    val closed = status(CLOSED, issue, signer = MAINTAINER)
    assertEquals(State.TODO, stateOf(issue, named, dropped, closed))
    val renamed = announcement(maintainers = listOf(MAINTAINER.pubkey), createdAt = T0 + 20)
    assertEquals(State.CANCELLED, stateOf(issue, named, dropped, renamed, closed))
  }

  // Signatures

  @Test
  fun statusWithAnotherEventsSignatureIsIgnored() {
    val issue = issue("Forged")
    val real = status(OPEN, issue, signer = OWNER, createdAt = T0 + 60)
    val forged = status(CLOSED, issue, signer = OWNER, createdAt = T0 + 120).copy(sig = real.sig)
    assertEquals(State.TODO, stateOf(issue, real, forged))
  }

  @Test
  fun statusWhoseIdDoesNotMatchItsContentIsIgnored() {
    val issue = issue("Forged")
    val altered = status(CLOSED, issue, signer = OWNER).copy(createdAt = T0 + 999)
    assertEquals(State.TODO, stateOf(issue, altered))
  }

  @Test
  fun issueWithABadSignatureIsNotOnTheBoard() {
    val issue = issue("Forged").copy(content = "changed")
    assertTrue(board(issue).cards.isEmpty())
  }

  @Test
  fun badCopyOfAnEventDoesNotHideTheRealOne() {
    val issue = issue("Real")
    val close = status(CLOSED, issue, signer = OWNER)
    val other = issue("Other", createdAt = T0 + 1)
    val badIssue = issue.copy(sig = other.sig)
    val badClose = close.copy(sig = other.sig)
    val board = BoardReader.read(REPO, listOf(badIssue, badClose, issue, close))
    assertEquals(State.CANCELLED, board.cards.single().state)
  }

  /** Signs an event whose pubkey field is written in uppercase hex, with the id computed over it. */
  private fun signedWithUppercasePubkey(
    signer: BuzzEvents.Signer,
    createdAt: Long,
    kind: Int,
    tags: List<List<String>>,
  ): NostrEvent {
    val pubkey = signer.pubkey.uppercase()
    val id = Nip01.eventId(pubkey, createdAt, kind, tags, "")
    val sig = Bip340.signHex(id, signer.secretKey, "00".repeat(32))
    return NostrEvent(id, pubkey, createdAt, kind, tags, "", sig).also { assertTrue(it.verify()) }
  }

  @Test
  fun issueWithAnUppercasePubkeyIsNotOnTheBoard() {
    val upper = signedWithUppercasePubkey(AUTHOR, T0, 1621, listOf(listOf("a", REPO.coordinate), listOf("subject", "Upper")))
    assertTrue(board(upper).cards.isEmpty())
  }

  @Test
  fun statusWithAnUppercasePubkeyIsIgnoredEvenFromAnUppercaseListedMaintainer() {
    val issue = issue("Maintained")
    val named = announcement(maintainers = listOf(MAINTAINER.pubkey.uppercase()))
    val tags = listOf(listOf("e", issue.id, "", "root"), listOf("a", REPO.coordinate))
    val close = signedWithUppercasePubkey(MAINTAINER, T0 + 60, CLOSED, tags)
    assertEquals(State.TODO, stateOf(issue, named, close))
  }

  /** Terminal output pasted into an issue: ESC (0x1b) starts every colour code. */
  private val colouredLog = "Build log:\n\u001b[31mFAILED\u001b[0m"

  private val colouredIssueTags =
    listOf(listOf("a", REPO.coordinate), listOf("p", REPO.owner), listOf("subject", "Coloured log"))

  /** Signs with the id over NIP-01's literal text, as agency computes it, and checks that id is not
   * the JSON-encoder one, so the event really is in the other form. */
  private fun literalSigned(
    signer: BuzzEvents.Signer,
    createdAt: Long,
    kind: Int,
    tags: List<List<String>>,
    content: String,
  ): NostrEvent {
    val event = signEvent(signer.secretKey, createdAt, kind, tags, content, "00".repeat(32))
    assertNotEquals(BuzzEventId.of(signer.pubkey, createdAt, kind, tags, content), event.id)
    return event
  }

  @Test
  fun issueWithAControlCharacterIsReadWithBuzzsId() {
    val id = BuzzEventId.of(AUTHOR.pubkey, T0, 1621, colouredIssueTags, colouredLog)!!
    val sig = Bip340.signHex(id, AUTHOR.secretKey, "00".repeat(32))
    val buzzSigned = NostrEvent(id, AUTHOR.pubkey, T0, 1621, colouredIssueTags, colouredLog, sig)
    assertEquals(listOf("Coloured log"), board(buzzSigned).cards.map { it.title })
  }

  @Test
  fun issueWithAControlCharacterIsReadWithNip01sLiteralId() {
    val literal = literalSigned(AUTHOR, T0, 1621, colouredIssueTags, colouredLog)
    assertEquals(listOf("Coloured log"), board(literal).cards.map { it.title })
  }

  @Test
  fun literalIdIsTheHashOfNip01sText() {
    // Written out by hand rather than with agency, so this pins the form the reader accepts: the
    // newline escaped, each ESC left as the raw byte.
    val text =
      "[0,\"${AUTHOR.pubkey}\",$T0,1621," +
        "[[\"a\",\"${REPO.coordinate}\"],[\"p\",\"${REPO.owner}\"],[\"subject\",\"Coloured log\"]]," +
        "\"Build log:\\n\u001b[31mFAILED\u001b[0m\"]"
    val literal = literalSigned(AUTHOR, T0, 1621, colouredIssueTags, colouredLog)
    assertEquals(sha256Hex(text), literal.id)
  }

  private fun sha256Hex(text: String) =
    java.security.MessageDigest.getInstance("SHA-256")
      .digest(text.toByteArray(Charsets.UTF_8))
      .joinToString("") { "%02x".format(it) }

  @Test
  fun literalIdWithABadSignatureIsDropped() {
    val literal = literalSigned(AUTHOR, T0, 1621, colouredIssueTags, colouredLog)
    val other = issue("Other")
    assertTrue(board(literal.copy(sig = other.sig)).cards.isEmpty())
  }

  @Test
  fun literalIdOverAnUnpairedSurrogateIsDropped() {
    // A lenient UTF-8 encoder writes '?' for an unpaired surrogate, which would give this text the id,
    // and so the signature, of the text with '?' in its place.
    val tags = listOf(listOf("a", REPO.coordinate), listOf("subject", "Broken"))
    val content = "x\ud800y"
    val preimage = Nip01.preimage(AUTHOR.pubkey, T0, 1621, tags, content)
    val id = sha256Hex(preimage)
    val sig = Bip340.signHex(id, AUTHOR.secretKey, "00".repeat(32))
    val lenient = NostrEvent(id, AUTHOR.pubkey, T0, 1621, tags, content, sig)
    val questionMark = lenient.copy(content = "x?y")
    assertTrue(questionMark.verify())
    assertTrue(board(lenient).cards.isEmpty())
  }

  @Test
  fun literalIdDoesNotBypassTheParserRules() {
    val tags = listOf(listOf("a", REPO.coordinate), listOf("subject", "Early"))
    val literal = literalSigned(AUTHOR, -1, 1621, tags, colouredLog)
    assertTrue(literal.verify())
    assertTrue(board(literal).cards.isEmpty())
  }

  @Test
  fun statusWithALiteralIdCounts() {
    val issue = issue("Coloured close")
    val tags = listOf(listOf("e", issue.id, "", "root"), listOf("a", REPO.coordinate))
    val close = literalSigned(OWNER, T0 + 60, CLOSED, tags, colouredLog)
    assertEquals(State.CANCELLED, stateOf(issue, close))
  }

  @Test
  fun fixtureIssueWithAControlCharacterIsOnTheBoard() {
    val coloured = issue("Coloured log", body = "Build log:\n\u001b[31mFAILED\u001b[0m")
    assertEquals(listOf("Coloured log"), board(coloured).cards.map { it.title })
  }

  @Test
  fun eventWithAnUppercaseSignatureIsDropped() {
    val issue = issue("Upper sig")
    val upperIssue = issue.copy(sig = issue.sig.uppercase()).also { assertTrue(it.verify()) }
    assertTrue(board(upperIssue).cards.isEmpty())
    val close = status(CLOSED, issue, signer = OWNER)
    val upperClose = close.copy(sig = close.sig.uppercase()).also { assertTrue(it.verify()) }
    assertEquals(State.TODO, stateOf(issue, upperClose))
  }

  @Test
  fun eventWithANegativeCreationTimeIsDropped() {
    assertTrue(board(issue("Before 1970", createdAt = -1)).cards.isEmpty())
  }

  @Test
  fun eventCreatedPastTheLargestSafeIntegerIsDropped() {
    assertEquals(1, board(issue("Last safe second", createdAt = MAX_SAFE_INTEGER)).cards.size)
    assertTrue(board(issue("Past it", createdAt = MAX_SAFE_INTEGER + 1)).cards.isEmpty())
  }

  @Test
  fun statusWithABareATagIsIgnored() {
    val issue = issue("Bare a")
    assertEquals(State.TODO, stateOf(issue, status(CLOSED, issue, extraTags = listOf(listOf("a")))))
  }

  @Test
  fun emptyDTagDoesNotCountAgainstTheAnnouncement() {
    val issue = issue("Maintained")
    val tags = listOf(listOf("d", ""), listOf("d", REPO.id), listOf("maintainers", MAINTAINER.pubkey))
    val withEmptyD = OWNER.sign(T0, 30617, tags, "")
    assertEquals(State.CANCELLED, stateOf(issue, withEmptyD, status(CLOSED, issue, signer = MAINTAINER)))
  }

  @Test
  fun forgedAnnouncementNamesNoMaintainers() {
    val issue = issue("Maintained")
    val real = announcement(createdAt = T0)
    val forged = announcement(maintainers = listOf(MAINTAINER.pubkey), createdAt = T0 + 10).copy(sig = real.sig)
    assertEquals(State.TODO, stateOf(issue, real, forged, status(CLOSED, issue, signer = MAINTAINER)))
  }

  // Which statuses belong to the issue

  @Test
  fun statusWithoutAnATagCounts() {
    val issue = issue("From the CLI")
    assertEquals(State.CANCELLED, stateOf(issue, status(CLOSED, issue, repo = null)))
  }

  @Test
  fun statusNamingAnotherRepositoryIsIgnored() {
    val issue = issue("Cross-repo")
    assertEquals(State.TODO, stateOf(issue, status(CLOSED, issue, repo = OTHER_REPO)))
  }

  @Test
  fun statusNamingThisAndAnotherRepositoryIsIgnored() {
    val issue = issue("Cross-repo")
    val both = status(CLOSED, issue, extraTags = listOf(listOf("a", OTHER_REPO.coordinate)))
    assertEquals(State.TODO, stateOf(issue, both))
  }

  @Test
  fun statusOfAnotherIssueDoesNotApply() {
    val issue = issue("Mine")
    val other = issue("Theirs", createdAt = T0 + 1)
    assertEquals(State.TODO, stateOf(issue, other, status(CLOSED, other)))
  }

  @Test
  fun statusWithTwoRootsBelongsToNeither() {
    val issue = issue("One")
    val other = issue("Two", createdAt = T0 + 1)
    val twoRoots = status(CLOSED, issue, extraTags = listOf(listOf("e", other.id, "", "root")))
    val board = board(issue, other, twoRoots)
    assertTrue(board.cards.all { it.state == State.TODO })
  }

  @Test
  fun statusNamingTheIssueWithoutTheRootMarkerIsIgnored() {
    val issue = issue("Unmarked")
    val unmarked = OWNER.sign(T0 + 60, CLOSED, listOf(listOf("e", issue.id), listOf("a", REPO.coordinate)), "")
    assertEquals(State.TODO, stateOf(issue, unmarked))
  }

  @Test
  fun extraTagsBuzzsCliAddsAreHarmless() {
    val issue = issue("Attested")
    val attested = status(CLOSED, issue, extraTags = listOf(listOf("auth", "attestation"), listOf("r", "euc")))
    assertEquals(State.CANCELLED, stateOf(issue, attested))
  }

  // The state tag

  @Test
  fun stateTagOnAnOpenStatusChoosesTheColumn() {
    val issue = issue("Working")
    assertEquals(State.IN_PROGRESS, stateOf(issue, status(OPEN, issue, state = "in-progress")))
    assertEquals(State.IN_REVIEW, stateOf(issue, status(OPEN, issue, state = "in-review")))
    assertEquals(State.TODO, stateOf(issue, status(OPEN, issue, state = "todo")))
  }

  @Test
  fun stateTagThatDoesNotMatchTheKindIsIgnored() {
    val issue = issue("Mismatch")
    assertEquals(State.DONE, stateOf(issue, status(RESOLVED, issue, state = "in-review")))
    assertEquals(State.TODO, stateOf(issue, status(OPEN, issue, state = "done")))
  }

  @Test
  fun unknownStateValueIsIgnored() {
    val issue = issue("Unknown")
    assertEquals(State.TODO, stateOf(issue, status(OPEN, issue, state = "blocked")))
  }

  @Test
  fun lastUsableStateTagWins() {
    val issue = issue("Twice")
    val tags = listOf(listOf("wb", "state", "in-progress"), listOf("wb", "state", "in-review"), listOf("wb", "state", "bogus"))
    assertEquals(State.IN_REVIEW, stateOf(issue, status(OPEN, issue, extraTags = tags)))
  }

  @Test
  fun malformedWbTagIsIgnored() {
    val issue = issue("Short tag")
    val tags = listOf(listOf("wb", "state", "in-review"), listOf("wb", "state"))
    assertEquals(State.IN_REVIEW, stateOf(issue, status(OPEN, issue, extraTags = tags)))
  }

  // Order within a column

  @Test
  fun columnIsOldestFirstThenLowerId() {
    val oldest = issue("Oldest", createdAt = T0)
    val tiedA = issue("Tied A", createdAt = T0 + 10)
    val tiedB = issue("Tied B", createdAt = T0 + 10)
    val newest = issue("Newest", createdAt = T0 + 20)
    val tied = listOf(tiedA.id, tiedB.id).sorted()
    val expected = listOf(oldest.id) + tied + newest.id
    assertEquals(expected, board(newest, tiedB, oldest, tiedA).column(State.TODO).map { it.issueId })
  }
}
