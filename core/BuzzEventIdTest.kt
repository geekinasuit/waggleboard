package com.geekinasuit.waggleboard.core

import com.geekinasuit.agency.nostr.Nip01
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BuzzEventIdTest {
  private val pubkey = "f9308a019258c31049344f85f89d5229b531c845836f99b08601f113bce036f9"

  @Test
  fun serializesAsJsonStringifyDoes() {
    // Written by hand from JSON.stringify's rules: the short escapes for \b \t \n \f \r, \u00xx in
    // lowercase hex for every other character below 0x20, and DEL and non-ASCII left as they are.
    val content = "q\"\\\n\r\t\b\u000c\u0001\u001b\u007f€"
    val expected =
      "[0,\"$pubkey\",7,1621,[[\"a\",\"x\\u001by\"]]," +
        "\"q\\\"\\\\\\n\\r\\t\\b\\f\\u0001\\u001b\u007f€\"]"
    assertEquals(expected, BuzzEventId.serialize(pubkey, 7, 1621, listOf(listOf("a", "x\u001by")), content))
  }

  @Test
  fun idMatchesNip01WhereTheyAgree() {
    val tags = listOf(listOf("subject", "Plain \"quoted\" text"), listOf("t", "bug"))
    val content = "line one\nline two\twith a tab and €"
    assertEquals(
      Nip01.eventId(pubkey, 1_797_000_000, 1621, tags, content),
      BuzzEventId.of(pubkey, 1_797_000_000, 1621, tags, content),
    )
  }

  @Test
  fun stringWithAnUnpairedSurrogateHasNoId() {
    assertNull(BuzzEventId.of(pubkey, 1, 1621, emptyList(), "broken \ud800 text"))
    assertNull(BuzzEventId.of(pubkey, 1, 1621, listOf(listOf("t", "\udc00")), ""))
  }

  @Test
  fun pairedSurrogatesAreKept() {
    assertEquals("[0,\"$pubkey\",1,1,[],\"🐝\"]", BuzzEventId.serialize(pubkey, 1, 1, emptyList(), "🐝"))
  }
}
