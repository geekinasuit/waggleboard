package com.geekinasuit.waggleboard.bazel

import com.geekinasuit.agency.nostr.signEvent
import com.geekinasuit.agency.nostr.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgencyNostrSmokeTest {
  // The secret scalar 3: a valid key that is nobody's identity. BIP-340 test vector 0 gives its public
  // key, an answer from outside the library under test.
  private val secretKey = "0000000000000000000000000000000000000000000000000000000000000003"
  private val vectorZeroPubkey = "f9308a019258c31049344f85f89d5229b531c845836f99b08601f113bce036f9"
  private val auxRand = "0000000000000000000000000000000000000000000000000000000000000000"

  private fun issue() =
    signEvent(secretKey, createdAt = 1_765_000_000, kind = 1621, tags = listOf(listOf("subject", "Smoke")),
      content = "body", auxRandHex = auxRand)

  @Test
  fun signedIssueVerifies() {
    val event = issue()
    assertEquals(1621, event.kind)
    assertEquals(vectorZeroPubkey, event.pubkey)
    assertTrue(event.verify())
  }

  @Test
  fun alteredIssueFailsToVerify() {
    assertFalse(issue().copy(content = "changed").verify())
  }
}
