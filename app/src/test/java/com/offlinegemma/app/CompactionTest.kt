package com.offlinegemma.app

import com.offlinegemma.app.harness.ContextManager
import com.offlinegemma.app.harness.Digest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Compaction: older turns are summarised rather than silently dropped. The regression this guards
 * is a follow-up ("now update it") that depends on facts stated at the very start of the chat.
 */
class CompactionTest {

  private fun turn(i: Int, who: Who, chars: Int) = ChatLine(
    id = i.toLong(),
    who = who,
    text = "x".repeat(chars),
    display = if (who == Who.USER) "x".repeat(chars) else "",
    done = true,
  )

  /** A chat longer than the window: the oldest turns must come back as `dropped`, not vanish. */
  @Test
  fun `turns that do not fit are reported as dropped`() {
    // 40 answers of 2000 chars each: far more than 40% of an 8192-token window.
    val lines = (1..40).flatMap { listOf(turn(it * 10, Who.USER, 300), turn(it * 10 + 1, Who.MODEL, 2000)) }
    val split = ContextManager.split(lines, 8192)
    assertTrue("something must have been kept", split.kept.isNotEmpty())
    assertTrue("something must have been dropped", split.dropped.isNotEmpty())
    // Nothing may appear in both, and the two together are the whole usable chat.
    assertTrue(split.kept.none { k -> split.dropped.any { it.id == k.id } })
    assertEquals(lines.size, split.kept.size + split.dropped.size)
  }

  @Test
  fun `a history always starts with the user`() {
    val lines = (1..30).flatMap { listOf(turn(it * 10, Who.USER, 400), turn(it * 10 + 1, Who.MODEL, 1600)) }
    val split = ContextManager.split(lines, 4096)
    assertEquals(Who.USER, split.kept.first().who)
  }

  @Test
  fun `a chat that fits is not divided`() {
    val lines = listOf(turn(1, Who.USER, 100), turn(2, Who.MODEL, 200))
    val split = ContextManager.split(lines, 8192)
    assertEquals(2, split.kept.size)
    assertTrue(split.dropped.isEmpty())
  }

  @Test
  fun `dropped turns are the oldest ones, in reading order`() {
    val lines = (1..30).flatMap { listOf(turn(it * 10, Who.USER, 400), turn(it * 10 + 1, Who.MODEL, 1600)) }
    val split = ContextManager.split(lines, 4096)
    assertEquals(split.dropped.map { it.id }.sorted(), split.dropped.map { it.id })
    assertTrue("dropped must precede kept", split.dropped.last().id < split.kept.first().id)
  }

  /** The digest is cached on what it summarised, so the extra model call is not paid every turn. */
  @Test
  fun `the digest is reused while the compacted prefix is unchanged`() {
    Digest.clear()
    val key = Digest.Key("E4B", 6, "first", "last")
    assertEquals(null, Digest.get(key))
    Digest.put(key, "digest text")
    assertEquals("digest text", Digest.get(key))
    // A different prefix is a different key: a stale digest must not be reused.
    assertEquals(null, Digest.get(key.copy(count = 10)))
    assertEquals(null, Digest.get(key.copy(model = "E2B")))
    Digest.clear()
    assertEquals(null, Digest.get(key))
  }

  @Test
  fun `the summarising prompt asks for the facts a follow-up needs`() {
    val dropped = listOf(turn(1, Who.USER, 20), turn(2, Who.MODEL, 20))
    val p = Digest.prompt(dropped)
    for (needed in listOf("name", "number", "book", "decision")) {
      assertTrue("prompt should keep $needed", p.contains(needed, ignoreCase = true))
    }
    // It must carry the turns themselves, labelled so the model can tell who said what.
    assertTrue(p.contains("Me: "))
    assertTrue(p.contains("You: "))
  }
}
