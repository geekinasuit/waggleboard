package com.geekinasuit.waggleboard.core.testing

import com.geekinasuit.agency.nostr.Bip340
import com.geekinasuit.agency.nostr.NostrEvent
import com.geekinasuit.waggleboard.core.BuzzEventId
import com.geekinasuit.waggleboard.core.RepoAddress

/**
 * Events shaped as Buzz writes them, signed with fixed test keys so every id is the same on every run.
 *
 * Buzz sources, at block/buzz a40d5ead7161ef0595ae45da05540b8455103597:
 * - issues: `build_git_issue` in crates/buzz-sdk/src/builders.rs
 * - statuses: `build_git_status` in the same file, as Buzz's CLI calls it from
 *   crates/buzz-cli/src/commands/issues.rs (the `a` tag and owner `p` only with its repository flags)
 * The `maintainers` tag on announcements and the `wb` state tag are not Buzz's: see [announcement] and
 * [status].
 */
object BuzzEvents {
  /**
   * A signing identity: a secret key that is a small scalar, and the x-only pubkey it gives. Events get
   * the id Buzz computes ([BuzzEventId]), not agency's, so content holding a control character is
   * signed as Buzz would sign it.
   */
  class Signer(scalar: Int) {
    val secretKey: String = scalar.toString(16).padStart(64, '0')
    val pubkey: String = Bip340.xonlyPubkeyHex(secretKey)

    fun sign(createdAt: Long, kind: Int, tags: List<List<String>>, content: String): NostrEvent {
      val id = requireNotNull(BuzzEventId.of(pubkey, createdAt, kind, tags, content)) { "no id for an unpaired surrogate" }
      return NostrEvent(id, pubkey, createdAt, kind, tags, content, Bip340.signHex(id, secretKey, ZERO_AUX))
    }
  }

  val OWNER = Signer(1)
  val MAINTAINER = Signer(2)
  val AUTHOR = Signer(3)
  val STRANGER = Signer(4)

  val REPO = RepoAddress(OWNER.pubkey, "waggle-test")
  val OTHER_REPO = RepoAddress(OWNER.pubkey, "other-repo")

  /** A time in December 2026; fixtures count seconds from here. */
  const val T0 = 1_797_000_000L

  /**
   * A repository announcement (kind 30617). Buzz's builder writes `d`, `name`, `description`, `clone`,
   * `web` and `relays`, and never `maintainers`; NIP-34 defines that tag and the Buzz app reads
   * maintainers from it (block/buzz-app 1833c8e9, src/features/repos/destinations.ts).
   */
  fun announcement(
    repo: RepoAddress = REPO,
    signer: Signer = OWNER,
    maintainers: List<String> = emptyList(),
    createdAt: Long = T0,
  ): NostrEvent {
    val tags = mutableListOf(listOf("d", repo.id), listOf("name", repo.id))
    if (maintainers.isNotEmpty()) tags += listOf("maintainers") + maintainers
    return signer.sign(createdAt, 30617, tags, "")
  }

  /** An issue (kind 1621), tags in `build_git_issue`'s order: `a`, owner `p`, other `p`s, `subject`, `t`s. */
  fun issue(
    subject: String?,
    signer: Signer = AUTHOR,
    repo: RepoAddress = REPO,
    body: String = "",
    labels: List<String> = emptyList(),
    notify: List<String> = emptyList(),
    createdAt: Long = T0,
  ): NostrEvent {
    val tags = mutableListOf(listOf("a", repo.coordinate), listOf("p", repo.owner))
    notify.forEach { tags += listOf("p", it) }
    if (subject != null) tags += listOf("subject", subject)
    labels.forEach { tags += listOf("t", it) }
    return signer.sign(createdAt, 1621, tags, body)
  }

  /**
   * A status event (kinds 1630–1633), tags in `build_git_status`'s order: the root `e`, `p`s, then `a`.
   * With [repo] null it is what Buzz's CLI writes without its repository flags: no `a` and no owner `p`.
   * [state] adds waggleboard's `["wb","state",…]` tag (event schema plan, §EVENT), which Buzz never
   * writes. [extraTags] come last, e.g. the `auth` tag Buzz's CLI adds when owner attestation is set.
   */
  fun status(
    kind: Int,
    issue: NostrEvent,
    signer: Signer = AUTHOR,
    repo: RepoAddress? = REPO,
    state: String? = null,
    extraTags: List<List<String>> = emptyList(),
    createdAt: Long = T0 + 60,
    content: String = "",
  ): NostrEvent {
    val tags = mutableListOf(listOf("e", issue.id, "", "root"))
    if (repo != null) {
      tags += listOf("p", repo.owner)
      tags += listOf("a", repo.coordinate)
    }
    if (state != null) tags += listOf("wb", "state", state)
    tags += extraTags
    return signer.sign(createdAt, kind, tags, content)
  }

  const val OPEN = 1630
  const val RESOLVED = 1631
  const val CLOSED = 1632
  const val DRAFT = 1633

  private const val ZERO_AUX = "0000000000000000000000000000000000000000000000000000000000000000"
}
