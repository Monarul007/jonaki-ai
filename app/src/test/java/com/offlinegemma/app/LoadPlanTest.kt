package com.offlinegemma.app

import org.junit.Assert.assertEquals
import org.junit.Test

class LoadPlanTest {
  private val tight = listOf("GPU + image", "CPU + image", "CPU text-only")
  private val scope = LoadPlan.scope("E2B", 27)

  @Test fun aFreshPhoneTriesTheBestModeFirst() {
    assertEquals(tight, LoadPlan.order(tight, emptySet(), scope))
  }

  /** The emulator's case: no GPU, so after one failed launch it goes straight to CPU + image. */
  @Test fun aFailedGpuIsSkippedButPicturesAreStillTried() {
    val failed = LoadPlan.recordFailure(emptySet(), scope, "GPU + image")
    assertEquals(listOf("CPU + image", "CPU text-only"), LoadPlan.order(tight, failed, scope))
  }

  /** The Xiaomi's case: one install during the GPU load must not put the phone on the CPU for good. */
  @Test fun oneInterruptedLoadIsTriedAgain() {
    val once = LoadPlan.recordInterrupted(emptySet(), scope, "GPU + image")
    assertEquals(tight, LoadPlan.order(tight, once, scope))
  }

  /** A low-memory kill mid-load cannot be caught; dying twice in the same mode skips it. */
  @Test fun aModeThatKillsTheAppTwiceIsSkipped() {
    val once = LoadPlan.recordInterrupted(emptySet(), scope, "CPU + image")
    val twice = LoadPlan.recordInterrupted(once, scope, "CPU + image")
    assertEquals(listOf("GPU + image", "CPU text-only"), LoadPlan.order(tight, twice, scope))
  }

  @Test fun aCleanLoadClearsTheSuspicion() {
    val once = LoadPlan.recordInterrupted(emptySet(), scope, "GPU + image")
    val loaded = LoadPlan.recordLoaded(once, scope, "GPU + image")
    assertEquals(emptySet<String>(), loaded)
    // …so a later single interruption is again only a suspect.
    assertEquals(tight, LoadPlan.order(tight, LoadPlan.recordInterrupted(loaded, scope, "GPU + image"), scope))
  }

  @Test fun textOnlyIsAlwaysLeftAsTheFloor() {
    val failed = tight.fold(emptySet<String>()) { s, m -> LoadPlan.recordFailure(s, scope, m) }
    assertEquals(listOf("CPU text-only"), LoadPlan.order(tight, failed, scope))
  }

  @Test fun anAppUpdateOrAnotherModelGetsAFreshChance() {
    val failed = LoadPlan.recordFailure(emptySet(), scope, "GPU + image")
    assertEquals(tight, LoadPlan.order(tight, failed, LoadPlan.scope("E2B", 28)))
    assertEquals(tight, LoadPlan.order(tight, failed, LoadPlan.scope("E4B", 27)))
    // …and the old version's records are dropped when a new one is written.
    assertEquals(setOf("${LoadPlan.scope("E2B", 28)}|CPU + image"),
      LoadPlan.recordFailure(failed, LoadPlan.scope("E2B", 28), "CPU + image"))
  }
}
