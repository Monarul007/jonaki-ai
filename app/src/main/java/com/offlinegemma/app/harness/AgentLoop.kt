package com.offlinegemma.app.harness

import kotlin.coroutines.cancellation.CancellationException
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
      var workSteps = 0 // steps that called a real tool; checklist/memory updates are free (up to a cap)
      var limitNoted = false
      var toolCallCount = 0
      var fixes = 0
      var answer = ""
      var hidden = false // a fix round streams off-screen and replaces the answer when it is better
      while (true) {
        currentCoroutineContext().ensureActive()
        steps++
        // An engine failure halfway through the answer (seen on E2B: "Failed to invoke the compiled
        // model" once prompt + answer outgrew the 4096-token window) must not throw away what the
        // student has already read on screen. With no text yet, it is a real failure and propagates.
        val streamed = StringBuilder()
        var broken = false
        val reply = try {
          s.send(input) { piece -> streamed.append(piece); if (!hidden) events.text(piece) }
        } catch (c: CancellationException) {
          throw c
        } catch (e: Exception) {
          if (streamed.isBlank()) throw e
          broken = true
          events.trace("CUT", "engine failed after ${streamed.length}ch: ${e.message?.take(80)}")
          ModelReply(streamed.toString(), emptyList())
        }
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

        val bookkeepingOnly = calls.isNotEmpty() && calls.all { tools.find(it.name)?.bookkeeping == true }
        if (calls.isNotEmpty() && !bookkeepingOnly) workSteps++
        val withinBudget = if (bookkeepingOnly) steps < maxSteps + FREE_STEPS else workSteps < maxSteps
        // Room for the answer is part of the budget: tool results fill the window, and an answer that
        // does not fit kills the engine mid-sentence. Below a third of the window, stop looking.
        val room = if (s.tokensUsed >= 0 && model.windowTokens > 0) model.windowTokens - s.tokensUsed else Int.MAX_VALUE
        val roomy = room >= model.windowTokens / 3
        if (calls.isNotEmpty() && withinBudget && roomy && !limitNoted && !broken) {
          // The model chose tools. Whatever it said around the call is not the answer.
          if (!hidden && text.isNotBlank()) events.replaceText(answer)
          val results = calls.map { call ->
            toolCallCount++
            call.name to runTool(call, ctx, events)
          }
          input = HInput.ToolResults(results)
          continue
        }
        if (calls.isNotEmpty() && !broken) {
          // Out of steps (or out of room) while still calling tools: one last turn without them.
          events.trace("LIMIT", if (roomy) "max steps reached; asking for the answer" else "window nearly full ($room tokens left); asking for the answer")
          // Restate the request: by now it sits far back in a nearly full window, and a bare "answer my
          // question" got "your question is not clear" on the device. The open checklist items say
          // what the answer still has to cover.
          if (!limitNoted) {
            limitNoted = true
            input = HInput.Note(answerNowNote(ctx, user, room.takeIf { !roomy || it < model.windowTokens / 2 }))
            continue
          }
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

        val tidied = hooks.fold(answer) { a, h -> h.tidy(a, ctx) }
        if (tidied != answer) {
          events.trace("TIDY", "${answer.length}ch -> ${tidied.length}ch")
          answer = tidied
          events.replaceText(answer)
        }

        if (broken) {
          // The session is dead: no fix rounds, keep what was written.
          events.status(null)
          return Outcome(answer, steps, toolCallCount, fixes, stoppedAtLimit = true)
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
        return Outcome(answer, steps, toolCallCount, fixes, stoppedAtLimit = limitNoted)
      }
    } finally {
      session = null
      s.close()
    }
  }

  private fun answerNowNote(ctx: TurnContext, user: HInput.User, roomTokens: Int?): String {
    val request = ctx.question.ifBlank { user.text }.trim().take(500)
    val open = ctx.todos.filter { !it.done }.map { it.text }
    return buildString {
      append("Stop using tools now. Using what you already found, write the final answer to my request: \"")
      append(request).append("\"")
      if (open.isNotEmpty()) append("\nIt must still cover:\n").append(open.joinToString("\n") { "- $it" })
      // Bengali runs ~3-4 tokens a word; a word count is something a small model can actually follow.
      if (roomTokens != null) {
        val words = ((roomTokens - 150) / 4).coerceAtLeast(40)
        append("\nThere is room for about $words words in total, so keep every part short.")
      }
    }
  }

  private companion object {
    /** Extra steps a turn may spend only on bookkeeping tools, so a plan-rewriting loop still ends. */
    const val FREE_STEPS = 2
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
