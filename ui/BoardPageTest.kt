package com.geekinasuit.waggleboard.ui

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The board page, rendered from the API's board document alone. */
class BoardPageTest {
  private val owner = "a".repeat(64)
  private val idA = "1".repeat(64)
  private val idB = "2".repeat(64)
  private val idC = "3".repeat(64)

  @Test
  fun showsEveryColumnInOrderWithItsCardsInOrder() {
    val page = BoardPage.render(board("waggle-test", "todo" to listOf(card(idA, "First"), card(idB, "Second")), "done" to listOf(card(idC, "Third"))))

    val headings = Regex("<h2>([^<]*)</h2>").findAll(page).map { it.groupValues[1] }.toList()
    assertEquals(listOf("Triage", "To do", "In progress", "In review", "Done", "Cancelled"), headings)
    assertTrue(page.indexOf("First") < page.indexOf("Second"))
    assertTrue(page.indexOf("Second") < page.indexOf("<h2>In progress</h2>"))
    assertTrue(page.indexOf("<h2>Done</h2>") < page.indexOf("Third"))
  }

  @Test
  fun linksEachCardToItsIssueInBuzz() {
    val page = BoardPage.render(board("waggle-test", "todo" to listOf(card(idA, "First"))))

    // The form Buzz's own CLI prints (block/buzz crates/buzz-cli/src/links.rs, issue_link), escaped in HTML.
    val href = "buzz://issue?id=$idA&owner=$owner&d=waggle-test"
    assertTrue(page, page.contains("href=\"${href.replace("&", "&amp;")}\""))
  }

  @Test
  fun aCardOfARepositoryBuzzCannotNameHasNoLink() {
    // Buzz's app takes a `d` of 1 to 64 of [A-Za-z0-9._-], not starting with `.`, without `..`.
    for (id in listOf("has:colon", "has space", ".dot", "a..b", "x".repeat(65))) {
      val page = BoardPage.render(board(id, "todo" to listOf(card(idA, "First"))))
      assertTrue(id, page.contains("First"))
      assertFalse(id, page.contains("buzz://"))
    }
    assertTrue(BoardPage.render(board("x".repeat(64), "todo" to listOf(card(idA, "First")))).contains("buzz://"))
  }

  @Test
  fun escapesTextFromEvents() {
    val page = BoardPage.render(board("waggle-test", "todo" to listOf(card(idA, "<script>alert(1)</script> & \"quoted\" 'single'"))))

    assertFalse(page.contains("<script>"))
    assertTrue(page, page.contains("&lt;script&gt;alert(1)&lt;/script&gt; &amp; &quot;quoted&quot; &#39;single&#39;"))
  }

  @Test
  fun aRepositoryIdIsEscapedToo() {
    val page = BoardPage.render(board("<b>repo</b>"))

    assertFalse(page.contains("<b>repo</b>"))
    assertTrue(page.contains("&lt;b&gt;repo&lt;/b&gt;"))
  }

  @Test
  fun aTitleIsShownAsWrittenWhateverItsLinesStartWith() {
    val title = "Important\n  |not urgent\n|also"
    assertTrue(BoardPage.render(board("waggle-test", "todo" to listOf(card(idA, title)))).contains(title))
    assertTrue(BoardPage.error("first\n  |second").contains("first\n  |second"))
  }

  @Test
  fun aCardWithoutATitleSaysSo() {
    assertTrue(BoardPage.render(board("waggle-test", "todo" to listOf(card(idA, "")))).contains("(no title)"))
  }

  @Test
  fun keepsTextThatIsNotAscii() {
    assertTrue(BoardPage.render(board("waggle-test", "todo" to listOf(card(idA, "Später: café ☕")))).contains("Später: café ☕"))
  }

  @Test
  fun anErrorPageEscapesItsReason() {
    val page = BoardPage.error("could not connect to <ws://x>")

    assertFalse(page.contains("<ws://x>"))
    assertTrue(page.contains("could not connect to &lt;ws://x&gt;"))
  }

  private fun board(repoId: String, vararg columns: Pair<String, List<JsonObject>>): JsonObject {
    val byState = columns.toMap()
    return buildJsonObject {
      putJsonObject("repo") {
        put("owner", owner)
        put("id", repoId)
      }
      putJsonArray("columns") {
        for (state in listOf("triage", "todo", "in-progress", "in-review", "done", "cancelled")) {
          addJsonObject {
            put("state", state)
            putJsonArray("cards") { byState[state].orEmpty().forEach { add(it) } }
          }
        }
      }
    }
  }

  private fun card(id: String, title: String) = buildJsonObject {
    put("id", id)
    put("author", "b".repeat(64))
    put("createdAt", 1_797_000_000L)
    put("title", title)
  }
}
