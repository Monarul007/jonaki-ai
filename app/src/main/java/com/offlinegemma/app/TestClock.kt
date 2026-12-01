package com.offlinegemma.app

/**
 * Time limits stretched for a slow TEST device only. The CPU-only emulator needs 5-10x the phone's
 * time: with the phone's 3-minute first-word limit every photo answer there came back empty. Set from
 * the bench's `slow` field (MainActivity.runEvalCase); a user's app always keeps 1.
 */
object TestClock {
  @Volatile var scale: Long = 1L
}
