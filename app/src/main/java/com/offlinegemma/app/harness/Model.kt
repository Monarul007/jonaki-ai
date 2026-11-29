package com.offlinegemma.app.harness

/**
 * The harness's view of a language model, kept free of LiteRT types so the agent loop can be unit
 * tested on the JVM with a scripted model (LiteRT classes cannot load in the JVM 17 test runtime).
 *
 * Shape follows Claude Code's model contract: a session is opened with a system prompt, prior history
 * and the tool list; each [ModelSession.send] returns either text (the turn is done) or tool calls
 * (the harness runs them and sends their results back).
 */

/** One prior chat message, already reduced to text. */
data class HMessage(val role: Role, val text: String) {
  enum class Role { USER, MODEL }
}

/** A tool the model may call: name, description, and a JSON-schema-like parameter list. */
data class ToolSpec(val name: String, val description: String, val params: List<Param>) {
  data class Param(val name: String, val type: String, val description: String, val required: Boolean = true)
}

data class ToolCall(val name: String, val args: Map<String, Any?>) {
  fun arg(key: String): String = args[key]?.toString()?.trim().orEmpty()
}

/** What the model produced for one send: its text and any tool calls it made. */
data class ModelReply(val text: String, val toolCalls: List<ToolCall>)

/** What is sent to the model in one step. */
sealed interface HInput {
  /** The user's turn (first step only). Images/audio are passed only here. */
  data class User(val text: String, val images: List<ByteArray> = emptyList(), val audio: List<ByteArray> = emptyList()) : HInput
  /** The results of the tool calls the model just made, in the same order. */
  data class ToolResults(val results: List<Pair<String, String>>) : HInput
  /** A harness note (a hook asking for a fix, or "answer now"). Sent as a user message. */
  data class Note(val text: String) : HInput
}

interface ModelSession {
  /** Sends [input]; [onText] receives the visible answer as it streams. */
  suspend fun send(input: HInput, onText: suspend (String) -> Unit): ModelReply
  /** Stops the generation in progress (the Stop button). Safe from any thread. */
  fun cancel()
  fun close()
  /** Tokens held by the session so far, or -1 when unknown. */
  val tokensUsed: Int
}

interface ModelPort {
  /** Opens a session. [tools] may be empty (no tool use this turn). */
  suspend fun open(system: String, history: List<HMessage>, tools: List<ToolSpec>, precise: Boolean): ModelSession
  /** The context window in tokens, for the [ContextManager]. */
  val windowTokens: Int
}
