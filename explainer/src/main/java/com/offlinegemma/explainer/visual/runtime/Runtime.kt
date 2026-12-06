package com.offlinegemma.explainer.visual.runtime

import com.offlinegemma.explainer.visual.device.PerformanceProfile
import com.offlinegemma.explainer.visual.dsl.CompiledScene
import com.offlinegemma.explainer.visual.dsl.ParseResult
import com.offlinegemma.explainer.visual.dsl.SceneParser
import com.offlinegemma.explainer.visual.dsl.SceneSpec
import com.offlinegemma.explainer.visual.simulation.Simulation
import com.offlinegemma.explainer.visual.simulation.SimulationEvent
import com.offlinegemma.explainer.visual.simulation.SimulationException
import com.offlinegemma.explainer.visual.simulation.SimulationRegistry
import com.offlinegemma.explainer.visual.simulation.SimulationState
import org.json.JSONObject

// ---------------------------------------------------------------- events

/** What a student did in a scene, for the scene itself and for the teaching orchestrator. */
sealed interface SceneEvent {
  data object Play : SceneEvent
  data object Pause : SceneEvent
  data object Reset : SceneEvent
  data class PropertyChanged(val component: String, val property: String, val value: Double) : SceneEvent
  data class AnswerSubmitted(val question: String, val answer: String, val correct: Boolean) : SceneEvent
  data class SceneCompleted(val sceneId: String) : SceneEvent
  data class StudentInterrupted(val question: String) : SceneEvent
}

/** The learning record of one lesson: every event, and what it says about the student's progress. */
class LearningProgress {
  private val log = mutableListOf<Pair<String, SceneEvent>>()
  val events: List<Pair<String, SceneEvent>> get() = log.toList()
  val completedScenes = linkedSetOf<String>()
  var interruptions = 0; private set
  var answered = 0; private set
  var correct = 0; private set

  @Synchronized fun record(sceneId: String, e: SceneEvent) {
    log += sceneId to e
    when (e) {
      is SceneEvent.SceneCompleted -> completedScenes += e.sceneId
      is SceneEvent.StudentInterrupted -> interruptions++
      is SceneEvent.AnswerSubmitted -> { answered++; if (e.correct) correct++ }
      else -> Unit
    }
  }
}

// ---------------------------------------------------------------- blueprints

data class BlueprintStep(val id: String, val title: String)
data class Blueprint(val id: String, val title: String, val steps: List<BlueprintStep>)

/** The lesson shapes (assets/visual/blueprints.json, versioned). A scene or the planner names one by id. */
class BlueprintLibrary(val version: Int, private val all: Map<String, Blueprint>) {
  operator fun get(id: String?) = id?.let { all[it] }
  val ids: Set<String> get() = all.keys

  companion object {
    const val SUPPORTED_VERSION = 1

    fun parse(json: String): BlueprintLibrary {
      val root = JSONObject(json)
      val version = root.getInt("version")
      require(version == SUPPORTED_VERSION) { "blueprints version $version is not supported" }
      val arr = root.getJSONArray("blueprints")
      val map = (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        val steps = o.getJSONArray("steps").let { s -> (0 until s.length()).map { k -> s.getJSONObject(k).let { BlueprintStep(it.getString("id"), it.getString("title")) } } }
        require(steps.isNotEmpty()) { "blueprint ${o.getString("id")} has no steps" }
        Blueprint(o.getString("id"), o.getString("title"), steps)
      }.associateBy { it.id }
      return BlueprintLibrary(version, map)
    }
  }
}

// ---------------------------------------------------------------- scene library

/** The bundled scenes (assets/visual/scenes), with the book topics each belongs to. */
class SceneLibrary(private val scenes: Map<String, Pair<SceneSpec, String>>) {
  val ids: Set<String> get() = scenes.keys
  fun json(id: String) = scenes[id]?.second
  fun spec(id: String) = scenes[id]?.first

  /**
   * Scenes for a book topic. The topic's own section number ("২.৩" in "২.৩ ব্যাপন") matches an anchor
   * that is the same section, inside it, or the section it sits in.
   */
  fun forTopic(bookId: String, topicTitle: String): List<String> {
    val num = Regex("^\\s*([০-৯0-9]+(?:\\.[০-৯0-9]+)*)\\s").find(topicTitle)?.groupValues?.get(1) ?: return emptyList()
    return scenes.filter { (_, v) ->
      v.first.anchors.any { a ->
        val (b, sec) = a.split(':', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        b == bookId && (sec == num || sec.startsWith("$num.") || num.startsWith("$sec."))
      }
    }.keys.toList()
  }

  /** One line per scene for the planner: id, title, what can be set. */
  fun catalogue(): String = scenes.values.joinToString("\n") { (s, _) ->
    "${s.sceneId}: ${s.title}" + s.simulations.joinToString("") { sim -> " [${sim.id}: ${sim.type}]" }
  }

  companion object {
    /** Bad files are left out and reported, never thrown: one broken scene must not hide the others. */
    fun load(files: Map<String, String>, problems: MutableList<String> = mutableListOf()): SceneLibrary {
      val ok = linkedMapOf<String, Pair<SceneSpec, String>>()
      files.forEach { (name, json) ->
        when (val p = SceneParser.parse(json)) {
          is ParseResult.Ok -> ok[p.spec.sceneId] = p.spec to json
          is ParseResult.Failed -> problems += "$name: ${p.issues.joinToString("; ")}"
        }
      }
      return SceneLibrary(ok)
    }
  }
}

// ---------------------------------------------------------------- resources

/**
 * Coordinates the AI and the visuals on one phone. It holds the current rendering profile (lowered under
 * memory pressure or heat), how many simulations may run at once, and whether the model is busy — on a
 * LITE phone the simulations wait while the model writes, so the two never compete for memory.
 * The model itself is never loaded or unloaded here: the app keeps it (see AGENTS.md, "one conversation").
 */
object ResourceCoordinator {
  @Volatile var baseProfile: PerformanceProfile = PerformanceProfile.STANDARD
  @Volatile var memoryPressure = false
  @Volatile var thermalThrottled = false
  @Volatile var modelBusy = false
  @Volatile var inForeground = true

  val profile: PerformanceProfile
    get() {
      var p = baseProfile
      if (memoryPressure) p = PerformanceProfile.LITE
      if (thermalThrottled) p = p.lower()
      return p
    }

  /** Whether simulations may advance now. */
  val mayRun: Boolean get() = inForeground && !(modelBusy && profile == PerformanceProfile.LITE)

  fun onTrimMemory(level: Int) { if (level >= TRIM_RUNNING_LOW) memoryPressure = true }
  fun onMemoryRecovered() { memoryPressure = false }

  /** ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW; kept here so the rule is testable off Android. */
  const val TRIM_RUNNING_LOW = 10
}

// ---------------------------------------------------------------- session

/**
 * One scene being played: its simulations (created through the registry), the events the student raises,
 * and the blueprint step it has reached. No Compose here; the renderer reads [snapshot] and calls [tick].
 */
class SceneSession(
  val scene: CompiledScene,
  registry: SimulationRegistry,
  private val onEvent: (SceneEvent) -> Unit = {},
) {
  val sims: Map<String, Simulation> = scene.simulations.associate { it.id to registry.create(it.config) }
  private var completed = false
  /** Steps of the scene's blueprint reached so far (0 = the first). */
  var step = 0; private set
  var interactions = 0; private set
  var playing = false; private set
  /** The last lesson interruption this scene has already paused for. */
  var handledInterrupts = 0

  fun snapshot(id: String): SimulationState? = sims[id]?.snapshot()

  /** Simulations that may move now: the profile allows only so many at once, in scene order. */
  private fun active(): List<Simulation> = sims.values.take(scene.profile.maxActiveSimulations.coerceAtLeast(1))
  val waiting: Int get() = (sims.size - scene.profile.maxActiveSimulations).coerceAtLeast(0)

  fun tick(dt: Double) {
    if (!ResourceCoordinator.mayRun) return
    active().forEach { it.update(dt) }
    if (playing && step < 2 && sims.values.any { it.snapshot().time > 4.0 }) step = 2
    if (!completed && isFinished()) {
      completed = true
      step = 3
      onEvent(SceneEvent.SceneCompleted(scene.spec.sceneId))
    }
  }

  private fun isFinished(): Boolean = sims.values.any { s ->
    val st = s.snapshot()
    (st as? com.offlinegemma.explainer.visual.simulation.DiffusionState)?.let { it.mixing >= 0.85 } ?: (st.time > 12.0 && interactions >= 2)
  }

  fun dispatch(e: SceneEvent, targets: List<String> = sims.keys.toList()) {
    try {
      when (e) {
        SceneEvent.Play -> { targets.forEach { sims[it]?.dispatch(SimulationEvent.Play) }; playing = true; step = maxOf(step, 1) }
        SceneEvent.Pause -> { targets.forEach { sims[it]?.dispatch(SimulationEvent.Pause) }; playing = false }
        SceneEvent.Reset -> { targets.forEach { sims[it]?.dispatch(SimulationEvent.Reset) }; playing = false; completed = false; step = 0 }
        is SceneEvent.PropertyChanged -> {
          val c = scene.node(e.component) ?: return
          val sim = c.text("target") ?: return
          sims[sim]?.dispatch(SimulationEvent.SetParam(e.property, e.value))
          interactions++
          step = maxOf(step, 1)
        }
        is SceneEvent.StudentInterrupted -> { sims.values.forEach { it.pause() }; playing = false }
        else -> Unit
      }
      onEvent(e)
    } catch (x: SimulationException) {
      // A control never sends an out-of-range value; if one does, the scene keeps running unchanged.
      android.util.Log.w("SceneSession", "refused ${e}: ${x.message}")
    }
  }
}
