package com.geekinasuit.waggleboard.api

import com.geekinasuit.waggleboard.core.Board
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * A board as the API gives it:
 * `{"repo": {"owner", "id"}, "columns": [{"state", "cards": [{"id", "author", "createdAt", "title"}]}]}`.
 * Columns come in board order, every one present even when empty; `state` is the `state` tag's value
 * (`triage`, `todo`, `in-progress`, `in-review`, `done`, `cancelled`). Cards come in board order;
 * `id` and `author` are the issue event's id and pubkey, `createdAt` its Unix time (a JSON number).
 * Fields may be added; a reader ignores those it does not know.
 */
object BoardJson {
  fun of(board: Board): JsonObject = buildJsonObject {
    putJsonObject("repo") {
      put("owner", board.repo.owner)
      put("id", board.repo.id)
    }
    putJsonArray("columns") {
      for ((state, cards) in board.columns) {
        addJsonObject {
          put("state", state.tagValue)
          putJsonArray("cards") {
            for (card in cards) {
              addJsonObject {
                put("id", card.issueId)
                put("author", card.author)
                put("createdAt", card.createdAt)
                put("title", card.title)
              }
            }
          }
        }
      }
    }
  }
}
