package com.offlinegemma.app

/**
 * Which engine modes to try, in which order, given what failed before on this phone.
 *
 * The old rule — "try the mode that worked last time first" — had a trap: once a phone fell to
 * "CPU text-only" it loaded text-only forever and never tried pictures again, even after an update
 * added a mode that could see. Remembering FAILURES instead keeps the best mode first and still skips
 * known-bad ones, so a failing GPU is not re-tried on every launch.
 *
 * A mode that was being loaded when the process died (a low-memory kill cannot be caught) counts as
 * failed, so the next launch does not walk into the same kill — the crash-loop guard.
 *
 * Failures are kept per [scope] (model + app version): a new runtime or a different model gets a
 * fresh chance. The last mode (text-only) is always kept as the floor.
 */
object LoadPlan {
  fun scope(model: String, versionCode: Int) = "$model|$versionCode"

  fun order(modes: List<String>, failed: Set<String>, interrupted: String?, scope: String): List<String> {
    if (modes.isEmpty()) return modes
    val bad = failed.filter { it.startsWith("$scope|") }.map { it.removePrefix("$scope|") }.toSet() +
      listOfNotNull(interrupted?.takeIf { it.startsWith("$scope|") }?.removePrefix("$scope|"))
    val floor = modes.last()
    return modes.filter { it !in bad || it == floor }
  }

  /** The record for a failed [mode], with the old scopes' records dropped so the set cannot grow. */
  fun recordFailure(failed: Set<String>, scope: String, mode: String): Set<String> =
    failed.filter { it.startsWith("$scope|") }.toSet() + "$scope|$mode"
}
