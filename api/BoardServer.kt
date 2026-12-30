package com.geekinasuit.waggleboard.api

import com.geekinasuit.waggleboard.core.BoardReader
import com.geekinasuit.waggleboard.core.RepoAddress
import com.geekinasuit.waggleboard.relay.RelayReader
import com.geekinasuit.waggleboard.ui.BoardPage
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Locale
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Where the server gets a board: the board document ([BoardJson]), or why there is none. */
fun interface BoardSource {
  fun board(): Fetched

  sealed interface Fetched {
    data class Board(val document: JsonObject) : Fetched

    data class Failed(val reason: String) : Fetched
  }
}

/** A board read from a relay on every call: what `waggleboard board` prints. */
class RelayBoards(private val reader: RelayReader, private val repo: RepoAddress) : BoardSource {
  override fun board(): BoardSource.Fetched =
    when (val read = reader.read(repo)) {
      is RelayReader.Read.Events -> BoardSource.Fetched.Board(BoardJson.of(BoardReader.read(repo, read.events)))
      is RelayReader.Read.Failed -> BoardSource.Fetched.Failed(read.reason)
    }
}

/**
 * The board over HTTP on the loopback address, for the operator's browser and programs on the same
 * machine. Two resources, both read afresh from [source] on every request (reload to update):
 * - `GET /api/board`: the board document ([BoardJson]), or `{"error": reason}` with 502 when the
 *   board could not be read;
 * - `GET /`: the board page ([BoardPage]), or an error page with 502.
 *
 * Every other path is 404 and every other method 405. A request whose `Host` is not this server's own
 * address (`127.0.0.1:<port>` or `localhost:<port>`) is refused with 403: otherwise any web page the
 * operator opens could rebind its own name to 127.0.0.1 and read the board, which the server reads
 * with the operator's key. A request a browser marks as sent from another page (an `Origin` other
 * than this server's, or a `Sec-Fetch-Site` other than `none` or `same-origin`) is refused with 403
 * too: such a page cannot read the answer, but could make the server read the relay over and over.
 * This relies on the browser sending those headers, as current browsers do (Fetch Metadata: Chrome
 * 76, Firefox 90, Safari 16.4 and later); an older browser's cross-site image request carries
 * neither and is served. Following a link here from another site is refused the same way, so the
 * address is opened by typing it, from a bookmark, or from the terminal. Requests are served one
 * at a time.
 *
 * Not guarded: a program on the same machine, which can send any headers. Every user of the machine
 * can read the board this way; M1 runs on the operator's own machine (roadmap D-4).
 */
class BoardServer private constructor(private val server: HttpServer) : AutoCloseable {
  /** The address the server listens on; its port is the one chosen when started with port 0. */
  val address: InetSocketAddress
    get() = server.address

  override fun close() = server.stop(0)

  companion object {
    /** The port `waggleboard serve` listens on unless told otherwise. */
    const val DEFAULT_PORT = 7317

    /** Listens on 127.0.0.1 at [port] (0 for any free port). Throws if the port cannot be had. */
    fun start(port: Int, source: BoardSource): BoardServer {
      // 127.0.0.1 by number: the JVM's loopback address is ::1 when it prefers IPv6, and the address
      // printed and the Host accepted are 127.0.0.1.
      val server = HttpServer.create(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port), 0)
      server.createContext("/") { exchange -> exchange.use { serve(it, source) } }
      server.start()
      return BoardServer(server)
    }

    private fun serve(exchange: HttpExchange, source: BoardSource) {
      try {
        val headers = exchange.requestHeaders
        val refusal = refusal(exchange.localAddress.port, headers.getFirst("Host"), headers.getFirst("Origin"), headers.getFirst("Sec-Fetch-Site"))
        when {
          refusal != null -> send(exchange, 403, TEXT, refusal)
          exchange.requestURI.rawPath !in PATHS -> send(exchange, 404, TEXT, "waggleboard: no such page\n")
          exchange.requestMethod != "GET" -> {
            exchange.responseHeaders.set("Allow", "GET")
            send(exchange, 405, TEXT, "waggleboard: only GET\n")
          }
          exchange.requestURI.rawPath == "/api/board" ->
            when (val fetched = source.board()) {
              is BoardSource.Fetched.Board -> send(exchange, 200, JSON, fetched.document.toString())
              is BoardSource.Fetched.Failed -> send(exchange, 502, JSON, buildJsonObject { put("error", fetched.reason) }.toString())
            }
          else ->
            when (val fetched = source.board()) {
              is BoardSource.Fetched.Board -> send(exchange, 200, HTML, BoardPage.render(fetched.document))
              is BoardSource.Fetched.Failed -> send(exchange, 502, HTML, BoardPage.error(fetched.reason))
            }
        }
      } catch (e: Exception) {
        // The JDK server drops the connection on an exception; answer instead, without the details.
        runCatching { send(exchange, 500, TEXT, "waggleboard: internal error (${e.javaClass.simpleName})\n") }
      }
    }

    private fun send(exchange: HttpExchange, status: Int, type: String, body: String) {
      val bytes = body.toByteArray(Charsets.UTF_8)
      exchange.responseHeaders.apply {
        set("Content-Type", type)
        set("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'")
        set("X-Content-Type-Options", "nosniff")
        set("Cache-Control", "no-store")
        set("Referrer-Policy", "no-referrer")
      }
      exchange.sendResponseHeaders(status, bytes.size.toLong())
      exchange.responseBody.write(bytes)
    }

    /**
     * Why a request to this server on [port] with these headers is refused, or null when it is not:
     * a [host] that is not this server's address, or an [origin] or [fetchSite] marking it as sent
     * from another page. A page elsewhere can make the browser send a GET here with the right Host;
     * it cannot read the answer, but must not start a relay read with the operator's key either.
     * Host names are compared regardless of case.
     */
    internal fun refusal(port: Int, host: String?, origin: String?, fetchSite: String?): String? {
      val own = ownOrigins(port)
      return when {
        host == null || "http://${host.lowercase(Locale.ROOT)}" !in own -> "waggleboard: not this server's address\n"
        (origin != null && origin.lowercase(Locale.ROOT) !in own) || (fetchSite != null && fetchSite !in OWN_FETCH_SITES) ->
          "waggleboard: refused a request from another page; open http://127.0.0.1:$port/ directly\n"
        else -> null
      }
    }

    /**
     * This server's origins, as a browser writes them in `Origin` and, without the scheme, in `Host`.
     * A browser leaves out HTTP's default port, 80.
     */
    private fun ownOrigins(port: Int): Set<String> {
      val authorities = setOf("127.0.0.1:$port", "localhost:$port") + if (port == 80) setOf("127.0.0.1", "localhost") else emptySet()
      return authorities.map { "http://$it" }.toSet()
    }

    private val PATHS = setOf("/", "/api/board")

    /** `Sec-Fetch-Site` values of a request the operator made: typed or bookmarked, or from this page. */
    private val OWN_FETCH_SITES = setOf("none", "same-origin")
    private const val TEXT = "text/plain; charset=utf-8"
    private const val JSON = "application/json; charset=utf-8"
    private const val HTML = "text/html; charset=utf-8"
  }
}
