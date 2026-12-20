package com.geekinasuit.waggleboard.core

/**
 * A repository as NIP-34 addresses it: the owner's pubkey and the announcement's `d` tag. Every issue,
 * status and announcement the core reads is judged against one of these, the repository being viewed.
 */
data class RepoAddress(val owner: String, val id: String) {
  /** The value of an `a` tag naming this repository: `30617:<owner>:<id>`. */
  val coordinate: String
    get() = "30617:$owner:$id"
}

/**
 * A board column. [published] is the status kind a client that ignores waggleboard's `state` tag sees
 * (the schema plan's state table); the order of the entries is the order of the columns.
 */
enum class State(val tagValue: String, val published: Int) {
  TRIAGE("triage", 1633),
  TODO("todo", 1630),
  IN_PROGRESS("in-progress", 1630),
  IN_REVIEW("in-review", 1630),
  DONE("done", 1631),
  CANCELLED("cancelled", 1632);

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
