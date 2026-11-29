package com.offlinegemma.app

import com.offlinegemma.app.harness.AgentLoop
import com.offlinegemma.app.harness.HInput
import com.offlinegemma.app.harness.HMessage
import com.offlinegemma.app.harness.JonakiTool
import com.offlinegemma.app.harness.ModelPort
import com.offlinegemma.app.harness.ModelReply
import com.offlinegemma.app.harness.ModelSession
import com.offlinegemma.app.harness.TextProtocol
import com.offlinegemma.app.harness.ToolCall
import com.offlinegemma.app.harness.ToolRegistry
import com.offlinegemma.app.harness.ToolResult
import com.offlinegemma.app.harness.ToolSpec
import com.offlinegemma.app.harness.TurnContext
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The text-protocol fallback: when the runtime reports no native tool call, a call the model wrote
 * as text is still executed instead of the turn silently having no tools.
 */
class TextProtocolTest {

  private fun ctx() = TurnContext(
    question = "what is 17% of 2350",
    bengali = false,
    online = false,
    webAllowed = false,
    pageText = "",
    documents = emptyMap(),
  )

  @Test
  fun `a plain answer is not a call`() {
    assertEquals(emptyList<ToolCall>(), TextProtocol.calls("Paris is the capital of France.", setOf("calculate")))
  }

  @Test
  fun `a nested-arguments call is read`() {
    val calls = TextProtocol.calls(
      """I'll work it out. <tool_call>{"name":"calculate","arguments":{"expression":"0.17 * 2350"}}</tool_call>""",
      setOf("calculate"),
    )
    assertEquals(1, calls.size)
    assertEquals("calculate", calls[0].name)
    assertEquals("0.17 * 2350", calls[0].arg("expression"))
  }

  @Test
  fun `flat arguments beside the name are read`() {
    val calls = TextProtocol.calls(
      """<tool_call>{"name":"calculate","expression":"2+2"}</tool_call>""",
      setOf("calculate"),
    )
    assertEquals("2+2", calls.single().arg("expression"))
  }

  @Test
  fun `a list argument stays a list`() {
    val calls = TextProtocol.calls(
      """<tool_call>{"name":"todo_write","arguments":{"items":["a","b","c"]}}</tool_call>""",
      setOf("todo_write"),
    )
    val items = calls.single().args["items"]
    assertTrue("expected a real list, got ${items?.javaClass}", items is List<*>)
    assertEquals(listOf("a", "b", "c"), items as List<*>)
  }

  @Test
  fun `an unknown tool name is ignored`() {
    val calls = TextProtocol.calls(
      """<tool_call>{"name":"delete_everything","arguments":{}}</tool_call>""",
      setOf("calculate"),
    )
    assertEquals(emptyList<ToolCall>(), calls)
  }

  /**
   * Only a well-formed block with a known name becomes a call. Messy-but-parseable JSON is accepted
   * on purpose (a small model writes `2+2` unquoted and org.json reads it as the string "2+2", which
   * is exactly the value the tool wants). What must never happen is inventing a call out of text
   * that names no known tool.
   */
  @Test
  fun `an unquoted argument is still read as its text`() {
    val calls = TextProtocol.calls("""<tool_call>{"name":"calculate","arguments":{"expression":2+2}}</tool_call>""", setOf("calculate"))
    assertEquals("2+2", calls.single().arg("expression"))
  }

  @Test
  fun `a block with no name is not a call`() {
    assertEquals(
      emptyList<ToolCall>(),
      TextProtocol.calls("""<tool_call>{"arguments":{"expression":"2+2"}}</tool_call>""", setOf("calculate")),
    )
  }

  @Test
  fun `a truncated block is not a call`() {
    assertEquals(
      emptyList<ToolCall>(),
      TextProtocol.calls("""<tool_call>{"name":"calculate","arguments":{"expr""", setOf("calculate")),
    )
  }

  @Test
  fun `markup never reaches the answer`() {
    val text = """The answer is 399.5 <tool_call>{"name":"calculate","arguments":{"expression":"1"}}</tool_call>"""
    assertEquals("The answer is 399.5", TextProtocol.strip(text))
  }

  // ---- the loop actually runs a recovered call ------------------------------------------------

  private class ScriptedModel(private vararg val replies: ModelReply) : ModelPort {
    val inputs = mutableListOf<HInput>()
    override val windowTokens = 8192
    override suspend fun open(system: String, history: List<HMessage>, tools: List<ToolSpec>, precise: Boolean): ModelSession {
      return object : ModelSession {
        var i = 0
        override suspend fun send(input: HInput, onText: suspend (String) -> Unit): ModelReply {
          inputs += input
          return replies.getOrElse(i++) { ModelReply("", emptyList()) }
        }
        override fun cancel() {}
        override fun close() {}
        override val tokensUsed = 0
      }
    }
  }

  private class RecordTool(override val spec: ToolSpec, private val answer: String) : JonakiTool {
    var runs = 0
    override suspend fun run(call: ToolCall, ctx: TurnContext): ToolResult {
      runs++
      return ToolResult(answer, ok = true)
    }
  }

  /** The regression: native calls empty, a call written as text, and the turn used to answer nothing. */
  @Test
  fun `a text call is executed and its result sent back`() = runBlocking {
    val tool = RecordTool(ToolSpec("calculate", "maths", emptyList()), "399.5")
    val model = ScriptedModel(
      ModelReply("""<tool_call>{"name":"calculate","arguments":{"expression":"0.17*2350"}}</tool_call>""", emptyList()),
      ModelReply("17% of 2350 is 399.5", emptyList()),
    )
    val loop = AgentLoop(model, ToolRegistry(listOf(tool)), emptyList())
    val outcome = loop.run("sys", emptyList(), HInput.User("what is 17% of 2350"), ctx(), precise = false, events = object : AgentLoop.Events {})

    assertEquals(1, tool.runs)
    assertEquals(1, outcome.toolCalls)
    assertEquals("17% of 2350 is 399.5", outcome.text)
    // The tool's result really was handed back to the model as a tool turn.
    assertTrue(model.inputs[1] is HInput.ToolResults)
  }

  @Test
  fun `text that is not a call is answered as before`() = runBlocking {
    val tool = RecordTool(ToolSpec("calculate", "maths", emptyList()), "unused")
    val model = ScriptedModel(ModelReply("Paris is the capital of France.", emptyList()))
    val loop = AgentLoop(model, ToolRegistry(listOf(tool)), emptyList())
    val outcome = loop.run("sys", emptyList(), HInput.User("capital of France?"), ctx(), precise = false, events = object : AgentLoop.Events {})
    assertEquals(0, tool.runs)
    assertEquals("Paris is the capital of France.", outcome.text)
  }
}
