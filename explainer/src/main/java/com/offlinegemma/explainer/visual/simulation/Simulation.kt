package com.offlinegemma.explainer.visual.simulation

/**
 * The simulation engine: plain Kotlin, no Android or Compose types, no model. A simulation owns its
 * scientific state; the screen only draws [snapshot]s and sends [SimulationEvent]s. Everything is
 * deterministic for a given seed, so a reset gives back exactly the first state and tests can check it.
 */
interface Simulation {
  val type: String
  val paused: Boolean
  fun initialize(config: SimulationConfig)
  /** Advance by [dt] seconds of lesson time (the caller caps it so a slow frame cannot jump far). */
  fun update(dt: Double)
  fun dispatch(event: SimulationEvent)
  fun snapshot(): SimulationState
  /** The current value of a parameter (for a control to show), or null if there is none. */
  fun param(name: String): Double?
  fun pause()
  fun resume()
  /** Back to the state right after [initialize], same seed, same particles. */
  fun reset()
}

/** What a simulation starts from: its type, an optional preset, parameter values, a seed, a size limit. */
data class SimulationConfig(
  val type: String,
  val preset: String? = null,
  val params: Map<String, Double> = emptyMap(),
  val seed: Long = 7L,
  /** The device profile's particle budget for this simulation. */
  val maxParticles: Int = 100,
)

sealed interface SimulationEvent {
  data object Play : SimulationEvent
  data object Pause : SimulationEvent
  data object Reset : SimulationEvent
  /** A control changed a parameter (checked against the simulation's [ParamSpec]). */
  data class SetParam(val name: String, val value: Double) : SimulationEvent
}

sealed interface SimulationState {
  val time: Double
  val paused: Boolean
}

/** A parameter a control may change, with its allowed range. */
data class ParamSpec(val name: String, val min: Double, val max: Double, val default: Double, val unit: String = "")

class SimulationException(message: String) : Exception(message)

/** The simulation types the app knows. A scene may only name a type registered here. */
class SimulationRegistry {
  private class Entry(val params: List<ParamSpec>, val make: () -> Simulation)
  private val entries = linkedMapOf<String, Entry>()

  fun register(type: String, params: List<ParamSpec>, make: () -> Simulation) {
    require(type.matches(Regex("[a-z_]+"))) { "bad simulation type $type" }
    entries[type] = Entry(params, make)
  }

  fun has(type: String) = type in entries
  fun params(type: String): List<ParamSpec> = entries[type]?.params.orEmpty()
  val types: Set<String> get() = entries.keys

  /** A new simulation, initialized; parameters outside their range are refused, never clamped silently. */
  fun create(config: SimulationConfig): Simulation {
    val e = entries[config.type] ?: throw SimulationException("unknown simulation type '${config.type}'")
    config.params.forEach { (k, v) ->
      val spec = e.params.firstOrNull { it.name == k } ?: throw SimulationException("${config.type}: unknown parameter '$k'")
      if (v.isNaN() || v < spec.min || v > spec.max) throw SimulationException("${config.type}: $k = $v is outside ${spec.min}..${spec.max}")
    }
    return e.make().also { it.initialize(config) }
  }

  companion object {
    fun default() = SimulationRegistry().apply {
      register(DiffusionSimulation.TYPE, DiffusionSimulation.PARAMS) { DiffusionSimulation() }
      register(ElectronShellSimulation.TYPE, ElectronShellSimulation.PARAMS) { ElectronShellSimulation() }
    }
  }
}

/** A named, verified starting point for a simulation ("diffusion.kmno4.hot_water"). */
data class SimulationPreset(val id: String, val type: String, val params: Map<String, Double>, val color: Long, val label: String)

object SimulationPresets {
  private val all = listOf(
    SimulationPreset("diffusion.kmno4.cold_water", DiffusionSimulation.TYPE, mapOf("temperature_k" to 283.15), 0xFF8E24AA, "ঠান্ডা পানিতে KMnO₄"),
    SimulationPreset("diffusion.kmno4.water", DiffusionSimulation.TYPE, mapOf("temperature_k" to 298.15), 0xFF8E24AA, "পানিতে KMnO₄"),
    SimulationPreset("diffusion.kmno4.hot_water", DiffusionSimulation.TYPE, mapOf("temperature_k" to 353.15), 0xFF8E24AA, "গরম পানিতে KMnO₄"),
    SimulationPreset("diffusion.blue_solution", DiffusionSimulation.TYPE, mapOf("temperature_k" to 298.15), 0xFF1E88E5, "পানিতে নীল দ্রবণ"),
    SimulationPreset("atom.bohr", ElectronShellSimulation.TYPE, mapOf("atomic_number" to 11.0), 0xFF3949AB, "বোর মডেলে পরমাণু"),
  ).associateBy { it.id }

  fun get(id: String) = all[id]
  val ids: Set<String> get() = all.keys
}
