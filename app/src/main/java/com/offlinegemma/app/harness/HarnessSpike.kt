package com.offlinegemma.app.harness

import android.util.Log
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.ResponseFormat
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.tool
import com.offlinegemma.app.App
import org.json.JSONObject

/**
 * Phase 0 go/no-go for the harness, run on a device with `--ez harness_spike true`.
 * Answers four questions about LiteRT-LM 0.19.1 + Gemma 4 E2B and logs them under tag "HarnessSpike":
 *  1. Does the model emit NATIVE tool calls (Message.toolCalls) when it should, and not when it shouldn't?
 *  2. Does a ToolResponse fed back produce a grounded answer?
 *  3. Does Conversation.clone() give an isolated side conversation without disturbing the original?
 *  4. Does ResponseFormat.json constrain a verdict?
 * Not product code: deleted once the harness lands.
 */
object HarnessSpike {
  private const val TAG = "HarnessSpike"

  private class SpikeTool(private val desc: String) : OpenApiTool {
    override fun getToolDescriptionJsonString() = desc
    override fun execute(json: String): String = "{}" // never called: automaticToolCalling = false
  }

  private fun fn(name: String, description: String, param: String, paramDesc: String) = SpikeTool(
    JSONObject()
      .put("name", name)
      .put("description", description)
      .put(
        "parameters",
        JSONObject().put("type", "object")
          .put("properties", JSONObject().put(param, JSONObject().put("type", "string").put("description", paramDesc)))
          .put("required", org.json.JSONArray().put(param)),
      ).toString(),
  )

  private val tools = listOf(
    tool(fn("web_search", "Search the web for current facts, news, people, prices.", "query", "Search words")),
    tool(fn("calculate", "Evaluate an arithmetic expression exactly, e.g. 0.17*2350.", "expression", "JavaScript arithmetic")),
    tool(fn("study_search", "Search the student's offline study files (Bangladesh exam questions, textbooks).", "query", "Search words")),
  )

  private const val SYSTEM = "You are Jonaki AI, an assistant for Bangladeshi students. " +
    "Use a tool when it helps: calculate for any arithmetic, study_search for exam/textbook facts, " +
    "web_search for current or unknown facts. Answer directly when no tool is needed."

  private fun cfg(history: List<Message> = emptyList()) = ConversationConfig(
    systemInstruction = Contents.of(SYSTEM),
    initialMessages = history,
    tools = tools,
    samplerConfig = SamplerConfig(topK = 40, topP = 0.9, temperature = 0.7),
    automaticToolCalling = false,
    maxOutputToken = 400,
  )

  suspend fun run(app: App) {
    val out = app.gemma.withEngine { e -> probe(e) }
    Log.i(TAG, "done: ${out ?: "engine not loaded"}")
    app.chat.resumeModel()
  }

  private fun t0() = System.currentTimeMillis()

  private fun probe(e: Engine): String {
    val cases = listOf(
      "What is 17% of 2350?",
      "বাংলাদেশের জাতীয় পতাকার নকশাকার কে?",
      "Who won the 2026 FIFA World Cup?",
      "Write a two-line poem about rain.",
    )
    var nativeOk = 0
    for (q in cases) {
      val conv = e.createConversation(cfg())
      try {
        val s = t0()
        val m = conv.sendMessage(q)
        val calls = m.toolCalls
        Log.i(TAG, "Q: $q\n  calls=${calls.map { "${it.name}(${it.arguments})" }}\n  text='${m.contents.toString().take(200)}'\n  ${t0() - s} ms")
        if (calls.isNotEmpty()) {
          nativeOk++
          val c = calls.first()
          val fake = when (c.name) {
            "calculate" -> "399.5"
            "study_search" -> "প্রশ্ন: বাংলাদেশের জাতীয় পতাকার নকশাকার কে? উত্তর: কামরুল হাসান"
            else -> "[1] FIFA.com: Spain beat Argentina 1-0 in the 2026 World Cup final."
          }
          val s2 = t0()
          val ans = conv.sendMessage(Message.tool(Contents.of(Content.ToolResponse(c.name, fake))))
          Log.i(TAG, "  after tool: calls=${ans.toolCalls.map { it.name }} text='${ans.contents.toString().take(300)}' ${t0() - s2} ms")
        }
      } catch (t: Throwable) {
        Log.w(TAG, "Q failed: $q", t)
      } finally {
        runCatching { conv.close() }
      }
    }

    // 3. clone isolation
    var cloneOk = "n/a"
    runCatching {
      val main = e.createConversation(cfg())
      main.sendMessage("My name is Rafi. Remember it. Reply OK.")
      val before = main.getTokenCount()
      val side = main.clone()
      side.sendMessage("Reply with one word: YES or NO. Is the sky blue?")
      runCatching { side.close() }
      val after = main.getTokenCount()
      val recall = main.sendMessage("What is my name? One word.").contents.toString()
      cloneOk = "tokens before=$before after=$after recall='${recall.take(40)}'"
      runCatching { main.close() }
    }.onFailure { Log.w(TAG, "clone failed", it); cloneOk = "FAILED: ${it.message}" }
    Log.i(TAG, "clone: $cloneOk")

    // 4. constrained verdict
    var jsonOk = "n/a"
    runCatching {
      val c = e.createConversation(ConversationConfig(systemInstruction = Contents.of("You check answers."), maxOutputToken = 60, enableResponseFormat = true))
      val schema = """{"type":"object","properties":{"verdict":{"type":"string","enum":["YES","NO"]},"reason":{"type":"string"}},"required":["verdict"]}"""
      val m = c.sendMessage(
        "Is 17% of 2350 equal to 400? Reply as JSON.",
        emptyMap<String, Any>(), null, null, null, 60, null, ResponseFormat.json(schema),
      )
      jsonOk = m.contents.toString().take(160)
      runCatching { c.close() }
    }.onFailure { Log.w(TAG, "json failed", it); jsonOk = "FAILED: ${it.message}" }
    Log.i(TAG, "json: $jsonOk")
    return "native tool calls on $nativeOk/${cases.size} prompts; clone=$cloneOk; json=$jsonOk"
  }
}
