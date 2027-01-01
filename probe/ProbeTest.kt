package com.geekinasuit.waggleboard.probe

import com.geekinasuit.agency.nostr.Bip340
import com.geekinasuit.agency.nostr.parseEvent
import com.geekinasuit.agency.nostr.serialize
import com.geekinasuit.waggleboard.core.BuzzEventId
import com.geekinasuit.waggleboard.core.testing.BuzzEvents
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.MAINTAINER
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.REPO
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.STRANGER
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.T0
import com.geekinasuit.waggleboard.relay.KeyFile
import com.geekinasuit.waggleboard.relay.testing.FakeBuzzRelay
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The probe's publisher, run in-process against a fake Buzz relay. */
class ProbeTest {
  @get:Rule val folder = TemporaryFolder()

  private val relay = FakeBuzzRelay(members = setOf(MAINTAINER.pubkey))
  private val out = ByteArrayOutputStream()
  private val err = ByteArrayOutputStream()

  @After
  fun tearDown() {
    relay.close()
    assertEquals(emptyList<String>(), relay.errors())
  }

  @Test
  fun keygenWritesAKeyOnlyItsOwnerCanReadAndPrintsItsPubkey() {
    assertEquals(stderr(), 0, run("keygen", "--out", "agent.key"))
    val path = folder.root.toPath().resolve("agent.key")
    assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(path)))
    val pubkey = KeyFile.read(path).useKeyBytes { Bip340.xonlyPubkeyFromKeyBytes(it) }
    assertEquals(pubkey, stdout().trim())
  }

  @Test
  fun keygenRefusesAnExistingFile() {
    val path = folder.root.toPath().resolve("agent.key")
    Files.writeString(path, "kept")
    assertEquals(1, run("keygen", "--out", "agent.key"))
    assertEquals("kept", Files.readString(path))
    assertTrue(stderr(), stderr().contains("exists"))
  }

  @Test
  fun publishSendsTheEventWithBuzzsIdAndPrintsItAsSent() {
    val issue = BuzzEvents.issue("Probe")
    val tags = """[["e","${issue.id}","","root"],["p","${REPO.owner}"],["a","${REPO.coordinate}"],["wb","state","in-review"]]"""
    val event = template("""{"kind":1630,"tags":$tags,"content":"café ☕","created_at":$T0}""")

    assertEquals(stderr(), 0, run("publish", "--relay", relay.url, "--key-file", keyFile(MAINTAINER.secretKey), "--event", event))

    val stored = relay.events().single()
    assertEquals(MAINTAINER.pubkey, stored.pubkey)
    assertEquals(1630, stored.kind)
    assertEquals(T0, stored.createdAt)
    assertEquals("café ☕", stored.content)
    assertEquals(listOf("wb", "state", "in-review"), stored.tags.last())
    assertEquals(BuzzEventId.of(stored.pubkey, stored.createdAt, stored.kind, stored.tags, stored.content), stored.id)
    assertEquals(stored.serialize(), stdout().trim())
  }

  @Test
  fun publishDatesAnEventWithoutCreatedAtNow() {
    val before = Instant.now().epochSecond
    assertEquals(stderr(), 0, run("publish", "--relay", relay.url, "--key-file", keyFile(MAINTAINER.secretKey), "--event", template("""{"kind":1,"content":"hi"}""")))
    val createdAt = relay.events().single().createdAt
    assertTrue("$createdAt", createdAt in before..Instant.now().epochSecond)
  }

  @Test
  fun publishReportsARefusedLogin() {
    assertEquals(2, run("publish", "--relay", relay.url, "--key-file", keyFile(STRANGER.secretKey), "--event", template("""{"kind":1,"content":"hi"}""")))
    assertTrue(stderr(), stderr().contains("the relay refused the login: restricted: not a relay member"))
    assertEquals(emptyList<Any>(), relay.events())
  }

  @Test
  fun publishReportsARefusedEvent() {
    relay.refuseEvents("blocked: not here")
    assertEquals(2, run("publish", "--relay", relay.url, "--key-file", keyFile(MAINTAINER.secretKey), "--event", template("""{"kind":1,"content":"hi"}""")))
    assertTrue(stderr(), stderr().contains("blocked: not here"))
    assertEquals(emptyList<Any>(), relay.events())
    assertEquals("", stdout())
  }

  @Test
  fun publishRefusesAnEventWhoseIdBuzzWouldComputeDifferently() {
    assertEquals(1, run("publish", "--relay", relay.url, "--key-file", keyFile(MAINTAINER.secretKey), "--event", template("""{"kind":1,"content":"\u0001"}""")))
    assertTrue(stderr(), stderr().contains("D-12"))
    assertEquals(emptyList<Any>(), relay.events())
  }

  @Test
  fun publishRefusesATemplateWithAnUnknownKey() {
    assertEquals(1, run("publish", "--relay", relay.url, "--key-file", keyFile(MAINTAINER.secretKey), "--event", template("""{"kind":1,"id":"x"}""")))
    assertTrue(stderr(), stderr().contains("[id]"))
    assertEquals(emptyList<Any>(), relay.events())
  }

  @Test
  fun fetchPrintsMatchingEventsOldestFirst() {
    val issue = BuzzEvents.issue("Probe")
    val other = BuzzEvents.issue("Other", createdAt = T0 + 1)
    val later = BuzzEvents.status(1630, issue, state = "in-review", createdAt = T0 + 120)
    val earlier = BuzzEvents.status(1630, issue, state = "in-progress", createdAt = T0 + 60)
    relay.store(issue, other, later, earlier, BuzzEvents.status(1630, other), BuzzEvents.status(1631, issue))
    val key = keyFile(MAINTAINER.secretKey)

    assertEquals(stderr(), 0, run("fetch", "--relay", relay.url, "--key-file", key, "--kind", "1630", "--tag", "e=${issue.id}"))
    assertEquals(listOf(earlier, later), stdout().lines().filter { it.isNotEmpty() }.map { parseEvent(it) })

    out.reset()
    assertEquals(stderr(), 0, run("fetch", "--relay", relay.url, "--key-file", key, "--kind", "1630", "--kind", "1631", "--tag", "e=${issue.id}", "--id", later.id))
    assertEquals(listOf(later.serialize()), stdout().lines().filter { it.isNotEmpty() })
  }

  @Test
  fun anUnknownCommandIsAUsageError() {
    assertEquals(1, run("post"))
    assertTrue(stderr(), stderr().contains("usage:"))
  }

  private fun run(vararg args: String): Int = Probe.run(args.toList(), folder.root.toPath(), PrintStream(out, true, "UTF-8"), PrintStream(err, true, "UTF-8"))

  private fun stdout(): String = out.toString("UTF-8")

  private fun stderr(): String = err.toString("UTF-8")

  private fun keyFile(secretKey: String): String {
    val path: Path = Files.createTempFile(folder.root.toPath(), "key", "")
    Files.writeString(path, secretKey)
    Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))
    return path.toString()
  }

  private fun template(json: String): String {
    val path = Files.createTempFile(folder.root.toPath(), "event", ".json")
    Files.writeString(path, json)
    return path.toString()
  }
}
