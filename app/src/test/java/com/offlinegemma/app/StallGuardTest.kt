package com.offlinegemma.app

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StallGuardTest {
  /** A long answer that keeps writing is never cut, however long it takes overall. */
  @Test fun aSlowButSteadyAnswerIsNotCut() = runBlocking {
    val got = mutableListOf<Int>()
    StallGuard.collect(flow { repeat(12) { delay(25); emit(it) } }, firstMs = 200, gapMs = 100, pollMs = 10) { got += it }
    assertEquals(12, got.size) // 300 ms in total, longer than either limit
  }

  @Test fun anAnswerThatStopsMovingIsStopped() = runBlocking {
    val got = mutableListOf<Int>()
    val e = runCatching {
      StallGuard.collect(flow { emit(1); delay(1_000); emit(2) }, firstMs = 200, gapMs = 80, pollMs = 10) { got += it }
    }.exceptionOrNull()
    assertTrue(e is StallException)
    assertEquals(listOf(1), got) // what was written before the stall is kept by the caller
  }

  @Test fun theFirstWordGetsLongerThanTheGapsBetweenWords() = runBlocking {
    val got = mutableListOf<Int>()
    // 150 ms of reading before the first word: over the 80 ms gap, under the 300 ms first limit.
    StallGuard.collect(flow { delay(150); emit(1); delay(20); emit(2) }, firstMs = 300, gapMs = 80, pollMs = 10) { got += it }
    assertEquals(listOf(1, 2), got)
  }

  /** While the model thinks nothing reaches the screen, but its reasoning grows: that is progress. */
  @Test fun hiddenThinkingCountsAsProgress() = runBlocking {
    var thought = 0
    val got = mutableListOf<Int>()
    StallGuard.collect(
      flow { repeat(10) { delay(30); thought += 5 }; emit(1) }, // 300 ms of thinking, then the answer
      firstMs = 100, gapMs = 100, progress = { thought }, pollMs = 10,
    ) { got += it }
    assertEquals(listOf(1), got)
  }
}
