package com.geekinasuit.waggleboard.ui

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * The board as an HTML page, built from the API's board document (api/BoardJson.kt) and nothing else.
 * A column per state, in the document's order; cards in the document's order. Every piece of text from
 * events is escaped, and the page has no script. Each card links to its issue in the Buzz app.
 */
object BoardPage {
  private val HEADINGS =
    mapOf(
      "triage" to "Triage",
      "todo" to "To do",
      "in-progress" to "In progress",
      "in-review" to "In review",
      "done" to "Done",
      "cancelled" to "Cancelled",
    )

  /** The `d` values the Buzz app takes in a link (buzz-app src/features/repos/routes.ts:25, c6a701d2). */
  private val BUZZ_D = Regex("^[a-zA-Z0-9_-][a-zA-Z0-9._-]{0,63}$")
  private val HEX_64 = Regex("^[0-9a-f]{64}$")
  private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC)

  fun render(board: JsonObject): String {
    val repo = board.getValue("repo").jsonObject
    val owner = repo.text("owner")
    val repoId = repo.text("id")
    val columns =
      board.getValue("columns").jsonArray.joinToString("\n") { element ->
        val column = element.jsonObject
        val state = column.text("state")
        val cards = column.getValue("cards").jsonArray.map { it.jsonObject }
        // Plain concatenation: event text must never pass through trimMargin or trimIndent, which
        // would take a line of a title starting with `|` or spaces for template margin.
        "<section class=\"column\"><h2>" + escape(HEADINGS[state] ?: state) + "</h2><span class=\"count\">" + cards.size +
          "</span>\n" + cards.joinToString("\n") { card(it, owner, repoId) } + "\n</section>"
      }
    return page(
      "$repoId · waggleboard",
      "<header><h1>" + escape(repoId) + "</h1><p>Owner " + escape(owner.take(12)) +
        "… · reload the page to update</p></header>\n<main>\n" + columns + "\n</main>",
    )
  }

  /** A page saying the board could not be read, and why. */
  fun error(reason: String): String =
    page("waggleboard", """<header><h1>The board could not be read</h1><p class="error">${escape(reason)}</p></header>""")

  private fun card(card: JsonObject, owner: String, repoId: String): String {
    val id = card.text("id")
    val title = card.text("title").ifBlank { "(no title)" }
    val link = buzzLink(id, owner, repoId)
    val heading = if (link == null) escape(title) else """<a href="${escape(link)}">${escape(title)}</a>"""
    val date = DATE.format(Instant.ofEpochSecond(card.getValue("createdAt").jsonPrimitive.long))
    return """<article class="card"><h3>$heading</h3><p>${escape(card.text("author").take(8))} · $date</p></article>"""
  }

  /**
   * The link Buzz's CLI prints for an issue (block/buzz crates/buzz-cli/src/links.rs:139-142, 2d22982c),
   * which the Buzz app opens (buzz-app parseEntityLink, src/features/repos/routes.ts:30-70, c6a701d2).
   * None when the app would refuse it.
   */
  private fun buzzLink(id: String, owner: String, repoId: String): String? =
    if (HEX_64.matches(id) && HEX_64.matches(owner) && BUZZ_D.matches(repoId) && ".." !in repoId) {
      "buzz://issue?id=$id&owner=$owner&d=$repoId"
    } else {
      null
    }

  private fun JsonObject.text(name: String): String = getValue(name).jsonPrimitive.content

  private fun escape(text: String): String =
    buildString(text.length) {
      for (c in text) {
        when (c) {
          '&' -> append("&amp;")
          '<' -> append("&lt;")
          '>' -> append("&gt;")
          '"' -> append("&quot;")
          '\'' -> append("&#39;")
          else -> append(c)
        }
      }
    }

  private fun page(title: String, body: String): String =
    "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n" +
      "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n<title>" + escape(title) + "</title>\n" +
      STYLE + "</head>\n<body>\n" + body + "\n</body>\n</html>\n"

  /** Trimmed once, before any event text is near it. */
  private val STYLE =
    """<style>
      |body { font-family: system-ui, sans-serif; margin: 1rem; background: #f6f6f4; color: #222; }
      |header h1 { margin: 0 0 .25rem; font-size: 1.4rem; }
      |header p { margin: 0 0 1rem; color: #666; font-size: .9rem; }
      |main { display: grid; grid-template-columns: repeat(6, minmax(12rem, 1fr)); gap: .75rem; overflow-x: auto; }
      |.column { background: #ebebe7; border-radius: 6px; padding: .5rem; }
      |.column h2 { display: inline; font-size: 1rem; margin: 0; }
      |.count { color: #777; margin-left: .4rem; font-size: .85rem; }
      |.card { background: #fff; border-radius: 4px; padding: .5rem; margin-top: .5rem; box-shadow: 0 1px 2px rgba(0,0,0,.12); }
      |.card h3 { font-size: .95rem; margin: 0 0 .25rem; overflow-wrap: anywhere; }
      |.card p { margin: 0; color: #777; font-size: .8rem; font-family: ui-monospace, monospace; }
      |.error { color: #a00; overflow-wrap: anywhere; }
      |</style>
      |""".trimMargin()
}
