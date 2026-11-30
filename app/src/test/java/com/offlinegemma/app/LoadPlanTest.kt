package com.offlinegemma.app

import org.junit.Assert.assertEquals
import org.junit.Test

class LoadPlanTest {
  private val tight = listOf("GPU + image", "CPU + image", "CPU text-only")
  private val scope = LoadPlan.scope("E2B", 27)

  @Test fun aFreshPhoneTriesTheBestModeFirst() {
    assertEquals(tight, LoadPlan.order(tight, emptySet(), null, scope))
  }

  /** The emulator's case: no GPU, so after one failed launch it goes straight to CPU + image. */
  @Test fun aFailedGpuIsSkippedButPicturesAreStillTried() {
    val failed = LoadPlan.recordFailure(emptySet(), scope, "GPU + image")
    assertEquals(listOf("CPU + image", "CPU text-only"), LoadPlan.order(tight, failed, null, scope))
  }

  /** A low-memory kill mid-load cannot be caught; the next launch must not walk into it again. */
  @Test fun aModeThatWasLoadingWhenTheAppDiedIsSkipped() {
    assertEquals(listOf("GPU + image", "CPU text-only"), LoadPlan.order(tight, emptySet(), "$scope|CPU + image", scope))
  }

  @Test fun textOnlyIsAlwaysLeftAsTheFloor() {
    val failed = tight.fold(emptySet<String>()) { s, m -> LoadPlan.recordFailure(s, scope, m) }
    assertEquals(listOf("CPU text-only"), LoadPlan.order(tight, failed, null, scope))
  }

  @Test fun anAppUpdateOrAnotherModelGetsAFreshChance() {
    val failed = LoadPlan.recordFailure(emptySet(), scope, "GPU + image")
    assertEquals(tight, LoadPlan.order(tight, failed, null, LoadPlan.scope("E2B", 28)))
    assertEquals(tight, LoadPlan.order(tight, failed, "$scope|CPU + image", LoadPlan.scope("E4B", 27)))
    // …and the old version's records are dropped when a new one is written.
    assertEquals(setOf("${LoadPlan.scope("E2B", 28)}|CPU + image"),
      LoadPlan.recordFailure(failed, LoadPlan.scope("E2B", 28), "CPU + image"))
  }
}
