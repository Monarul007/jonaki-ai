package com.offlinegemma.app

import com.offlinegemma.app.harness.TodoTool
import com.offlinegemma.app.harness.ToolCall
import com.offlinegemma.app.harness.TurnContext
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The checklist tool, against both shapes a small model actually sends for "one item per line".
 * A JSON array used to be swallowed whole as a single item, so the checklist showed one line of
 * bracketed text instead of the plan.
 */
class TodoToolTest {

  private fun ctx() = TurnContext(
    question = "answer all four",
    bengali = false,
    online = false,
    webAllowed = false,
    pageText = "",
    documents = emptyMap(),
  )

  @Test
  fun `one item per line becomes one todo each`() = runBlocking {
    val c = ctx()
    val lines = listOf("[x] (ক)", "[ ] (খ)", "[ ] (গ)").joinToString("\n")
    TodoTool().run(ToolCall("todo_write", mapOf("items" to lines)), c)
    assertEquals(3, c.todos.size)
    assertEquals(listOf("(ক)", "(খ)", "(গ)"), c.todos.map { it.text })
    assertEquals(listOf(true, false, false), c.todos.map { it.done })
  }

  /** The shape that broke: `items` arrives as a JSON array string. */
  @Test
  fun `a json array becomes one todo each`() = runBlocking {
    val c = ctx()
    TodoTool().run(
      ToolCall("todo_write", mapOf("items" to """["[x] (ক) উত্তর", "[x] (খ) উত্তর", "[ ] (গ) উত্তর"]""")),
      c,
    )
    assertEquals(3, c.todos.size)
    assertEquals(listOf(true, true, false), c.todos.map { it.done })
    assertTrue(c.todos.none { it.text.contains("[") })
  }

  @Test
  fun `an already-decoded list works too`() = runBlocking {
    val c = ctx()
    TodoTool().run(
      ToolCall("todo_write", mapOf("items" to listOf("[ ] first", "[x] second"))),
      c,
    )
    assertEquals(listOf("first", "second"), c.todos.map { it.text })
    assertEquals(listOf(false, true), c.todos.map { it.done })
  }

  @Test
  fun `blank items are dropped and the plan is capped`() = runBlocking {
    val c = ctx()
    TodoTool().run(ToolCall("todo_write", mapOf("items" to List(12) { "[ ] step $it" })), c)
    assertEquals(8, c.todos.size)
  }

  @Test
  fun `a malformed array falls back to lines instead of failing`() = runBlocking {
    val c = ctx()
    TodoTool().run(ToolCall("todo_write", mapOf("items" to "[not json\nsecond line")), c)
    assertEquals(2, c.todos.size)
  }
}
