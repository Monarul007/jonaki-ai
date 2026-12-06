package com.offlinegemma.explainer.visual

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.PowerManager
import com.offlinegemma.explainer.visual.device.DeviceCapabilities
import com.offlinegemma.explainer.visual.device.ProfilePolicy
import com.offlinegemma.explainer.visual.dsl.CompileResult
import com.offlinegemma.explainer.visual.dsl.SceneCompiler
import com.offlinegemma.explainer.visual.registry.VisualComponentRegistry
import com.offlinegemma.explainer.visual.runtime.BlueprintLibrary
import com.offlinegemma.explainer.visual.runtime.ResourceCoordinator
import com.offlinegemma.explainer.visual.runtime.SceneLibrary
import com.offlinegemma.explainer.visual.simulation.SimulationRegistry

/**
 * Reads the device: memory, Android version, CPU cores, OpenGL ES version, heat. It chooses a RENDERING
 * profile and keeps the [ResourceCoordinator] told about memory pressure and heat. It never decides
 * whether the AI model can run; only loading the model decides that.
 */
class DeviceCapabilityManager(context: Context) {
  private val app = context.applicationContext
  private val am = app.getSystemService(ActivityManager::class.java)
  private val pm = app.getSystemService(PowerManager::class.java)

  fun read(): DeviceCapabilities {
    val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    val gl = am.deviceConfigurationInfo.reqGlEsVersion
    val glEs = (gl shr 16) * 10 + (gl and 0xffff)
    val thermal = pm.currentThermalStatus
    val cores = Runtime.getRuntime().availableProcessors()
    val profile = ProfilePolicy.select(mi.totalMem, mi.availMem, mi.lowMemory, cores, glEs, thermal)
    return DeviceCapabilities(mi.totalMem, mi.availMem, mi.lowMemory, Build.VERSION.SDK_INT, cores, glEs, thermal, profile)
  }

  /** Reads the device once and keeps listening for heat and memory pressure. */
  fun start() {
    ResourceCoordinator.baseProfile = read().selectedPerformanceProfile
    pm.addThermalStatusListener(app.mainExecutor) { status ->
      ResourceCoordinator.thermalThrottled = status >= ProfilePolicy.THERMAL_MODERATE
    }
    app.registerComponentCallbacks(object : ComponentCallbacks2 {
      override fun onTrimMemory(level: Int) = ResourceCoordinator.onTrimMemory(level)
      override fun onConfigurationChanged(newConfig: Configuration) = Unit
      @Deprecated("Deprecated in Java") override fun onLowMemory() = ResourceCoordinator.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    })
  }
}

/**
 * The visual engine, put together: the component and simulation registries, the compiler, the bundled
 * scenes (assets/visual/scenes) and blueprints. Independent of the AI model: every scene here works
 * with no model loaded.
 */
class VisualEngine(context: Context) {
  val components = VisualComponentRegistry.default()
  val simulations = SimulationRegistry.default()
  val compiler = SceneCompiler(components, simulations)
  val device = DeviceCapabilityManager(context)
  /** Scene files that could not be read, for the developer lab. */
  val problems = mutableListOf<String>()
  val scenes: SceneLibrary
  val blueprints: BlueprintLibrary

  init {
    val assets = context.applicationContext.assets
    val files = assets.list("visual/scenes").orEmpty().filter { it.endsWith(".json") }
      .associateWith { name -> assets.open("visual/scenes/$name").bufferedReader().use { it.readText() } }
    scenes = SceneLibrary.load(files, problems)
    blueprints = BlueprintLibrary.parse(assets.open("visual/blueprints.json").bufferedReader().use { it.readText() })
    runCatching { device.start() }.onFailure { problems += "device: ${it.message}" }
  }

  /** A bundled scene, compiled for the current profile (or why it could not be). */
  fun compile(sceneId: String, overrides: Map<String, Double> = emptyMap()): CompileResult {
    val spec = scenes.spec(sceneId) ?: return CompileResult.Failed(listOf(com.offlinegemma.explainer.visual.dsl.Issue("$", com.offlinegemma.explainer.visual.dsl.Issue.Code.PARSE, "no scene $sceneId")))
    val tuned = if (overrides.isEmpty()) spec else spec.copy(simulations = spec.simulations.map { s ->
      val mine = overrides.filterKeys { it.startsWith("${s.id}.") }.mapKeys { it.key.removePrefix("${s.id}.") }
      if (mine.isEmpty()) s else s.copy(params = s.params + mine)
    })
    return compiler.compile(tuned, ResourceCoordinator.profile)
  }
}
