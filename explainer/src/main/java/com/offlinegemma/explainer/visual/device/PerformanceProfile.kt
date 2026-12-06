package com.offlinegemma.explainer.visual.device

/**
 * How much the visual engine may draw on this phone. These are rendering budgets, NOT a verdict on
 * whether the AI model runs: that is decided only by the model actually loading (LessonModel.isReady).
 */
enum class PerformanceProfile(
  /** Particles per simulation. */
  val particles: Int,
  val fps: Int,
  /** Simulations allowed to run at the same time; the others wait, paused. */
  val maxActiveSimulations: Int,
  /** Soft glow and trails. */
  val effects: Boolean,
) {
  LITE(30, 30, 1, false),
  STANDARD(100, 60, 2, false),
  ENHANCED(250, 60, 4, true);

  fun lower(): PerformanceProfile = entries[(ordinal - 1).coerceAtLeast(0)]
}

/** What the device reported (see DeviceCapabilityManager); plain values so the choice can be tested. */
data class DeviceCapabilities(
  val totalRamBytes: Long,
  val availableMemoryBytes: Long,
  val lowMemory: Boolean,
  val androidVersion: Int,
  val cpuCores: Int,
  /** OpenGL ES version as major*10+minor, e.g. 32 for 3.2. */
  val glEsVersion: Int,
  /** PowerManager thermal status: 0 none … 6 shutdown. */
  val thermalStatus: Int,
  val selectedPerformanceProfile: PerformanceProfile,
)

object ProfilePolicy {
  private const val GB = 1L shl 30

  /**
   * The rendering profile for these numbers. Heat and memory pressure push it down, whatever the phone's
   * size; a large, cool, idle phone gets the detailed one.
   */
  fun select(totalRam: Long, availRam: Long, lowMemory: Boolean, cores: Int, glEs: Int, thermal: Int): PerformanceProfile = when {
    thermal >= THERMAL_SEVERE || lowMemory || availRam < GB / 2 -> PerformanceProfile.LITE
    thermal >= THERMAL_MODERATE -> if (totalRam >= 3L * GB + GB / 2) PerformanceProfile.STANDARD else PerformanceProfile.LITE
    totalRam >= 7L * GB && availRam >= 2L * GB && cores >= 8 && glEs >= 32 -> PerformanceProfile.ENHANCED
    totalRam >= 3L * GB + GB / 2 && availRam >= GB -> PerformanceProfile.STANDARD
    else -> PerformanceProfile.LITE
  }

  const val THERMAL_MODERATE = 2
  const val THERMAL_SEVERE = 3
}
