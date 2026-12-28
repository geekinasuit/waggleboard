package com.geekinasuit.waggleboard.relay

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.HexFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KeyFileTest {
  @get:Rule val folder = TemporaryFolder()

  @Test
  fun readsAHexKeyWithWhitespaceAroundIt() {
    val key = KeyFile.read(file("  $KEY\n"))
    assertArrayEquals(HexFormat.of().parseHex(KEY), key.useKeyBytes { it.copyOf() })
  }

  @Test
  fun readsAnUppercaseKey() {
    val key = KeyFile.read(file(KEY.uppercase()))
    assertArrayEquals(HexFormat.of().parseHex(KEY), key.useKeyBytes { it.copyOf() })
  }

  @Test
  fun refusesAFileOtherUsersCanRead() {
    val path = file(KEY, mode = "rw-r--r--")
    val error = assertThrows(IllegalArgumentException::class.java) { KeyFile.read(path) }
    assertTrue(error.message, error.message!!.contains("chmod 600 $path"))
    assertFalse(error.message!!.contains(KEY))
  }

  @Test
  fun refusesAFileOtherUsersCanChange() {
    assertThrows(IllegalArgumentException::class.java) { KeyFile.read(file(KEY, mode = "rw--w----")) }
  }

  @Test
  fun refusesWhatIsNotAHexKeyWithoutRepeatingIt() {
    for (text in listOf(KEY.dropLast(1), KEY + "0", KEY.dropLast(1) + "g", "", "$KEY $KEY")) {
      val error = assertThrows(IllegalArgumentException::class.java) { KeyFile.read(file(text)) }
      assertTrue(error.message, error.message!!.contains("64 hex characters"))
      if (text.isNotEmpty()) assertFalse(error.message!!.contains(text))
    }
  }

  @Test
  fun saysWhenTheKeyIsAnNsec() {
    val nsec = "nsec1vl029mgpspedva04g90vltkh6fvh240zqtv9k0t9af8935ke9laqsnlfe5"
    val error = assertThrows(IllegalArgumentException::class.java) { KeyFile.read(file(nsec)) }
    assertTrue(error.message, error.message!!.contains("nsec"))
    assertFalse(error.message!!.contains(nsec))
  }

  @Test
  fun refusesALargeFile() {
    val error = assertThrows(IllegalArgumentException::class.java) { KeyFile.read(file(KEY + " ".repeat(2_000))) }
    assertTrue(error.message, error.message!!.contains("too large"))
  }

  private var files = 0

  private fun file(text: String, mode: String = "rw-------"): Path {
    val path = folder.root.toPath().resolve("key-${files++}")
    Files.writeString(path, text)
    Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(mode))
    return path
  }

  private companion object {
    const val KEY = "7f4c11a9742721d66e40e321ca50b682c27f7422190c14a187525e69e604836a"
  }
}
