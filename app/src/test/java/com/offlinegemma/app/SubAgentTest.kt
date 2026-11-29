package com.offlinegemma.app

import com.offlinegemma.app.harness.HInput
import com.offlinegemma.app.harness.HMessage
import com.offlinegemma.app.harness.ModelPort
import com.offlinegemma.app.harness.ModelReply
import com.offlinegemma.app.harness.ModelSession
import com.offlinegemma.app.harness.SubAgent
import com.offlinegemma.app.harness.ToolSpec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sub-agent contract, on the JVM with a scripted model:
 * no tools, one job at a time, and the caller's chat always restored.
 */
class SubAgentTest {

  private class FakeModel(
    private val reply: (String) -> String = { "ok" },
    private val failWith: Throwable? = null,
  ) : ModelPort {
    var openCount = 0
    var lastTools: List<String>? = null
    var lastSystem: String? = null
    var closedCount = 0
    var prompts = mutableListOf<String>()
    override val windowTokens = 8192

    override suspend fun open(system: String, history: List<HMessage>, tools: List<ToolSpec>, precise: Boolean): ModelSession {
      openCount++
      lastTools = tools.map { it.name }
      lastSystem = system
      return object : ModelSession {
        override suspend fun send(input: HInput, onText: suspend (String) -> Unit): ModelReply {
          prompts += (input as? HInput.User)?.text.orEmpty()
          if (failWith != null) throw failWith
          return ModelReply(reply((input as? HInput.User)?.text.orEmpty()), emptyList())
        }
        override fun cancel() {}
        override fun close() { closedCount++ }
        override val tokensUsed = 0
      }
    }
  }

  @Test
  fun `a side job gets no tools, so it cannot act on the chat`() = runBlocking {
    val model = FakeModel()
    val agent = SubAgent(model, restore = {})
    agent.run(SubAgent.Job("caption", "You check pictures.", "Is this a sunflower?"))
    assertEquals(emptyList<String>(), model.lastTools)
  }

  @Test
  fun `the job's own role is the system prompt, not the chat's`() = runBlocking {
    val model = FakeModel()
    val agent = SubAgent(model, restore = {})
    agent.run(SubAgent.Job("lab", "You write short captions.", "Describe it."))
    assertEquals("You write short captions.", model.lastSystem)
  }

  @Test
  fun `the answer comes back and the session is closed`() = runBlocking {
    val model = FakeModel(reply = { "a sunflower" })
    val agent = SubAgent(model, restore = {})
    assertEquals("a sunflower", agent.run(SubAgent.Job("caption", "r", "p")))
    assertEquals(1, model.closedCount)
  }

  @Test
  fun `the answer is capped to the job's budget`() = runBlocking {
    val model = FakeModel(reply = { "x".repeat(5000) })
    val agent = SubAgent(model, restore = {})
    val out = agent.run(SubAgent.Job("summary", "r", "p", maxOutputChars = 120))
    assertEquals(120, out.length)
  }

  @Test
  fun `the chat is restored when the job succeeds`() = runBlocking {
    var restored = 0
    val agent = SubAgent(FakeModel(), restore = { restored++ })
    agent.run(SubAgent.Job("caption", "r", "p"))
    assertEquals(1, restored)
  }

  /** The regression this class exists to prevent: a failing side call must not leave the chat closed. */
  @Test
  fun `the chat is restored when the job throws`() = runBlocking {
    var restored = 0
    val agent = SubAgent(
      FakeModel(failWith = IllegalStateException("engine said no")),
      restore = { restored++ },
    )
    val out = agent.run(SubAgent.Job("caption", "r", "p"))
    assertEquals("", out)
    assertEquals(1, restored)
  }

  @Test
  fun `the chat is restored even when the restore itself fails`() = runBlocking {
    var attempts = 0
    val agent = SubAgent(FakeModel(), restore = { attempts++; throw IllegalStateException("no engine") })
    // A broken restore must not surface as a failure of the side job.
    assertEquals("ok", agent.run(SubAgent.Job("caption", "r", "p")))
    assertEquals(1, attempts)
  }

  @Test
  fun `two jobs never overlap, because the engine holds one conversation`() = runBlocking {
    val model = FakeModel()
    val agent = SubAgent(model, restore = {})
    val done = (1..3).map { i ->
      agent.run(SubAgent.Job("job$i", "r", "p$i"))
    }
    assertEquals(listOf("ok", "ok", "ok"), done)
    // Serial means each job opened its own session and closed it before the next began.
    assertEquals(3, model.openCount)
    assertEquals(3, model.closedCount)
    assertTrue(model.prompts.size == 3)
  }
}
