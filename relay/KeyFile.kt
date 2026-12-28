package com.geekinasuit.waggleboard.relay

import com.geekinasuit.agency.nostr.SecretKeyHex
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions

/**
 * Reads a Nostr secret key from a file: 64 hex characters, with any ASCII spaces, tabs and line breaks
 * around them, as the operator's own key is kept until waggleboard can sign through the Buzz app
 * (roadmap D-6). The key is read from a file, never from the command line, where other users can see
 * it.
 *
 * Refuses anything but a regular file, and a file whose permission bits let other users read or
 * change it, as ssh refuses a private key file. Like ssh it reads only the permission bits: an access
 * control list that grants other users more is not seen. On a file system without POSIX permissions
 * there are no bits to read, and the file is not checked. Error
 * messages name the file and what is wrong with it, never what it holds. The bytes read are zeroed
 * once the key is in a [SecretKeyHex]; the JVM may still have copied them (see [SecretKeyHex]).
 */
object KeyFile {
  /** Larger than any key file with whitespace around the key. */
  private const val MAX_BYTES = 1_024L

  fun read(path: Path): SecretKeyHex {
    // A FIFO or device would pass the size check and could block the read forever.
    require(Files.isRegularFile(path)) { "$path is not a regular file" }
    refuseIfShared(path)
    require(Files.size(path) <= MAX_BYTES) { "$path is too large to be a key file" }
    val bytes = Files.readAllBytes(path)
    val chars = CharArray(bytes.size) { (bytes[it].toInt() and 0xff).toChar() }
    bytes.fill(0)
    var start = 0
    var end = chars.size
    while (start < end && chars[start] in SPACE) start++
    while (end > start && chars[end - 1] in SPACE) end--
    val key = chars.copyOfRange(start, end)
    chars.fill(Char(0))
    try {
      require(!startsWith(key, "nsec1")) { "$path holds an nsec key; waggleboard reads a key written as 64 hex characters" }
      return try {
        SecretKeyHex.ofHex(key)
      } catch (e: IllegalArgumentException) {
        throw IllegalArgumentException("$path does not hold a secret key written as 64 hex characters")
      }
    } finally {
      key.fill(Char(0))
    }
  }

  private fun refuseIfShared(path: Path) {
    val permissions =
      try {
        Files.getPosixFilePermissions(path)
      } catch (e: UnsupportedOperationException) {
        return
      }
    require(permissions.none { it in SHARED }) {
      "$path can be read or changed by other users (${PosixFilePermissions.toString(permissions)}); " +
        "make it yours alone with: chmod 600 $path"
    }
  }

  private fun startsWith(chars: CharArray, prefix: String): Boolean =
    chars.size >= prefix.length && prefix.indices.all { chars[it].lowercaseChar() == prefix[it] }

  private const val SPACE = " \t\r\n"

  private val SHARED =
    setOf(
      PosixFilePermission.GROUP_READ,
      PosixFilePermission.GROUP_WRITE,
      PosixFilePermission.GROUP_EXECUTE,
      PosixFilePermission.OTHERS_READ,
      PosixFilePermission.OTHERS_WRITE,
      PosixFilePermission.OTHERS_EXECUTE,
    )
}
