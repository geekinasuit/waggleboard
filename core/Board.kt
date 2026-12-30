package com.geekinasuit.waggleboard.core

import com.geekinasuit.agency.nostr.NostrEvent

/**
 * A repository as NIP-34 addresses it: the owner's pubkey and the announcement's `d` tag. Every issue,
 * status and announcement the core reads is judged against one of these, the repository being viewed.
 */
data class RepoAddress(val owner: String, val id: String) {
  /** The value of an `a` tag naming this repository: `30617:<owner>:<id>`. */
  val coordinate: String
    get() = "30617:$owner:$id"

  /**
   * Whether [event] announces this repository: kind 30617, signed by the owner, with exactly one
   * nonempty `d` tag, equal to [id]. The Buzz app reads announcements the same way
   * (src/features/repos/destinations.ts). Says nothing of the event's signature; that is checked apart.
   */
  fun isAnnouncedBy(event: NostrEvent): Boolean =
    event.kind == Kinds.ANNOUNCEMENT &&
      event.pubkey == owner &&
      event.tags.filter { it.size >= 2 && it[0] == "d" && it[1].isNotEmpty() }.map { it[1] } == listOf(id)
}

/** The NIP-34 event kinds a board is built from. */
object Kinds {
  const val ANNOUNCEMENT = 30617
  const val ISSUE = 1621
  const val OPEN = 1630
  const val RESOLVED = 1631
  const val CLOSED = 1632
  const val DRAFT = 1633

  /** The status kinds, in kind order. */
  val STATUSES: List<Int> = listOf(OPEN, RESOLVED, CLOSED, DRAFT)
}

/**
 * A board column. [published] is the status kind a client that ignores waggleboard's `state` tag sees
 * (the schema plan's state table); the order of the entries is the order of the columns.
 */
enum class State(val tagValue: String, val published: Int) {
  TRIAGE("triage", Kinds.DRAFT),
  TODO("todo", Kinds.OPEN),
  IN_PROGRESS("in-progress", Kinds.OPEN),
  IN_REVIEW("in-review", Kinds.OPEN),
  DONE("done", Kinds.RESOLVED),
  CANCELLED("cancelled", Kinds.CLOSED);

  companion object {
    fun fromTagValue(value: String): State? = entries.firstOrNull { it.tagValue == value }
  }
}

/** One issue on the board. */
data class Card(
  val issueId: String,
  val author: String,
  val createdAt: Long,
  val title: String,
  val state: State,
)

/** The board for [repo]: every column, in [State] order, each holding its cards in board order. */
data class Board(val repo: RepoAddress, val columns: Map<State, List<Card>>) {
  val cards: List<Card>
    get() = columns.values.flatten()

  fun column(state: State): List<Card> = columns.getValue(state)
}
