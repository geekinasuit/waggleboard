package com.geekinasuit.waggleboard.api

import com.geekinasuit.waggleboard.core.testing.BuzzEvents
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.MAINTAINER
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.OWNER
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.REPO
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.T0
import com.geekinasuit.waggleboard.relay.testing.FakeBuzzRelay
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.PrintStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The `waggleboard` command, run in-process against a fake Buzz relay. */
class CliTest {
  @get:Rule val folder = TemporaryFolder()

  private val relay = FakeBuzzRelay(members = setOf(OWNER.pubkey))
  private val out = ByteArrayOutputStream()
  private val err = ByteArrayOutputStream()

  @After
  fun tearDown() {
    relay.close()
    assertEquals(emptyList<String>(), relay.errors())
  }

  @Test
  fun printsTheBoardAsJson() {
    val reported = BuzzEvents.issue("Reported", createdAt = T0)
    val fixed = BuzzEvents.issue("Fixed", createdAt = T0 + 1)
    val wontDo = BuzzEvents.issue("Won't do", createdAt = T0 + 2)
    val later = BuzzEvents.issue("Später: café ☕", createdAt = T0 + 3)
    relay.store(
      BuzzEvents.announcement(maintainers = listOf(MAINTAINER.pubkey)),
      later,
      reported,
      fixed,
      wontDo,
      BuzzEvents.status(BuzzEvents.RESOLVED, fixed, signer = MAINTAINER, createdAt = T0 + 10),
      BuzzEvents.status(BuzzEvents.CLOSED, wontDo, createdAt = T0 + 11),
    )

    assertEquals(stderr(), 0, run("board", "--relay", relay.url, "--repo", "${REPO.owner}:${REPO.id}", "--key-file", keyFile()))

    val board = Json.parseToJsonElement(out.toString(Charsets.UTF_8)).jsonObject
    assertEquals(REPO.owner, board.getValue("repo").jsonObject.getValue("owner").jsonPrimitive.content)
    assertEquals(REPO.id, board.getValue("repo").jsonObject.getValue("id").jsonPrimitive.content)
    val columns = board.getValue("columns").jsonArray.map { it.jsonObject }
    assertEquals(
      listOf("triage", "todo", "in-progress", "in-review", "done", "cancelled"),
      columns.map { it.getValue("state").jsonPrimitive.content },
    )
    // Board order within a column: oldest first.
    assertEquals(listOf("Reported", "Später: café ☕"), titles(columns, "todo"))
    assertEquals(listOf("Fixed"), titles(columns, "done"))
    assertEquals(listOf("Won't do"), titles(columns, "cancelled"))
    val card = columns.single { it.getValue("state").jsonPrimitive.content == "done" }.getValue("cards").jsonArray.single().jsonObject
    assertEquals(fixed.id, card.getValue("id").jsonPrimitive.content)
    assertEquals(fixed.pubkey, card.getValue("author").jsonPrimitive.content)
    assertEquals(fixed.createdAt, card.getValue("createdAt").jsonPrimitive.long)
    assertFalse("createdAt is a JSON number", card.getValue("createdAt").jsonPrimitive.isString)
  }

  @Test
  fun aFailedReadExitsOneAndSaysWhy() {
    // No announcement by the owner: the reader refuses to show an empty board.
    assertEquals(1, run("board", "--relay", relay.url, "--repo", "${REPO.owner}:${REPO.id}", "--key-file", keyFile()))
    assertEquals("", out.toString(Charsets.UTF_8))
    assertTrue(stderr(), stderr().contains("no announcement"))
  }

  @Test
  fun refusesAMalformedCommandLine() {
    val repo = "${REPO.owner}:${REPO.id}"
    val key = keyFile()
    val bad =
      listOf(
        listOf(),
        listOf("dance"),
        listOf("board", "--repo", repo, "--key-file", key),
        listOf("board", "--relay", relay.url, "--key-file", key),
        listOf("board", "--relay", relay.url, "--repo", repo),
        listOf("board", "--relay", "https://example.com", "--repo", repo, "--key-file", key),
        listOf("board", "--relay", relay.url, "--repo", "not-a-pubkey:repo", "--key-file", key),
        listOf("board", "--relay", relay.url, "--repo", "${REPO.owner}:", "--key-file", key),
        listOf("board", "--relay", relay.url, "--repo", repo, "--key-file", key, "--extra"),
        listOf("board", "--relay", relay.url, "--relay", relay.url, "--repo", repo, "--key-file", key),
        listOf("board", "--relay"),
        listOf("board", "--relay", relay.url, "--repo", repo, "--key-file"),
        listOf("board", "--relay", relay.url, "--repo", repo, "--key-file", "--repo"),
        listOf("board", "--relay", relay.url, "--repo", repo, "--key-file", ""),
        listOf("board", "--relay", relay.url, "--repo", repo, "--key-file", "--extra"),
        // A bad relay is refused before the key is read: a missing key would fail the read with exit 1.
        listOf("board", "--relay", "ws://", "--repo", repo, "--key-file", "/nonexistent/key"),
        listOf("board", "--relay", "ws://127.0.0.1:99999", "--repo", repo, "--key-file", key),
        listOf("board", "--relay", "ws://127.0.0.1:0", "--repo", repo, "--key-file", key),
        listOf("board", "--relay", "ws://127.0.0.1/#part", "--repo", repo, "--key-file", key),
        listOf("board", "--relay", "ws://name:secret@127.0.0.1", "--repo", repo, "--key-file", key),
        listOf("board", "--relay", "ws://127.0.0.1/?token=secret", "--repo", repo, "--key-file", key),
        listOf("board", "--relay", "ws://", "--repo", repo, "--key-file", key),
        listOf("board", "--relay", "ws:///relay", "--repo", repo, "--key-file", key),
        listOf("board", "--relay", "ws://exa mple", "--repo", repo, "--key-file", key),
        // `--port` is serve's alone, and a port is 0 to 65535 in decimal.
        listOf("board", "--relay", relay.url, "--repo", repo, "--key-file", key, "--port", "7317"),
        listOf("serve", "--relay", relay.url, "--repo", repo, "--key-file", key, "--port", "65536"),
        listOf("serve", "--relay", relay.url, "--repo", repo, "--key-file", key, "--port", "-1"),
        listOf("serve", "--relay", relay.url, "--repo", repo, "--key-file", key, "--port", "http"),
        listOf("serve", "--relay", relay.url, "--repo", repo, "--key-file", key, "--port", "99999999999"),
        listOf("serve", "--relay", relay.url, "--repo", repo, "--key-file", key, "--port"),
        listOf("serve", "--relay", "https://example.com", "--repo", repo, "--key-file", key),
      )
    for (args in bad) {
      out.reset()
      err.reset()
      assertEquals("$args", 2, run(*args.toTypedArray()))
      assertEquals("$args", "", out.toString(Charsets.UTF_8))
      assertTrue("$args: ${stderr()}", stderr().contains("usage"))
    }
    assertTrue(relay.requests().isEmpty())
  }

  @Test
  fun aRepositoryIdMayHoldAColon() {
    val repo = BuzzEvents.REPO.copy(id = "a:b")
    relay.store(BuzzEvents.announcement(repo = repo))
    assertEquals(stderr(), 0, run("board", "--relay", relay.url, "--repo", "${repo.owner}:a:b", "--key-file", keyFile()))
    val board = Json.parseToJsonElement(out.toString(Charsets.UTF_8)).jsonObject
    assertEquals("a:b", board.getValue("repo").jsonObject.getValue("id").jsonPrimitive.content)
  }

  @Test
  fun aBoardThatCannotBeWrittenExitsOne() {
    relay.store(BuzzEvents.announcement())
    val broken = PrintStream(object : OutputStream() { override fun write(b: Int) = throw IOException("disk full") }, true)
    val status =
      Cli.run(
        listOf("board", "--relay", relay.url, "--repo", "${REPO.owner}:${REPO.id}", "--key-file", keyFile()),
        broken,
        PrintStream(err, true, Charsets.UTF_8),
      )
    assertEquals(1, status)
    assertTrue(stderr(), stderr().contains("could not write the board"))
  }

  @Test
  fun aKeyFileNamedLikeAFlagIsGivenWithAPath() {
    relay.store(BuzzEvents.announcement())
    val path = folder.root.toPath().resolve("--key")
    Files.writeString(path, OWNER.secretKey + "\n")
    Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))
    assertEquals(stderr(), 0, run("board", "--relay", relay.url, "--repo", "${REPO.owner}:${REPO.id}", "--key-file", "./--key"))
  }

  @Test
  fun aRelativeKeyPathIsTakenFromTheWorkingDirectory() {
    relay.store(BuzzEvents.announcement())
    keyFile()
    assertEquals(stderr(), 0, run("board", "--relay", relay.url, "--repo", "${REPO.owner}:${REPO.id}", "--key-file", "key"))
  }

  @Test
  fun servesTheBoardUntilToldToStop() {
    relay.store(BuzzEvents.announcement(), BuzzEvents.issue("Reported", createdAt = T0))
    var page = ""
    var port = 0
    val status =
      Cli.run(
        listOf("serve", "--relay", relay.url, "--repo", "${REPO.owner}:${REPO.id}", "--key-file", keyFile(), "--port", "0"),
        PrintStream(out, true, Charsets.UTF_8),
        PrintStream(err, true, Charsets.UTF_8),
        whileServing = { server ->
          port = server.address.port
          page = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI("http://127.0.0.1:$port/")).build(), HttpResponse.BodyHandlers.ofString()).body()
        },
      )

    assertEquals(stderr(), 0, status)
    assertTrue(page, page.contains("Reported"))
    assertEquals("waggleboard: serving http://127.0.0.1:$port/\n", out.toString(Charsets.UTF_8))
    // Stopped once whileServing returned.
    assertTrue(runCatching { Socket(InetAddress.getByName("127.0.0.1"), port).close() }.isFailure)
  }

  @Test
  fun anAddressThatCannotBeWrittenStopsTheServer() {
    relay.store(BuzzEvents.announcement())
    val broken = PrintStream(object : OutputStream() { override fun write(b: Int) = throw IOException("pipe closed") }, true)
    var served = false
    val status =
      Cli.run(
        listOf("serve", "--relay", relay.url, "--repo", "${REPO.owner}:${REPO.id}", "--key-file", keyFile(), "--port", "0"),
        broken,
        PrintStream(err, true, Charsets.UTF_8),
        whileServing = { served = true },
      )
    assertEquals(1, status)
    assertFalse(served)
    assertTrue(stderr(), stderr().contains("could not write the address"))
  }

  @Test
  fun aPortInUseExitsOneAndSaysWhy() {
    ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { taken ->
      val status = run("serve", "--relay", relay.url, "--repo", "${REPO.owner}:${REPO.id}", "--key-file", keyFile(), "--port", "${taken.localPort}")
      assertEquals(1, status)
      assertTrue(stderr(), stderr().contains("could not listen on 127.0.0.1:${taken.localPort}"))
    }
  }

  private fun run(vararg args: String): Int =
    Cli.run(
      args.toList(),
      PrintStream(out, true, Charsets.UTF_8),
      PrintStream(err, true, Charsets.UTF_8),
      workingDir = folder.root.toPath(),
    )

  private fun stderr(): String = err.toString(Charsets.UTF_8)

  private fun titles(columns: List<JsonObject>, state: String): List<String> =
    columns.single { it.getValue("state").jsonPrimitive.content == state }.getValue("cards").jsonArray.map {
      it.jsonObject.getValue("title").jsonPrimitive.content
    }

  private fun keyFile(): String {
    val path: Path = folder.root.toPath().resolve("key")
    if (!Files.exists(path)) {
      Files.writeString(path, OWNER.secretKey + "\n")
      Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))
    }
    return path.toString()
  }
}
