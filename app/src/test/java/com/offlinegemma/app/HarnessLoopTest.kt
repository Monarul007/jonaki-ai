package com.offlinegemma.app

import com.offlinegemma.app.harness.AgentLoop
import com.offlinegemma.app.harness.CitationHook
import com.offlinegemma.app.harness.ContextManager
import com.offlinegemma.app.harness.DefaultHooks
import com.offlinegemma.app.harness.DuplicateGuard
import com.offlinegemma.app.harness.HInput
import com.offlinegemma.app.harness.HMessage
import com.offlinegemma.app.harness.JonakiTool
import com.offlinegemma.app.harness.LanguageHook
import com.offlinegemma.app.harness.MathHook
import com.offlinegemma.app.harness.ModelPort
import com.offlinegemma.app.harness.ModelReply
import com.offlinegemma.app.harness.ModelSession
import com.offlinegemma.app.harness.OfflineGuard
import com.offlinegemma.app.harness.SourceBook
import com.offlinegemma.app.harness.ToolCall
import com.offlinegemma.app.harness.ToolRegistry
import com.offlinegemma.app.harness.ToolResult
import com.offlinegemma.app.harness.ToolSpec
import com.offlinegemma.app.harness.TurnContext
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The agent loop and its hooks, driven by a scripted model (no device, no LiteRT). */
class HarnessLoopTest {

  /** Replies in order; records every input it was sent. */
  private class ScriptedModel(private vararg val replies: ModelReply) : ModelPort {
    val inputs = mutableListOf<HInput>()
    var offeredTools: List<String> = emptyList()
    var closed = false
    override val windowTokens = 8192
    override suspend fun open(system: String, history: List<HMessage>, tools: List<ToolSpec>, precise: Boolean): ModelSession {
      offeredTools = tools.map { it.name }
      return object : ModelSession {
        var i = 0
        override suspend fun send(input: HInput, onText: suspend (String) -> Unit): ModelReply {
          inputs += input
          val r = replies.getOrElse(i++) { ModelReply("", emptyList()) }
          if (r.text.isNotEmpty()) onText(r.text)
          return r
        }
        override fun cancel() {}
        override fun close() { closed = true }
        override val tokensUsed = 0
      }
    }
  }

  private class EchoTool(override val spec: ToolSpec, val answer: (ToolCall, TurnContext) -> ToolResult) : JonakiTool {
    var runs = 0
    override suspend fun run(call: ToolCall, ctx: TurnContext): ToolResult { runs++; return answer(call, ctx) }
  }

  private fun spec(name: String) = ToolSpec(name, "test tool", listOf(ToolSpec.Param("query", "string", "q")))
  private fun ctx(bengali: Boolean = false, online: Boolean = true) =
    TurnContext("question", bengali, online, webAllowed = true, pageText = "", documents = emptyMap())
  private fun text(t: String) = ModelReply(t, emptyList())
  private fun call(name: String, vararg args: Pair<String, Any?>) = ModelReply("", listOf(ToolCall(name, mapOf(*args))))

  private class Screen : AgentLoop.Events {
    val shown = StringBuilder()
    override suspend fun text(piece: String) { shown.append(piece) }
    override suspend fun replaceText(full: String) { shown.setLength(0); shown.append(full) }
  }

  @Test
  fun toolCallResultThenAnswer() = runBlocking {
    val calc = EchoTool(spec("calculate")) { _, _ -> ToolResult("0.17*2350 = 399.5", ok = true) }
    val model = ScriptedModel(call("calculate", "expression" to "0.17*2350"), text("17% of 2350 is 399.5."))
    val screen = Screen()
    val out = AgentLoop(model, ToolRegistry(listOf(calc)), DefaultHooks.all()).run("sys", emptyList(), HInput.User("17% of 2350?"), ctx(), false, screen)
    assertEquals("17% of 2350 is 399.5.", out.text)
    assertEquals(1, calc.runs)
    assertEquals(1, out.toolCalls)
    val sentBack = model.inputs[1] as HInput.ToolResults
    assertEquals("calculate" to "0.17*2350 = 399.5", sentBack.results.single())
    assertEquals("17% of 2350 is 399.5.", screen.shown.toString())
    assertTrue(model.closed)
  }

  @Test
  fun aWrongSumIsSentBackOnceAndTheFixReplacesIt() = runBlocking {
    val model = ScriptedModel(text("17% of 2350: 0.17 × 2350 = 400."), text("17% of 2350: 0.17 × 2350 = 399.5."))
    val screen = Screen()
    val out = AgentLoop(model, ToolRegistry(emptyList()), listOf(MathHook())).run("sys", emptyList(), HInput.User("q"), ctx(), false, screen)
    assertEquals(1, out.fixes)
    assertTrue((model.inputs[1] as HInput.Note).text.contains("399.5"))
    assertTrue(out.text.contains("399.5"))
    assertEquals(out.text, screen.shown.toString())
  }

  @Test
  fun aMuchShorterFixIsRejected() = runBlocking {
    val long = "Bangladesh's national flag was designed by Quamrul Hassan [3], based on an earlier design."
    val model = ScriptedModel(text(long), text("OK."), text("OK."))
    val out = AgentLoop(model, ToolRegistry(emptyList()), listOf(CitationHook())).run("sys", emptyList(), HInput.User("q"), ctx(), false, Screen())
    assertEquals(long, out.text) // two rejected rewrites; the original stays
    assertEquals(2, out.fixes)
  }

  @Test
  fun toolUseStopsAtTheStepLimit() = runBlocking {
    val web = EchoTool(spec("web_search")) { _, _ -> ToolResult("[1] result", ok = true) }
    val replies = Array(12) { i -> if (i < 10) call("web_search", "query" to "q$i") else text("Done.") }
    val model = ScriptedModel(*replies)
    val out = AgentLoop(model, ToolRegistry(listOf(web)), emptyList(), maxSteps = 3).run("sys", emptyList(), HInput.User("q"), ctx(), false, Screen())
    assertEquals(2, web.runs)
    assertTrue(model.inputs.any { it is HInput.Note && it.text.contains("Stop using tools") })
    assertTrue(out.steps <= 6)
  }

  @Test
  fun offlineWebCallsAreAnsweredNotRun() = runBlocking {
    val web = object : JonakiTool {
      override val spec = spec("web_search")
      var runs = 0
      override fun available(ctx: TurnContext) = true
      override suspend fun run(call: ToolCall, ctx: TurnContext): ToolResult { runs++; return ToolResult("x", true) }
    }
    val model = ScriptedModel(call("web_search", "query" to "news"), text("I can't check online right now."))
    AgentLoop(model, ToolRegistry(listOf(web)), listOf(OfflineGuard())).run("sys", emptyList(), HInput.User("q"), ctx(online = false), false, Screen())
    assertEquals(0, web.runs)
    assertTrue((model.inputs[1] as HInput.ToolResults).results.single().second.contains("offline"))
  }

  @Test
  fun theSameSearchTwiceIsBlocked() {
    val c = ctx()
    val g = DuplicateGuard()
    assertNull(g.preTool(ToolCall("web_search", mapOf("query" to "Ballon d'Or 2026")), c))
    assertNotNull(g.preTool(ToolCall("web_search", mapOf("query" to "ballon d'or  2026")), c))
    assertNull(g.preTool(ToolCall("study_search", mapOf("query" to "ballon d'or 2026")), c))
  }

  @Test
  fun sourcesAreNumberedOnceAcrossTheTurn() {
    val book = SourceBook()
    assertEquals(1, book.number(Source("A", "https://a")))
    assertEquals(2, book.number(Source("B", "https://b")))
    assertEquals(1, book.number(Source("A again", "https://a")))
    assertEquals(3, book.number(Source("C", "https://c")))
    assertTrue(book.exists(3))
    val c = ctx().also { it.sources.number(Source("A", "https://a")) }
    assertNull(CitationHook().onStop("It is A [1].", c))
    assertNotNull(CitationHook().onStop("It is A [1] and B [4].", c))
  }

  @Test
  fun aBengaliQuestionNeedsABengaliAnswer() {
    val c = ctx(bengali = true)
    assertNotNull(LanguageHook().onStop("The designer was Quamrul Hassan.", c))
    assertNull(LanguageHook().onStop("পতাকার নকশাকার কামরুল হাসান [1]।", c))
    assertNull(LanguageHook().onStop("The designer was Quamrul Hassan.", ctx(bengali = false)))
  }

  @Test
  fun historyKeepsTheNewestTurnsWithinBudgetAndStartsWithTheUser() {
    val lines = (1..40).flatMap { i ->
      listOf(
        ChatLine(i * 2L, Who.USER, "(Answer rules: …) question $i", display = "question $i"),
        ChatLine(i * 2L + 1, Who.MODEL, "answer $i ".repeat(40) + "\nNEXT: a | b"),
      )
    }
    val h = ContextManager.history(lines, windowTokens = 2048)
    assertTrue(h.isNotEmpty())
    assertEquals(HMessage.Role.USER, h.first().role)
    assertEquals("question 40", h[h.size - 2].text)          // the user's words, not the rule block
    assertTrue(h.none { it.text.contains("NEXT:") })          // UI furniture dropped
    assertTrue(h.sumOf { ContextManager.tokens(it.text) } <= (2048 * ContextManager.HISTORY_SHARE).toInt())
  }
}
