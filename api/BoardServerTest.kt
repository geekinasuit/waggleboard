package com.geekinasuit.waggleboard.api

import com.geekinasuit.agency.nostr.SecretKeyHex
import com.geekinasuit.waggleboard.core.testing.BuzzEvents
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.OWNER
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.REPO
import com.geekinasuit.waggleboard.core.testing.BuzzEvents.T0
import com.geekinasuit.waggleboard.relay.RelayReader
import com.geekinasuit.waggleboard.relay.testing.FakeBuzzRelay
import java.net.InetAddress
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The board's HTTP server, reading from a fake Buzz relay through the real reader. */
class BoardServerTest {
  private val relay = FakeBuzzRelay(members = setOf(OWNER.pubkey))
  private val client = HttpClient.newHttpClient()
  private var server: BoardServer? = null

  @After
  fun tearDown() {
    server?.close()
    relay.close()
    assertEquals(emptyList<String>(), relay.errors())
  }

  @Test
  fun servesTheBoardAsJson() {
    relay.store(BuzzEvents.announcement(), BuzzEvents.issue("Reported", createdAt = T0))
    val response = get("/api/board")

    assertEquals(200, response.statusCode())
    assertEquals("application/json; charset=utf-8", response.headers().firstValue("content-type").get())
    val todo = Json.parseToJsonElement(response.body()).jsonObject.getValue("columns").jsonArray.map { it.jsonObject }.single { it.getValue("state").jsonPrimitive.content == "todo" }
    assertEquals("Reported", todo.getValue("cards").jsonArray.single().jsonObject.getValue("title").jsonPrimitive.content)
  }

  @Test
  fun servesTheBoardAsAPage() {
    relay.store(BuzzEvents.announcement(), BuzzEvents.issue("Später: café ☕", createdAt = T0))
    val response = get("/")

    assertEquals(200, response.statusCode())
    assertEquals("text/html; charset=utf-8", response.headers().firstValue("content-type").get())
    assertTrue(response.body().contains("Später: café ☕"))
    assertTrue(response.body().contains("buzz://issue?"))
    assertTrue(response.headers().firstValue("content-security-policy").get().startsWith("default-src 'none'; style-src 'unsafe-inline'"))
    assertEquals("nosniff", response.headers().firstValue("x-content-type-options").get())
    assertEquals("no-store", response.headers().firstValue("cache-control").get())
  }

  @Test
  fun eachRequestReadsTheRelayAfresh() {
    relay.store(BuzzEvents.announcement(), BuzzEvents.issue("First", createdAt = T0))
    assertFalse(get("/").body().contains("Second"))

    relay.store(BuzzEvents.issue("Second", createdAt = T0 + 1))
    assertTrue(get("/").body().contains("Second"))
  }

  @Test
  fun aFailedReadIsABadGatewayThatSaysWhy() {
    // No announcement: the reader refuses to call the repository empty.
    val page = get("/")
    assertEquals(502, page.statusCode())
    assertTrue(page.body(), page.body().contains("no announcement"))

    val api = get("/api/board")
    assertEquals(502, api.statusCode())
    assertTrue(Json.parseToJsonElement(api.body()).jsonObject.getValue("error").jsonPrimitive.content.contains("no announcement"))
  }

  @Test
  fun onlyTheTwoPathsExist() {
    relay.store(BuzzEvents.announcement())
    for (path in listOf("/api/boardx", "/api/board/", "/index.html", "/anything", "/api")) {
      assertEquals(path, 404, get(path).statusCode())
    }
  }

  @Test
  fun onlyGetIsTaken() {
    val response =
      client.send(HttpRequest.newBuilder(url("/api/board")).POST(HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.ofString())
    assertEquals(405, response.statusCode())
    assertEquals("GET", response.headers().firstValue("allow").get())
  }

  @Test
  fun refusesARequestNamingAnotherHost() {
    // A web page that rebinds its own name to 127.0.0.1 still sends its own name as the Host.
    relay.store(BuzzEvents.announcement())
    start()
    for (host in listOf("evil.example:${port()}", "127.0.0.1:1", "localhost", "")) {
      assertTrue(host, rawStatusLine("Host: $host").contains(" 403 "))
    }
    assertTrue(rawStatusLine(null).contains(" 403 "))
    assertTrue(rawStatusLine("Host: localhost:${port()}").contains(" 200 "))
    assertTrue(rawStatusLine("Host: 127.0.0.1:${port()}").contains(" 200 "))
  }

  @Test
  fun refusesARequestFromAnotherSite() {
    // A page elsewhere can make the browser send a GET here with the right Host (an image, a
    // no-cors fetch). It cannot read the answer, but it would start a relay read with the operator's key.
    relay.store(BuzzEvents.announcement())
    start()
    val host = "Host: 127.0.0.1:${port()}"
    for (header in listOf("Sec-Fetch-Site: cross-site", "Sec-Fetch-Site: same-site", "Origin: https://evil.example", "Origin: http://127.0.0.1:1", "Origin: null")) {
      assertTrue(header, rawStatusLine(host, header).contains(" 403 "))
    }
    assertEquals(0, relay.requests().size)
    for (header in listOf("Sec-Fetch-Site: same-origin", "Sec-Fetch-Site: none", "Origin: http://127.0.0.1:${port()}", "Origin: http://localhost:${port()}")) {
      assertTrue(header, rawStatusLine(host, header).contains(" 200 "))
    }
  }

  @Test
  fun onPort80TheAddressMayLeaveOutThePort() {
    // A browser writes http://127.0.0.1:80/ as Host 127.0.0.1 and Origin http://127.0.0.1. Port 80
    // cannot be bound in a test, so this asks the request check directly.
    for (host in listOf("127.0.0.1", "localhost", "127.0.0.1:80", "localhost:80")) {
      assertEquals(host, null, BoardServer.refusal(80, host, "http://$host", "same-origin"))
    }
    for (host in listOf("127.0.0.1", "localhost")) {
      assertTrue(host, BoardServer.refusal(7317, host, null, null) != null)
    }
  }

  @Test
  fun aHostNameMatchesWhateverItsCase() {
    assertEquals(null, BoardServer.refusal(7317, "LOCALHOST:7317", "http://LocalHost:7317", "none"))
    assertTrue(BoardServer.refusal(7317, "EVIL.example:7317", null, null) != null)
  }

  @Test
  fun listensOnIpv4LoopbackOnly() {
    // The address printed and the Host accepted are 127.0.0.1, whatever the JVM prefers.
    assertEquals("127.0.0.1", start().address.address.hostAddress)
  }

  @Test
  fun mayNotBeFramed() {
    relay.store(BuzzEvents.announcement())
    assertTrue(get("/").headers().firstValue("content-security-policy").get().contains("frame-ancestors 'none'"))
  }

  @Test
  fun aPortInUseIsAnError() {
    start()
    val failed = runCatching { BoardServer.start(port(), RelayBoards(RelayReader(relay.url, { SecretKeyHex.ofHex(OWNER.secretKey.toCharArray()) }), REPO)) }
    assertTrue(failed.isFailure)
  }

  private fun start(): BoardServer =
    server ?: BoardServer.start(0, RelayBoards(RelayReader(relay.url, { SecretKeyHex.ofHex(OWNER.secretKey.toCharArray()) }), REPO)).also { server = it }

  private fun port() = start().address.port

  private fun url(path: String) = URI("http://127.0.0.1:${port()}$path")

  private fun get(path: String): HttpResponse<String> =
    client.send(HttpRequest.newBuilder(url(path)).GET().build(), HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))

  /** Java's HTTP client will not set Host, so this one writes the request itself. */
  private fun rawStatusLine(hostHeader: String?, vararg headers: String): String =
    Socket(InetAddress.getByName("127.0.0.1"), port()).use { socket ->
      val request =
        "GET /api/board HTTP/1.1\r\n" + (hostHeader?.let { "$it\r\n" } ?: "") + headers.joinToString("") { "$it\r\n" } + "Connection: close\r\n\r\n"
      socket.getOutputStream().write(request.toByteArray(Charsets.US_ASCII))
      socket.getInputStream().bufferedReader(Charsets.US_ASCII).readLine()
    }
}
