package com.offlinegemma.app.harness

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The Jonaki agent loop — Claude Code's loop on a phone:
 *
 *   open session (system prompt + history + tools)
 *   send the user's turn
 *   while the model calls tools (≤ [maxSteps]):
 *       for each call: PreTool hooks → run (time-limited) → PostTool hooks → collect result
 *       send the results back
 *   Stop hooks on the answer; a failed check goes back to the model as a fix request (≤ [maxFixes])
 *
 * The AI decides what to look up and when to stop; the app only guards. Everything the user should
 * see goes through [Events]; nothing here touches Android, so the loop is unit-tested with a fake model.
 */
class AgentLoop(
  private val model: ModelPort,
  private val tools: ToolRegistry,
  private val hooks: List<Hook>,
  private val maxSteps: Int = 6,
  private val maxFixes: Int = 2,
  private val toolTimeoutMs: Long = 45_000,
) {
  interface Events {
    /** A piece of the visible answer, as it streams. */
    suspend fun text(piece: String) {}
    /** The visible answer is replaced by [full] (after a hidden fix round, or "" before tool results). */
    suspend fun replaceText(full: String) {}
    suspend fun toolStart(call: ToolCall) {}
    suspend fun toolEnd(call: ToolCall, result: ToolResult, ms: Long) {}
    suspend fun status(text: String?) {}
    fun trace(kind: String, detail: String) {}
  }

  data class Outcome(val text: String, val steps: Int, val toolCalls: Int, val fixes: Int, val stoppedAtLimit: Boolean)

  @Volatile private var session: ModelSession? = null

  /** The Stop button: stops the model step in progress. The caller cancels the coroutine too. */
  fun cancel() { session?.cancel() }

  suspend fun run(
    system: String,
    history: List<HMessage>,
    user: HInput.User,
    ctx: TurnContext,
    precise: Boolean,
    events: Events,
  ): Outcome {
    val offered = tools.available(ctx)
    events.trace("OPEN", "tools=${offered.map { it.name }} history=${history.size}")
    val s = model.open(system, history, offered.map { it.spec }, precise)
    session = s
    try {
      var input: HInput = user
      var steps = 0
      var toolCallCount = 0
      var fixes = 0
      var answer = ""
      var hidden = false // a fix round streams off-screen and replaces the answer when it is better
      while (true) {
        currentCoroutineContext().ensureActive()
        steps++
        val reply = s.send(input) { piece -> if (!hidden) events.text(piece) }
        events.trace("STEP $steps", "text=${reply.text.length}ch calls=${reply.toolCalls.map { "${it.name}(${it.args})" }} tokens=${s.tokensUsed}")

        // Native tool calls are the path. When the runtime reports none, the model may still have
        // written a call as text (it imitates the shape it saw in a tool result). Reading that back
        // is the difference between the tool being used and the turn silently having no tools —
        // measured on E4B: a turn that asked for `calculate` in prose answered nothing at all.
        val calls = reply.toolCalls.ifEmpty {
          TextProtocol.calls(reply.text, offered.map { it.name }.toSet()).also {
            if (it.isNotEmpty()) events.trace("TEXT", "recovered ${it.size} call(s) from the reply text")
          }
        }
        val text = if (calls.isEmpty()) reply.text else TextProtocol.strip(reply.text)

        if (calls.isNotEmpty() && steps < maxSteps) {
          // The model chose tools. Whatever it said around the call is not the answer.
          if (!hidden && text.isNotBlank()) events.replaceText(answer)
          val results = calls.map { call ->
            toolCallCount++
            call.name to runTool(call, ctx, events)
          }
          input = HInput.ToolResults(results)
          continue
        }
        if (calls.isNotEmpty()) {
          // Out of steps while still calling tools: one last turn without them.
          events.trace("LIMIT", "max steps reached; asking for the answer")
          input = HInput.Note("Stop using tools now. Answer my question with what you already have.")
          if (steps < maxSteps + 1) continue
        }

        val candidate = text.trim()
        if (hidden) {
          // A fix must not throw away most of a good answer: a much shorter rewrite is a refusal or a
          // truncation, not a fix. (The old path compared against a blanked screen and accepted it.)
          if (candidate.isNotBlank() && (answer.isBlank() || candidate.length * 3 >= answer.length)) {
            answer = candidate
            events.replaceText(answer)
          } else {
            events.trace("FIX", "rewrite rejected (${candidate.length}ch vs ${answer.length}ch)")
          }
        } else {
          answer = candidate
        }

        val problem = hooks.firstNotNullOfOrNull { it.onStop(answer, ctx) }
        if (problem != null && fixes < maxFixes) {
          fixes++
          events.trace("HOOK", problem)
          events.status("Checking the answer…")
          hidden = answer.isNotBlank()
          input = HInput.Note(problem)
          continue
        }
        if (problem != null) events.trace("HOOK", "still failing after $fixes fixes: $problem")
        events.status(null)
        return Outcome(answer, steps, toolCallCount, fixes, stoppedAtLimit = steps > maxSteps)
      }
    } finally {
      session = null
      s.close()
    }
  }

  private suspend fun runTool(call: ToolCall, ctx: TurnContext, events: Events): String {
    val tool = tools.find(call.name)
    events.toolStart(call)
    val started = System.currentTimeMillis()
    val blocked = hooks.firstNotNullOfOrNull { it.preTool(call, ctx) }
    var result = when {
      tool == null -> ToolResult("There is no tool called '${call.name}'.", ok = false)
      blocked != null -> ToolResult(blocked, ok = false, chip = "skipped")
      !tool.available(ctx) -> ToolResult("${call.name} is not available right now.", ok = false)
      else -> withTimeoutOrNull(toolTimeoutMs) {
        runCatching { tool.run(call, ctx) }.getOrElse { ToolResult("${call.name} failed: ${it.message ?: "error"}", ok = false) }
      } ?: ToolResult("${call.name} took too long and was stopped.", ok = false, chip = "timeout")
    }
    hooks.forEach { result = it.postTool(call, result, ctx) }
    val ms = System.currentTimeMillis() - started
    events.toolEnd(call, result, ms)
    events.trace("TOOL", "${call.name} ok=${result.ok} ${ms}ms ${result.text.take(80).replace('\n', ' ')}")
    return result.text
  }
}
