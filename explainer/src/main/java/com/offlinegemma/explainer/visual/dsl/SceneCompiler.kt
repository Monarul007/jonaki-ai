package com.offlinegemma.explainer.visual.dsl

import com.offlinegemma.explainer.visual.device.PerformanceProfile
import com.offlinegemma.explainer.visual.registry.VisualComponentRegistry
import com.offlinegemma.explainer.visual.simulation.SimulationConfig
import com.offlinegemma.explainer.visual.simulation.SimulationRegistry

/** A component ready to draw: its id, type, and properties with defaults filled in. */
data class SceneNode(val id: String, val type: String, val props: Map<String, Any>, val slot: String, val order: Int) {
  fun text(k: String) = props[k] as? String
  fun num(k: String) = props[k] as? Double
  fun bool(k: String) = props[k] as? Boolean
  @Suppress("UNCHECKED_CAST") fun list(k: String) = props[k] as? List<String> ?: emptyList()
}

/** A simulation ready to start, sized for the device, and the node that draws it. */
data class CompiledSimulation(val id: String, val config: SimulationConfig, val view: String?)

/** The scene graph the renderer draws: stage, controls and notes, each in order. */
data class CompiledScene(
  val spec: SceneSpec,
  val stage: List<SceneNode>,
  val controls: List<SceneNode>,
  val notes: List<SceneNode>,
  val simulations: List<CompiledSimulation>,
  val profile: PerformanceProfile,
) {
  val nodes get() = stage + controls + notes
  fun node(id: String) = nodes.firstOrNull { it.id == id }
  /** Simulations whose views (particles, atom, meter) point at [nodeId], directly or through a beaker. */
  fun simulationsFor(nodeId: String): List<CompiledSimulation> = simulations.filter { s ->
    s.view == nodeId || s.view?.let { node(it)?.text("container") } == nodeId
  }
}

sealed interface CompileResult {
  data class Ok(val scene: CompiledScene, val warnings: List<Issue>, val millis: Double) : CompileResult
  data class Failed(val issues: List<Issue>) : CompileResult
}

/**
 * JSON -> parse -> validate -> resolve -> [CompiledScene]. Never throws; a scene with any error is
 * refused as a whole (never drawn half-checked).
 */
class SceneCompiler(
  private val components: VisualComponentRegistry = VisualComponentRegistry.default(),
  private val simulations: SimulationRegistry = SimulationRegistry.default(),
) {
  private val validator = SceneValidator(components, simulations)

  fun compile(json: String, profile: PerformanceProfile): CompileResult {
    val t0 = System.nanoTime()
    return when (val p = SceneParser.parse(json)) {
      is ParseResult.Failed -> CompileResult.Failed(p.issues)
      is ParseResult.Ok -> compile(p.spec, profile, t0)
    }
  }

  fun compile(spec: SceneSpec, profile: PerformanceProfile, t0: Long = System.nanoTime()): CompileResult = try {
    val v = validator.validate(spec)
    if (!v.ok) CompileResult.Failed(v.issues)
    else {
      val nodes = spec.components.map { c ->
        val def = components[c.type]!!
        val props = LinkedHashMap<String, Any>()
        def.properties.forEach { p -> p.default?.let { props[p.name] = it } }
        // only known properties survive; a newer scene's extras were warnings and are dropped here
        c.properties.filterKeys { k -> def.properties.any { it.name == k } }.forEach { (k, v2) -> props[k] = v2 }
        SceneNode(c.id, c.type, props, c.layout.slot ?: def.slot, c.layout.order)
      }
      fun slot(name: String) = nodes.withIndex().filter { it.value.slot == name }
        .sortedWith(compareBy({ it.value.order }, { it.index })).map { it.value }
      val sims = spec.simulations.map { s ->
        CompiledSimulation(s.id, SimulationConfig(s.type, s.preset, s.params, s.seed, profile.particles), s.view)
      }
      CompileResult.Ok(CompiledScene(spec, slot("stage"), slot("controls"), slot("notes"), sims, profile), v.warnings, (System.nanoTime() - t0) / 1e6)
    }
  } catch (e: Exception) {
    CompileResult.Failed(listOf(Issue("$", Issue.Code.PARSE, "could not compile: ${e.message}")))
  }
}
