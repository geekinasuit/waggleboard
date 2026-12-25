package com.geekinasuit.waggleboard.core

import com.geekinasuit.agency.nostr.Bip340
import com.geekinasuit.agency.nostr.NostrEvent
import java.security.MessageDigest

/**
 * Event ids as Buzz computes them, and verification against those ids.
 *
 * Both Buzz readers serialize `[0,pubkey,created_at,kind,tags,content]` with a JSON library: the app
 * with `JSON.stringify` (nostr-tools 2.26.1 `serializeEvent`), the relay with `serde_json` (the
 * `nostr` 0.44 crate's `EventId::new`). Those escape every control character below 0x20, using
 * `\u00xx` where JSON has no short form. NIP-01's text lists only seven escapes and asks for every
 * other character verbatim, and agency's `Nip01` follows that text, so for content holding any other
 * control character (ESC in pasted terminal colours, for one) its ids differ from Buzz's. The two
 * agree everywhere else.
 *
 * A string holding an unpaired surrogate has no id here: it has no UTF-8 encoding, and the relay,
 * whose strings are Rust strings, cannot hold one.
 */
object BuzzEventId {
  /** The text Buzz hashes, or null if a string holds an unpaired surrogate. */
  fun serialize(pubkey: String, createdAt: Long, kind: Int, tags: List<List<String>>, content: String): String? {
    val out = StringBuilder()
    out.append("[0,")
    if (!appendString(out, pubkey)) return null
    out.append(',').append(createdAt).append(',').append(kind).append(",[")
    for ((i, tag) in tags.withIndex()) {
      if (i > 0) out.append(',')
      out.append('[')
      for ((j, element) in tag.withIndex()) {
        if (j > 0) out.append(',')
        if (!appendString(out, element)) return null
      }
      out.append(']')
    }
    out.append("],")
    if (!appendString(out, content)) return null
    out.append(']')
    return out.toString()
  }

  /** The id Buzz computes: lowercase hex of SHA-256 over the UTF-8 of [serialize]; null where that is. */
  fun of(pubkey: String, createdAt: Long, kind: Int, tags: List<List<String>>, content: String): String? {
    val text = serialize(pubkey, createdAt, kind, tags, content) ?: return null
    val hash = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
    return hash.joinToString("") { "%02x".format(it) }
  }

  /** Whether [event]'s id is the one Buzz computes for its fields, and its signature is valid over it. */
  fun verifies(event: NostrEvent): Boolean =
    of(event.pubkey, event.createdAt, event.kind, event.tags, event.content) == event.id &&
      Bip340.verify(event.sig, event.id, event.pubkey)

  /** Appends [s] as a JSON string the way `JSON.stringify` and `serde_json` write it; false on an
   * unpaired surrogate. */
  private fun appendString(out: StringBuilder, s: String): Boolean {
    out.append('"')
    var i = 0
    while (i < s.length) {
      val c = s[i]
      when {
        c == '"' -> out.append("\\\"")
        c == '\\' -> out.append("\\\\")
        c == '\n' -> out.append("\\n")
        c == '\r' -> out.append("\\r")
        c == '\t' -> out.append("\\t")
        c == '\b' -> out.append("\\b")
        c.code == 0x0C -> out.append("\\f")
        c.code < 0x20 -> out.append("\\u").append("%04x".format(c.code))
        c.isHighSurrogate() -> {
          if (i + 1 >= s.length || !s[i + 1].isLowSurrogate()) return false
          out.append(c).append(s[i + 1])
          i++
        }
        c.isLowSurrogate() -> return false
        else -> out.append(c)
      }
      i++
    }
    out.append('"')
    return true
  }
}
