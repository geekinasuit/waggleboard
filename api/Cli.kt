package com.geekinasuit.waggleboard.api

import com.geekinasuit.waggleboard.core.BoardReader
import com.geekinasuit.waggleboard.core.RepoAddress
import com.geekinasuit.waggleboard.relay.KeyFile
import com.geekinasuit.waggleboard.relay.RelayReader
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.IOException
import java.io.PrintStream
import java.net.URI
import java.net.URISyntaxException
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import kotlin.system.exitProcess

/**
 * The `waggleboard` command.
 *
 * `waggleboard board --relay <ws:// or wss:// URL> --repo <owner pubkey>:<repo id> --key-file <path>`
 * reads the repository's events from the relay, logged in with the key in the file ([KeyFile]), and
 * prints the board as JSON ([BoardJson]). Exit status: 0 on success, 1 when the read or the write
 * of the board fails (the reason on stderr), 2 for a command line it does not take. A flag's value
 * may not be empty or start `--`, so a key file named like a flag is given as `./--key`.
 *
 * `waggleboard serve` takes the same flags and an optional `--port` (default 7317, 0 for any free
 * port), and serves the board on 127.0.0.1 ([BoardServer]) until stopped. It prints the address it
 * serves. Exit status 1 when it cannot listen on the port, 2 for a command line it does not take.
 */
object Cli {
  private const val USAGE =
    "usage: waggleboard board --relay <ws:// or wss:// URL> --repo <owner pubkey>:<repo id> --key-file <path>\n" +
      "       waggleboard serve --relay <ws:// or wss:// URL> --repo <owner pubkey>:<repo id> --key-file <path> [--port <port>]"

  /** The flags each command takes: all of [required], any of [optional]. */
  private class Flags(val required: Set<String>, val optional: Set<String> = emptySet()) {
    val all = required + optional
  }

  private val READ_FLAGS = setOf("--relay", "--repo", "--key-file")
  private val COMMANDS = mapOf("board" to Flags(READ_FLAGS), "serve" to Flags(READ_FLAGS, setOf("--port")))
  private val PUBKEY = Regex("[0-9a-f]{64}")
  private val PORT = Regex("[0-9]{1,5}")

  /**
   * Runs the command in [args]; a relative `--key-file` is taken from [workingDir]. Returns the exit
   * status. `serve` calls [whileServing] once it listens and stops serving when that returns; by
   * default that is never.
   */
  fun run(
    args: List<String>,
    out: PrintStream,
    err: PrintStream,
    workingDir: Path = Path.of(""),
    whileServing: (BoardServer) -> Unit = { CountDownLatch(1).await() },
  ): Int {
    val command =
      try {
        parse(args, workingDir)
      } catch (e: UsageError) {
        err.println("${e.message}\n$USAGE")
        return 2
      }
    return if (command.port == null) board(command, out, err) else serve(command, command.port, out, err, whileServing)
  }

  private fun serve(command: Command, port: Int, out: PrintStream, err: PrintStream, whileServing: (BoardServer) -> Unit): Int {
    val server =
      try {
        BoardServer.start(port, RelayBoards(command.reader, command.repo))
      } catch (e: IOException) {
        err.println("waggleboard: could not listen on 127.0.0.1:$port: ${e.message}")
        return 1
      }
    return server.use {
      out.println("waggleboard: serving http://127.0.0.1:${it.address.port}/")
      // Unprinted, the address (any free port, with --port 0) is unknown to whoever started this.
      if (out.checkError()) {
        err.println("waggleboard: could not write the address it serves; stopping")
        return@use 1
      }
      whileServing(it)
      0
    }
  }

  private fun board(command: Command, out: PrintStream, err: PrintStream): Int {
    return when (val read = command.reader.read(command.repo)) {
      is RelayReader.Read.Events -> {
        out.println(BoardJson.of(BoardReader.read(command.repo, read.events)))
        // PrintStream keeps write errors to itself; a board that did not reach its reader is a failure.
        if (out.checkError()) {
          err.println("waggleboard: could not write the board")
          1
        } else {
          0
        }
      }
      is RelayReader.Read.Failed -> {
        err.println("waggleboard: ${read.reason}")
        1
      }
    }
  }

  /** A command to run; [port] is set for `serve` only. */
  private class Command(val reader: RelayReader, val repo: RepoAddress, val port: Int?)

  private class UsageError(message: String) : Exception(message)

  private fun parse(args: List<String>, workingDir: Path): Command {
    if (args.isEmpty()) usage("no command given")
    val flags = COMMANDS[args[0]] ?: usage("unknown command '${args[0]}'")
    val values = mutableMapOf<String, String>()
    var i = 1
    while (i < args.size) {
      val flag = args[i]
      if (flag !in flags.all) usage("unknown argument '$flag'")
      if (flag in values) usage("$flag given twice")
      if (i + 1 >= args.size || args[i + 1].startsWith("--")) usage("$flag needs a value")
      if (args[i + 1].isEmpty()) usage("$flag is empty")
      values[flag] = args[i + 1]
      i += 2
    }
    for (flag in flags.required) if (flag !in values) usage("$flag is required")
    val relay = values.getValue("--relay")
    val uri = try { URI(relay) } catch (e: URISyntaxException) { usage("--relay is not a URL: ${e.reason}") }
    if ((uri.scheme != "ws" && uri.scheme != "wss") || uri.host == null) usage("--relay is a ws:// or wss:// URL with a host")
    if (uri.port != -1 && uri.port !in 1..65535) usage("--relay's port is not 1 to 65535")
    if (uri.fragment != null) usage("--relay may not have a #fragment")
    // The relay's URL appears in error messages, so it may not carry a password or a token.
    if (uri.userInfo != null) usage("--relay may not carry a user name or password")
    if (uri.rawQuery != null) usage("--relay may not have a ?query")
    val repo = repo(values.getValue("--repo"))
    val keyFile = workingDir.resolve(values.getValue("--key-file"))
    val reader =
      try {
        RelayReader(relay, { KeyFile.read(keyFile) })
      } catch (e: IllegalArgumentException) {
        usage(e.message ?: "bad --relay")
      }
    val port =
      when {
        args[0] != "serve" -> null
        "--port" !in values -> BoardServer.DEFAULT_PORT
        else -> values.getValue("--port").takeIf { PORT.matches(it) }?.toInt()?.takeIf { it in 0..65535 } ?: usage("--port is 0 to 65535")
      }
    return Command(reader, repo, port)
  }

  /** `<owner pubkey>:<repo id>`, split at the first colon: a pubkey has none, a repository id may. */
  private fun repo(value: String): RepoAddress {
    val colon = value.indexOf(':')
    if (colon < 0) usage("--repo is <owner pubkey>:<repo id>")
    val owner = value.substring(0, colon)
    val id = value.substring(colon + 1)
    if (!PUBKEY.matches(owner)) usage("--repo's owner is a pubkey written as 64 lowercase hex characters")
    if (id.isEmpty()) usage("--repo's repository id is empty")
    return RepoAddress(owner, id)
  }

  private fun usage(message: String): Nothing = throw UsageError("waggleboard: $message")
}

/**
 * Writes UTF-8 whatever the locale: JSON is UTF-8, and `System.out` would turn other characters to `?`.
 * Under `bazel run` the process starts in Bazel's runfiles tree; `BUILD_WORKING_DIRECTORY` is where
 * the user ran it, so a relative key path means what they typed.
 */
fun main(args: Array<String>) {
  val out = PrintStream(FileOutputStream(FileDescriptor.out), true, Charsets.UTF_8)
  val err = PrintStream(FileOutputStream(FileDescriptor.err), true, Charsets.UTF_8)
  val workingDir = System.getenv("BUILD_WORKING_DIRECTORY")?.let { Path.of(it) } ?: Path.of("")
  exitProcess(Cli.run(args.toList(), out, err, workingDir))
}
