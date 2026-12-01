package com.offlinegemma.app

/**
 * Which engine modes to try, in which order, given what failed before on this phone.
 *
 * The old rule — "try the mode that worked last time first" — had a trap: once a phone fell to
 * "CPU text-only" it loaded text-only forever and never tried pictures again, even after an update
 * added a mode that could see. Remembering FAILURES instead keeps the best mode first and still skips
 * known-bad ones, so a failing GPU is not re-tried on every launch.
 *
 * A mode that was being loaded when the process died (a low-memory kill cannot be caught) is a
 * SUSPECT, not a failure: an app update, a swipe from recents or "adb install" also end the process
 * mid-load. Measured on the Xiaomi: one install during the GPU load put the phone on the CPU for the
 * whole version, every answer slower, with nothing on screen to say why. So the first interrupted
 * load is retried; dying in the same mode a second time makes it failed — the crash-loop guard,
 * at the cost of one extra crash on a phone that really cannot load it. A clean load clears it.
 *
 * Failures are kept per [scope] (model + app version): a new runtime or a different model gets a
 * fresh chance. The last mode (text-only) is always kept as the floor.
 */
object LoadPlan {
  private const val SUSPECT = "?"

  fun scope(model: String, versionCode: Int) = "$model|$versionCode"

  fun order(modes: List<String>, failed: Set<String>, scope: String): List<String> {
    if (modes.isEmpty()) return modes
    val bad = failed.filter { it.startsWith("$scope|") && !it.endsWith(SUSPECT) }
      .map { it.removePrefix("$scope|") }.toSet()
    val floor = modes.last()
    return modes.filter { it !in bad || it == floor }
  }

  /** The record for a failed [mode], with the old scopes' records dropped so the set cannot grow. */
  fun recordFailure(failed: Set<String>, scope: String, mode: String): Set<String> =
    failed.filter { it.startsWith("$scope|") && it != "$scope|$mode$SUSPECT" }.toSet() + "$scope|$mode"

  /** The app died while loading [mode]: a suspect the first time, a failure the second time. */
  fun recordInterrupted(failed: Set<String>, scope: String, mode: String): Set<String> =
    if ("$scope|$mode$SUSPECT" in failed) recordFailure(failed, scope, mode)
    else failed.filter { it.startsWith("$scope|") }.toSet() + "$scope|$mode$SUSPECT"

  /** [mode] loaded cleanly: whatever interrupted it before was not the mode's fault. */
  fun recordLoaded(failed: Set<String>, scope: String, mode: String): Set<String> =
    failed - "$scope|$mode$SUSPECT"
}
