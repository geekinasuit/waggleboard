package com.geekinasuit.waggleboard.probe

import com.geekinasuit.agency.nostr.AuthResult
import com.geekinasuit.agency.nostr.Bip340
import com.geekinasuit.agency.nostr.ConnectResult
import com.geekinasuit.agency.nostr.NostrEvent
import com.geekinasuit.agency.nostr.NostrFilter
import com.geekinasuit.agency.nostr.PublishResult
import com.geekinasuit.agency.nostr.RelayConfig
import com.geekinasuit.agency.nostr.RelayConnection
import com.geekinasuit.agency.nostr.RelayMessage
import com.geekinasuit.agency.nostr.SecretKeyHex
import com.geekinasuit.agency.nostr.SubscribeResult
import com.geekinasuit.agency.nostr.serialize
import com.geekinasuit.agency.nostr.signEvent
import com.geekinasuit.waggleboard.core.BuzzEventId
import com.geekinasuit.waggleboard.relay.KeyFile
import java.io.PrintStream
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import java.util.HexFormat
import kotlin.system.exitProcess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * `waggleboard-probe`: the test-only publisher for the relay probe (route to the agent demo, steps 4a
 * and 4b). Buzz's CLI as the Buzz app bundles it (0.5.18) cannot add waggleboard's `wb` tags to a
 * status or a `maintainers` tag to an announcement, so the probe signs and sends its events with this.
 * It is not waggleboard's writer: it publishes whatever event it is given, checking nothing the schema
 * asks of a writer. Keys are read from files ([KeyFile]), never from the command line.
 *
 * - `keygen --out <path>` writes a new secret key as 64 hex characters to a new file only its owner can
 *   read, and prints its pubkey.
 * - `publish --relay <url> --key-file <path> --event <path>` signs the event in the file (a JSON object
 *   with `kind`, `tags`, `content` and optionally `created_at`, else now), logs in, sends it, and prints
 *   it as sent once the relay accepts it. The id is the one Buzz computes (roadmap D-12): an event whose
 *   id would differ between Buzz's form and NIP-01's is refused before anything is sent.
 * - `fetch --relay <url> --key-file <path> --kind <k>… [--tag <letter>=<value>]… [--id <id>]…` logs in,
 *   asks for one page (up to 1,000) of those kinds and tag values, and prints each event the relay
 *   gives as a JSON line, oldest first, only those with a listed `--id` if any are given.
 *
 * Exit 0 done, 1 usage or a bad input file, 2 the relay refused or could not be reached.
 */
object Probe {
  private val TIMEOUT: Duration = Duration.ofSeconds(30)

  fun run(args: List<String>, workingDir: Path, out: PrintStream, err: PrintStream): Int =
    try {
      when (args.firstOrNull()) {
        "keygen" -> keygen(Flags.parse(args.drop(1), setOf("--out")), workingDir, out)
        "publish" -> publish(Flags.parse(args.drop(1), setOf("--relay", "--key-file", "--event")), workingDir, out)
        "fetch" -> fetch(Flags.parse(args.drop(1), setOf("--relay", "--key-file", "--kind", "--tag", "--id"), repeatable = setOf("--kind", "--tag", "--id")), workingDir, out)
        else -> throw Usage("the command is keygen, publish or fetch")
      }
    } catch (e: Usage) {
      err.println("waggleboard-probe: ${e.message}")
      err.println(USAGE)
      1
    } catch (e: BadInput) {
      err.println("waggleboard-probe: ${e.message}")
      1
    } catch (e: RelayFailed) {
      err.println("waggleboard-probe: ${e.message}")
      2
    }

  private fun keygen(flags: Flags, workingDir: Path, out: PrintStream): Int {
    val path = workingDir.resolve(flags.one("--out"))
    val random = SecureRandom()
    while (true) {
      val key = ByteArray(32).also { random.nextBytes(it) }
      // Not every 32 bytes is a secp256k1 secret key (zero, or at least the group order): draw again.
      val pubkey =
        try {
          Bip340.xonlyPubkeyFromKeyBytes(key)
        } catch (e: RuntimeException) {
          key.fill(0)
          continue
        }
      val hex = HexFormat.of().formatHex(key).toByteArray(Charsets.US_ASCII)
      key.fill(0)
      try {
        // Created with owner-only permissions, so the key is never readable by others, even briefly.
        Files.createFile(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        Files.write(path, hex + '\n'.code.toByte())
      } catch (e: FileAlreadyExistsException) {
        throw BadInput("$path exists; keygen writes only a new file")
      } finally {
        hex.fill(0)
      }
      out.println(pubkey)
      return 0
    }
  }

  private fun publish(flags: Flags, workingDir: Path, out: PrintStream): Int {
    val template = readTemplate(workingDir.resolve(flags.one("--event")))
    val key = readKey(workingDir.resolve(flags.one("--key-file")))
    val event =
      try {
        val aux = HexFormat.of().formatHex(ByteArray(32).also { SecureRandom().nextBytes(it) })
        key.useKeyBytes { signEvent(it, template.createdAt, template.kind, template.tags, template.content, aux) }
      } catch (e: RuntimeException) {
        key.clear()
        throw BadInput("could not sign the event: ${e.message ?: e.javaClass.simpleName}")
      }
    if (BuzzEventId.of(event.pubkey, event.createdAt, event.kind, event.tags, event.content) != event.id) {
      key.clear()
      throw BadInput("the event holds a control character Buzz and NIP-01 escape differently, so its id is not the one Buzz computes (roadmap D-12)")
    }
    connected(flags.one("--relay"), key) { connection ->
      when (val result = connection.publish(event, TIMEOUT)) {
        PublishResult.Accepted -> Unit
        is PublishResult.Rejected -> throw RelayFailed("the relay refused ${event.id}: ${printable(result.message)}")
        is PublishResult.Failed -> throw RelayFailed("could not publish ${event.id}: ${printable(result.detail)}")
      }
    }
    out.println(event.serialize())
    return 0
  }

  private fun fetch(flags: Flags, workingDir: Path, out: PrintStream): Int {
    val kinds = flags.all("--kind").map { it.toIntOrNull()?.takeIf { k -> k in 0..65535 } ?: throw Usage("--kind is 0 to 65535, was '$it'") }
    if (kinds.isEmpty()) throw Usage("fetch needs at least one --kind")
    val tags =
      flags.all("--tag").groupBy(
        { it.substringBefore('=', "").singleOrNull()?.takeIf { c -> c in 'a'..'z' || c in 'A'..'Z' } ?: throw Usage("--tag is <letter>=<value>, was '$it'") },
        { it.substringAfter('=') },
      )
    val ids = flags.all("--id").toSet()
    val key = readKey(workingDir.resolve(flags.one("--key-file")))
    val events = mutableMapOf<String, NostrEvent>()
    connected(flags.one("--relay"), key) { connection ->
      val sent = connection.subscribe("probe", listOf(NostrFilter(kinds = kinds, tags = tags, limit = 1_000)), TIMEOUT)
      if (sent is SubscribeResult.Failed) throw RelayFailed("could not send the request: ${printable(sent.detail)}")
      val deadline = Instant.now().plus(TIMEOUT)
      while (true) {
        val left = Duration.between(Instant.now(), deadline)
        if (left.isNegative || left.isZero) throw RelayFailed("the relay did not finish answering within $TIMEOUT")
        when (val message = connection.receive(left) ?: throw RelayFailed("no answer: ${printable(connection.failureReason() ?: "timed out")}")) {
          is RelayMessage.Event -> if (message.subscriptionId == "probe") events.putIfAbsent(message.event.id, message.event)
          is RelayMessage.Eose -> if (message.subscriptionId == "probe") break
          is RelayMessage.Closed -> if (message.subscriptionId == "probe") throw RelayFailed("the relay refused the request: ${printable(message.message)}")
          else -> Unit
        }
      }
    }
    events.values
      .filter { ids.isEmpty() || it.id in ids }
      .sortedWith(compareBy<NostrEvent> { it.createdAt }.thenBy { it.id })
      .forEach { out.println(it.serialize()) }
    return 0
  }

  /** Connects to [relayUrl], logs in with [key] and runs [block]; the connection clears [key] when it closes. */
  private fun connected(relayUrl: String, key: SecretKeyHex, block: (RelayConnection) -> Unit) {
    if (!relayUrl.startsWith("ws://") && !relayUrl.startsWith("wss://")) {
      key.clear()
      throw Usage("a relay URL starts ws:// or wss://, was '$relayUrl'")
    }
    val connection = RelayConnection(RelayConfig(relayUrl, key))
    try {
      val connected = connection.connect(TIMEOUT)
      if (connected is ConnectResult.Failed) throw RelayFailed("could not connect to $relayUrl: ${printable(connected.detail)}")
      when (val login = connection.authenticate(TIMEOUT)) {
        AuthResult.Authenticated -> Unit
        is AuthResult.Refused -> throw RelayFailed("the relay refused the login: ${printable(login.message)}")
        is AuthResult.Failed -> throw RelayFailed("could not log in: ${printable(login.detail)}")
      }
      block(connection)
    } finally {
      connection.close()
    }
  }

  private fun readKey(path: Path): SecretKeyHex =
    try {
      KeyFile.read(path)
    } catch (e: Exception) {
      throw BadInput("could not read the key: ${e.message ?: e.javaClass.simpleName}")
    }

  private class Template(val kind: Int, val tags: List<List<String>>, val content: String, val createdAt: Long)

  private fun readTemplate(path: Path): Template {
    val obj =
      try {
        Json.parseToJsonElement(Files.readString(path)).jsonObject
      } catch (e: Exception) {
        throw BadInput("$path is not a JSON object: ${e.message ?: e.javaClass.simpleName}")
      }
    val unknown = obj.keys - setOf("kind", "tags", "content", "created_at")
    if (unknown.isNotEmpty()) throw BadInput("$path has keys an event template does not: ${unknown.sorted()}")
    return try {
      Template(
        kind = obj.getValue("kind").jsonPrimitive.int.also { require(it in 0..65535) { "kind is 0 to 65535" } },
        tags = (obj["tags"] ?: JsonArray(emptyList())).jsonArray.map { tag -> tag.jsonArray.map { (it as JsonPrimitive).also { p -> require(p.isString) { "tag elements are strings" } }.content } },
        content = (obj["content"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: if (obj["content"] == null) "" else error("content is a string"),
        createdAt = obj["created_at"]?.jsonPrimitive?.long?.also { require(it >= 0) { "created_at is zero or more" } } ?: Instant.now().epochSecond,
      )
    } catch (e: Exception) {
      throw BadInput("$path is not an event template (kind, tags, content, created_at): ${e.message ?: e.javaClass.simpleName}")
    }
  }

  /** Relay text: at most 200 characters, control and format characters shown as `?`. */
  private fun printable(text: String): String =
    text.take(200).map { if (it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt()) '?' else it }.joinToString("")

  private class Flags(private val values: Map<String, List<String>>) {
    fun one(name: String): String = values[name]?.single() ?: throw Usage("$name is required")

    fun all(name: String): List<String> = values[name].orEmpty()

    companion object {
      fun parse(args: List<String>, allowed: Set<String>, repeatable: Set<String> = emptySet()): Flags {
        if (args.size % 2 != 0) throw Usage("each flag takes a value")
        val values = mutableMapOf<String, MutableList<String>>()
        for ((name, value) in args.chunked(2).map { it[0] to it[1] }) {
          if (name !in allowed) throw Usage("unknown flag $name")
          if (name in values && name !in repeatable) throw Usage("$name given twice")
          values.getOrPut(name) { mutableListOf() } += value
        }
        return Flags(values)
      }
    }
  }

  private class Usage(message: String) : Exception(message)

  private class BadInput(message: String) : Exception(message)

  private class RelayFailed(message: String) : Exception(message)

  private const val USAGE =
    "usage: waggleboard-probe keygen --out <path>\n" +
      "       waggleboard-probe publish --relay <ws:// or wss:// URL> --key-file <path> --event <path>\n" +
      "       waggleboard-probe fetch --relay <ws:// or wss:// URL> --key-file <path> --kind <k>... [--tag <letter>=<value>]... [--id <id>]..."
}

fun main(args: Array<String>) {
  exitProcess(Probe.run(args.toList(), Paths.get("").toAbsolutePath(), System.out, System.err))
}
