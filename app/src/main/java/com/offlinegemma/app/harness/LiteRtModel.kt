package com.offlinegemma.app.harness

import android.util.Log
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.tool
import kotlinx.coroutines.flow.collect
import org.json.JSONArray
import org.json.JSONObject

/**
 * [ModelPort] over a loaded LiteRT-LM [Engine] with NATIVE tool calling (Phase-0 spike: Gemma 4 E2B
 * picked calculate / study_search / web_search correctly and skipped tools for a poem).
 *
 * Tools are declared to the runtime with `automaticToolCalling = false`: the runtime only reports the
 * calls; the harness runs them, so every call goes through its hooks, time limits and transcript.
 * One session = one LiteRT conversation for the whole turn, so the KV cache is reused between steps
 * (no re-prefill of the history after each tool call — the old path rebuilt it after every side call).
 */
class LiteRtModel(private val engine: Engine, override val windowTokens: Int) : ModelPort {

  private class Declared(private val json: String) : OpenApiTool {
    override fun getToolDescriptionJsonString() = json
    override fun execute(json: String) = "{}" // never called: the harness executes tools itself
  }

  private fun declare(spec: ToolSpec): Declared {
    val props = JSONObject()
    val required = JSONArray()
    spec.params.forEach { p ->
      props.put(p.name, JSONObject().put("type", p.type).put("description", p.description))
      if (p.required) required.put(p.name)
    }
    return Declared(
      JSONObject().put("name", spec.name).put("description", spec.description)
        .put("parameters", JSONObject().put("type", "object").put("properties", props).put("required", required))
        .toString(),
    )
  }

  override suspend fun open(system: String, history: List<HMessage>, tools: List<ToolSpec>, precise: Boolean): ModelSession {
    // Half the window for the answer, never more than MAX_OUTPUT. A fixed ceiling either truncates
    // a long Bengali answer (the 260-character cut) or, on a small-window model, leaves too little
    // room for the prompt and fails outright.
    val output = (windowTokens / 2).coerceIn(512, MAX_OUTPUT)
    val config = ConversationConfig(
      systemInstruction = Contents.of(system),
      initialMessages = history.map { if (it.role == HMessage.Role.USER) Message.user(it.text) else Message.model(it.text) },
      tools = tools.map { tool(declare(it)) },
      samplerConfig = if (precise) PRECISE else NORMAL,
      automaticToolCalling = false,
      maxOutputToken = output,
    )
    val conv = runCatching { engine.createConversation(config) }.getOrElse {
      // A history that does not fit: start without it rather than fail the turn (ContextManager
      // should prevent this; this is the last line of defence).
      Log.w(TAG, "open with ${history.size} history messages failed (${it.message}); retrying without history")
      engine.createConversation(
        ConversationConfig(
          systemInstruction = Contents.of(system),
          tools = tools.map { tool(declare(it)) },
          samplerConfig = if (precise) PRECISE else NORMAL,
          automaticToolCalling = false,
          maxOutputToken = output,
        ),
      )
    }
    return Session(conv)
  }

  private class Session(private val conv: Conversation) : ModelSession {
    override val tokensUsed: Int get() = runCatching { conv.getTokenCount() }.getOrDefault(-1)

    override suspend fun send(input: HInput, onText: suspend (String) -> Unit): ModelReply {
      val message = when (input) {
        is HInput.User -> Message.user(
          Contents.of(
            buildList<Content> {
              input.images.forEach { add(Content.ImageBytes(it)) }
              input.audio.forEach { add(Content.AudioBytes(it)) }
              add(Content.Text(input.text))
            },
          ),
        )
        is HInput.ToolResults -> Message.tool(Contents.of(input.results.map { (name, result) -> Content.ToolResponse(name, result) }))
        is HInput.Note -> Message.user(input.text)
      }
      val text = StringBuilder()
      val calls = mutableListOf<ToolCall>()
      conv.sendMessageAsync(message).collect { chunk ->
        chunk.toolCalls.forEach { c -> calls += ToolCall(c.name, c.arguments) }
        // contents (not the whole message): a tool-call chunk carries no visible text (spike: '').
        val piece = chunk.contents.toString()
        if (piece.isNotEmpty()) {
          text.append(piece)
          onText(piece)
        }
      }
      return ModelReply(text.toString(), calls)
    }

    override fun cancel() { runCatching { conv.cancelProcess() } }
    override fun close() { runCatching { conv.close() } }
  }

  companion object {
    private const val TAG = "LiteRtModel"
    /**
     * Output ceiling for one step. It cannot be guessed in characters: Bengali costs roughly one
     * token per glyph, and a LaTeX-heavy line like `$\text{}^{235}\text{U}$` spends several tokens
     * per visible character. Measured on E4B, 2048 tokens produced only 260 visible characters, so
     * the answer was being cut off mid-formula and read as a "short answer" rather than a stop.
     * [safety] keeps prompt + output inside the model's window.
     */
    private const val MAX_OUTPUT = 4096
    private val NORMAL = SamplerConfig(topK = 40, topP = 0.9, temperature = 0.7)
    private val PRECISE = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.4)
  }
}
