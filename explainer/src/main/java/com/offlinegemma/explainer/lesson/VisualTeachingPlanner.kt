package com.offlinegemma.explainer.lesson

import com.offlinegemma.explainer.visual.runtime.BlueprintLibrary
import com.offlinegemma.explainer.visual.runtime.SceneLibrary
import com.offlinegemma.explainer.visual.simulation.SimulationPresets
import com.offlinegemma.explainer.visual.simulation.SimulationRegistry
import org.json.JSONObject

/**
 * What the planner chose: a lesson blueprint, a bundled scene (or none), and starting values for the
 * scene's simulations ("sim_hot.temperature_k" -> 353.15). [fromModel] is false when the app's own
 * fallback chose; [issues] says why the model's answers were refused.
 */
data class VisualPlan(
  val blueprint: String,
  val sceneId: String?,
  val settings: Map<String, Double> = emptyMap(),
  val fromModel: Boolean = false,
  val tries: Int = 0,
  val issues: List<String> = emptyList(),
)

/**
 * Picks how to teach a question visually. The model is shown an explicit catalogue — the scenes that
 * exist, the blueprints, and the values it may set with their ranges — and must reply with one JSON
 * object. The reply is parsed strictly and checked; anything unknown or out of range is refused and
 * asked again, at most [maxTries] times, then the app's own choice ([fallback]) is used. The planner
 * never computes simulation state and never names a component or scene that is not in the catalogue.
 */
class VisualTeachingPlanner(
  private val model: LessonModel,
  private val scenes: SceneLibrary,
  private val blueprints: BlueprintLibrary,
  private val sims: SimulationRegistry = SimulationRegistry.default(),
  private val maxTries: Int = 2,
  private val maxOutput: Int = 120,
  private val passageChars: Int = 600,
) {

  /** Values a plan may set, "sim_id.param" -> allowed range, for one scene. */
  fun settable(sceneId: String): Map<String, ClosedFloatingPointRange<Double>> {
    val spec = scenes.spec(sceneId) ?: return emptyMap()
    return spec.simulations.flatMap { s -> sims.params(s.type).map { p -> "${s.id}.${p.name}" to (p.min..p.max) } }.toMap()
  }

  fun prompt(question: String, passage: String, note: String = "") = buildString {
    append("Choose how to teach this to a school student with a visual demonstration.\n")
    append("Question or topic: ").append(question).append('\n')
    if (passage.isNotBlank()) append("Textbook passage:\n\"\"\"\n").append(passage.take(passageChars)).append("\n\"\"\"\n")
    append("\nLesson blueprints: ").append(blueprints.ids.joinToString(", ")).append('\n')
    append("Scenes you may use (or none):\n").append(scenes.catalogue()).append('\n')
    append("Values you may set (only if needed):\n")
    scenes.ids.forEach { id -> settable(id).forEach { (k, r) -> append("  ").append(k).append(" in ").append(r.start).append("..").append(r.endInclusive).append('\n') } }
    append("\nReply with ONLY one JSON object and nothing else, like:\n")
    append("{\"blueprint\": \"experiment\", \"scene\": \"<scene id or none>\", \"settings\": {}}\n")
    if (note.isNotBlank()) append("Your last reply was refused: ").append(note).append(" Fix it.\n")
  }

  /** Checks one reply; the plan, or what was wrong with it. */
  fun check(reply: String): Result<VisualPlan> {
    val start = reply.indexOf('{'); val end = reply.lastIndexOf('}')
    if (start < 0 || end <= start) return Result.failure(IllegalArgumentException("no JSON object"))
    val o = try { JSONObject(reply.substring(start, end + 1)) } catch (e: Exception) { return Result.failure(IllegalArgumentException("not valid JSON")) }
    val bp = o.opt("blueprint") as? String ?: return Result.failure(IllegalArgumentException("blueprint missing"))
    if (blueprints[bp] == null) return Result.failure(IllegalArgumentException("unknown blueprint '$bp'"))
    val sc = (o.opt("scene") as? String)?.takeUnless { it.isBlank() || it == "none" || it == "null" }
    if (sc != null && sc !in scenes.ids) return Result.failure(IllegalArgumentException("unknown scene '$sc'"))
    val settings = linkedMapOf<String, Double>()
    (o.opt("settings") as? JSONObject)?.let { s ->
      if (sc == null && s.length() > 0) return Result.failure(IllegalArgumentException("settings without a scene"))
      val allowed = sc?.let { settable(it) }.orEmpty()
      s.keys().forEach { k ->
        val v = (s.opt(k) as? Number)?.toDouble() ?: return Result.failure(IllegalArgumentException("$k must be a number"))
        val r = allowed[k] ?: return Result.failure(IllegalArgumentException("'$k' cannot be set"))
        if (v.isNaN() || v !in r) return Result.failure(IllegalArgumentException("$k = $v is outside ${r.start}..${r.endInclusive}"))
        settings[k] = v
      }
    }
    return Result.success(VisualPlan(bp, sc, settings, fromModel = true))
  }

  suspend fun plan(question: String, passage: String, fallback: VisualPlan): VisualPlan {
    if (!model.isReady) return fallback.copy(issues = listOf("model not ready"))
    val issues = mutableListOf<String>()
    var note = ""
    for (i in 1..maxTries) {
      val reply = runCatching { model.write(prompt(question, passage, note), ROLE, maxOutput) }.getOrDefault("")
      val r = check(reply)
      r.getOrNull()?.let { return it.copy(tries = i, issues = issues) }
      note = r.exceptionOrNull()?.message ?: "invalid"
      issues += "try $i: $note"
    }
    return fallback.copy(tries = maxTries, issues = issues)
  }

  companion object {
    const val ROLE = "You plan visual science lessons. You only choose from the lists you are given and reply with strict JSON."
    /** Presets are verified data, offered here so tests can make sure every scene's preset exists. */
    val presets get() = SimulationPresets.ids
  }
}
