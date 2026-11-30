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
    // One source was read, so [3] is a wrong number the model must fix (not one the app can just drop).
    val c = ctx().also { it.sources.number(Source("A", "https://a")) }
    val out = AgentLoop(model, ToolRegistry(emptyList()), listOf(CitationHook())).run("sys", emptyList(), HInput.User("q"), c, false, Screen())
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
  fun stepLimitNoteRepeatsTheRequestAndTheOpenChecklist() = runBlocking {
    // Seen on the emulator: after 6 tool steps the model was told "answer my question" and, with the
    // question far back in a full window, replied "your question is not clear". The note must carry it.
    val todo = com.offlinegemma.app.harness.TodoTool()
    val web = EchoTool(spec("study_search")) { _, _ -> ToolResult("nothing", ok = false) }
    val model = ScriptedModel(
      call("todo_write", "items" to "[x] (a) first\n[ ] (b) second"),
      call("study_search", "query" to "a"),
      call("study_search", "query" to "b"),
      call("study_search", "query" to "c"),
      text("(a) … (b) …"),
    )
    AgentLoop(model, ToolRegistry(listOf(todo, web)), emptyList(), maxSteps = 3)
      .run("sys", emptyList(), HInput.User("Answer parts (a) and (b) on this page.\n[Line 1] page text"),
        TurnContext("Answer parts (a) and (b) on this page.", false, true, webAllowed = true, pageText = "", documents = emptyMap()),
        false, Screen())
    val note = model.inputs.filterIsInstance<HInput.Note>().single()
    assertTrue(note.text, note.text.contains("Answer parts (a) and (b) on this page."))
    assertTrue(note.text, note.text.contains("(b) second"))
    assertTrue(note.text, !note.text.contains("(a) first"))
    assertTrue(note.text, !note.text.contains("[Line 1]"))
  }

  @Test
  fun checklistUpdatesDoNotUseUpTheStepBudget() = runBlocking {
    // Writing and ticking the plan is bookkeeping, not work: on the device three todo_write calls took
    // half of the six steps and the turn ran out before any part was answered.
    val todo = com.offlinegemma.app.harness.TodoTool()
    val web = EchoTool(spec("study_search")) { _, _ -> ToolResult("found", ok = true) }
    val model = ScriptedModel(
      call("todo_write", "items" to "[ ] (a)\n[ ] (b)"),
      call("study_search", "query" to "a"),
      call("todo_write", "items" to "[x] (a)\n[ ] (b)"),
      call("study_search", "query" to "b"),
      text("(a) … (b) …"),
    )
    val out = AgentLoop(model, ToolRegistry(listOf(todo, web)), emptyList(), maxSteps = 3)
      .run("sys", emptyList(), HInput.User("q"), ctx(), false, Screen())
    assertEquals(2, web.runs)
    assertTrue(model.inputs.none { it is HInput.Note })
    assertEquals("(a) … (b) …", out.text)
  }

  @Test
  fun citationsWithNoSourcesAreDroppedByTheAppNotRewritten() = runBlocking {
    // Seen on the emulator: asked to "remove the numbers", the model replaced a correct answer with an
    // apology about links. With no sources at all there is nothing to fix but the markers themselves.
    val model = ScriptedModel(text("লুই কান নকশা করেছিলেন [1]।"), text("দুঃখিত, আমি কোনো লিঙ্ক ব্যবহার করিনি।"))
    val screen = Screen()
    val out = AgentLoop(model, ToolRegistry(emptyList()), listOf(CitationHook())).run("sys", emptyList(), HInput.User("q"), ctx(), false, screen)
    assertEquals("লুই কান নকশা করেছিলেন।", out.text)
    assertEquals("লুই কান নকশা করেছিলেন।", screen.shown.toString())
    assertEquals(0, out.fixes)
    assertEquals(1, model.inputs.size)
  }

  @Test
  fun codeIndexesAreNotMistakenForCitations() {
    val c = ctx()
    val code = "Use `a[1]` here.\n```\nx = arr[1]\ny = [1, 2]\n```"
    assertEquals(code, CitationHook().tidy(code, c))
  }

  /** A model whose window is nearly full and whose engine can fail mid-answer, like E2B at 4096. */
  private class TightModel(private val used: Int, private vararg val replies: Any) : ModelPort {
    val inputs = mutableListOf<HInput>()
    override val windowTokens = 4096
    override suspend fun open(system: String, history: List<HMessage>, tools: List<ToolSpec>, precise: Boolean) = object : ModelSession {
      var i = 0
      override suspend fun send(input: HInput, onText: suspend (String) -> Unit): ModelReply {
        inputs += input
        return when (val r = replies.getOrNull(i++)) {
          is ModelReply -> { if (r.text.isNotEmpty()) onText(r.text); r }
          is String -> { onText(r); throw IllegalStateException("Failed to invoke the compiled model") }
          else -> ModelReply("", emptyList())
        }
      }
      override fun cancel() {}
      override fun close() {}
      override val tokensUsed = used
    }
  }

  @Test
  fun aNearlyFullWindowStopsToolsAndAsksForAShortAnswer() = runBlocking {
    val web = EchoTool(spec("study_search")) { _, _ -> ToolResult("found", ok = true) }
    val model = TightModel(3400, call("study_search", "query" to "a"), text("(a) … (b) …"))
    val out = AgentLoop(model, ToolRegistry(listOf(web)), emptyList()).run("sys", emptyList(), HInput.User("q"), ctx(), false, Screen())
    assertEquals(0, web.runs)
    val note = model.inputs.filterIsInstance<HInput.Note>().single().text
    assertTrue(note, note.contains("Stop using tools") && note.contains("words"))
    assertEquals("(a) … (b) …", out.text)
  }

  @Test
  fun anEngineFailureMidAnswerKeepsWhatWasWritten() = runBlocking {
    val model = TightModel(1000, "(ক) উত্তর … (খ) উত্তর")
    val screen = Screen()
    val out = AgentLoop(model, ToolRegistry(emptyList()), DefaultHooks.all()).run("sys", emptyList(), HInput.User("q"), ctx(), false, screen)
    assertEquals("(ক) উত্তর … (খ) উত্তর", out.text)
    assertEquals(1, model.inputs.size) // no fix round on a broken session
  }

  @Test
  fun anEngineFailureBeforeAnyTextStillFails() {
    val model = TightModel(1000, "")
    val thrown = runCatching {
      runBlocking { AgentLoop(model, ToolRegistry(emptyList()), emptyList()).run("sys", emptyList(), HInput.User("q"), ctx(), false, Screen()) }
    }.exceptionOrNull()
    assertNotNull(thrown)
  }

  @Test
  fun afterAWebSearchTheModelIsAskedOnceWhetherJinaIsNeeded() = runBlocking {
    // Seen on the emulator: DuckDuckGo's results lacked the answer and the model replied "not stated in
    // the search results" without trying jina_search. One self-check after a web search fixes that.
    Jina.apiKey = "jina_test"
    try {
      val web = EchoTool(spec("web_search")) { _, _ -> ToolResult("[1] something else", ok = true) }
      val jina = EchoTool(ToolSpec("jina_search", "t", listOf(ToolSpec.Param("query", "string", "q")))) { _, _ -> ToolResult("[2] 300 seats", ok = true) }
      val model = ScriptedModel(
        call("web_search", "query" to "hall seats"),
        text("The results do not say how many seats the hall has."),
        call("jina_search", "query" to "hall seating capacity"),
        text("The hall has 300 seats [2]."),
      )
      val hooks = listOf(com.offlinegemma.app.harness.SearchDeeperHook(), DuplicateGuard())
      val out = AgentLoop(model, ToolRegistry(listOf(web, jina)), hooks).run("sys", emptyList(), HInput.User("q"), ctx(), false, Screen())
      assertEquals(1, jina.runs)
      assertEquals("The hall has 300 seats [2].", out.text)
      assertEquals(1, model.inputs.filterIsInstance<HInput.Note>().size)
    } finally {
      Jina.apiKey = ""
    }
  }

  @Test
  fun noJinaKeyOrNoWebSearchMeansNoSelfCheck() {
    val hook = com.offlinegemma.app.harness.SearchDeeperHook()
    val c = ctx().also { it.searched += "web_search:x" }
    assertNull(hook.onStop("answer", c)) // no key
    Jina.apiKey = "jina_test"
    try {
      assertNull(hook.onStop("answer", ctx())) // key, but no web search this turn
      assertNotNull(hook.onStop("answer", c))
      assertNull(hook.onStop("answer", c)) // only once per turn
    } finally {
      Jina.apiKey = ""
    }
  }

  @Test
  fun checklistOnlyLoopStillEnds() = runBlocking {
    // Bookkeeping is free but not unlimited: a model that only ever rewrites its plan must still stop.
    val todo = com.offlinegemma.app.harness.TodoTool()
    val replies = Array(30) { call("todo_write", "items" to "[ ] (a)") }
    val model = ScriptedModel(*replies)
    val out = AgentLoop(model, ToolRegistry(listOf(todo)), emptyList(), maxSteps = 3)
      .run("sys", emptyList(), HInput.User("q"), ctx(), false, Screen())
    assertTrue("steps=${out.steps}", out.steps <= 8)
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
