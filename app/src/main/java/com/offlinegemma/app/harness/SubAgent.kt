package com.offlinegemma.app.harness

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Side jobs for the harness — Claude Code's sub-agents, sized for a phone.
 *
 * A sub-agent is a short, self-contained question with its own system prompt, its own answer budget
 * and **no tools**: a figure caption check, a page lookup, a one-line summary, a verdict. It never
 * sees the chat transcript and never adds to it, so a side job cannot derail the answer being written.
 *
 * ## Why serial, and why not [Conversation.clone]
 * Two conversations alive at once doubles the KV cache. The handoff records `clone()` working, but
 * on a 4 GB phone (OPPO CPH2895) that is the difference between an answer and a kill, and the model
 * that ships most often is E4B with a 4096-token window. So sub-agents here run **one at a time**,
 * behind a mutex, and the engine hands over its one conversation for the duration. The alternative —
 * two live conversations — would also break requirement 4 in AGENTS.md ("one conversation at a time").
 *
 * ## The restore rule
 * Every caller of a side job must get its conversation back, including when the job throws or is
 * cancelled. [run] therefore always calls its `restore` callback, in a `finally`, exactly like
 * `GemmaEngine.oneShot`'s callers do by hand. That rule is the reason this class exists: the old
 * path rebuilt the chat at ~20 call sites and one of them eventually forgot.
 */
class SubAgent(
  /** The engine's one-conversation port, opened per job and closed by [run]. */
  private val model: ModelPort,
  /** Rebuilds the caller's conversation once the job is done, whatever happened. */
  private val restore: suspend () -> Unit,
  /** Names the side job in the trace, so a slow turn can be attributed to the right caller. */
  private val trace: (kind: String, detail: String) -> Unit = { _, _ -> },
) {
  /** What a side job asks for: a role, a prompt, and how much answer it may write. */
  data class Job(
    val name: String,
    val role: String,
    val prompt: String,
    val maxOutputChars: Int = 600,
  )

  /** One job at a time: the engine holds a single conversation. */
  private val oneAtATime = Mutex()

  /**
   * Runs [job] and returns its answer, or "" when the model said nothing (every caller already
   * treats "" as "no answer"). Never throws for a model failure — a side job must not be able to
   * fail the turn that started it.
   */
  suspend fun run(job: Job): String = oneAtATime.withLock {
    val started = System.currentTimeMillis()
    trace("SUBAGENT", "${job.name} start")
    var session: ModelSession? = null
    try {
      session = model.open(system = job.role, history = emptyList(), tools = emptyList(), precise = true)
      val reply = session.send(HInput.User(job.prompt)) { }
      val text = reply.text.trim().take(job.maxOutputChars)
      trace("SUBAGENT", "${job.name} ${text.length}ch ${System.currentTimeMillis() - started}ms")
      text
    } catch (t: Throwable) {
      trace("SUBAGENT", "${job.name} failed: ${t.message ?: t::class.simpleName}")
      if (t is kotlinx.coroutines.CancellationException) throw t
      ""
    } finally {
      session?.let { runCatching { it.close() } }
      // The caller's chat is restored even when the job above threw — that is the whole point.
      runCatching { restore() }.onFailure {
        trace("SUBAGENT", "${job.name}: restore failed: ${it.message ?: it::class.simpleName}")
      }
    }
  }
}
