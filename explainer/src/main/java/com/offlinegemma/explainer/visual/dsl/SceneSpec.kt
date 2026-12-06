package com.offlinegemma.explainer.visual.dsl

/**
 * The Visual Scene DSL: the contract between whoever plans a lesson (a person writing a scene file, or
 * the AI planner) and the native visual engine. A scene is DATA ONLY: approved component types, their
 * properties, references between them, simulations from the registry, and Bengali narration. Nothing in
 * it is ever executed. Formal schema and versioning rules: docs/VISUAL-ENGINE.md.
 */
data class SceneSpec(
  val schemaVersion: String,
  val sceneId: String,
  val title: String,
  val domain: String,
  /** Book topics this scene belongs to, "bookId:section-number", e.g. "nctb-chemistry-9-10:২.৩". */
  val anchors: List<String> = emptyList(),
  /** The lesson blueprint the scene was designed for (see BlueprintLibrary), or null. */
  val blueprint: String? = null,
  val components: List<ComponentSpec>,
  val simulations: List<SimulationSpec> = emptyList(),
  val interactions: List<InteractionSpec> = emptyList(),
  val narration: List<String> = emptyList(),
)

data class ComponentSpec(
  val id: String,
  val type: String,
  /** Values are Double, String, Boolean or List<String>, exactly as parsed. */
  val properties: Map<String, Any> = emptyMap(),
  val layout: LayoutSpec = LayoutSpec(),
)

/** Where a component goes: [slot] "stage" (the picture), "controls" or "notes"; null = the type's default. */
data class LayoutSpec(val slot: String? = null, val order: Int = 0)

/** A simulation from the registry, drawn by component [view]. */
data class SimulationSpec(
  val id: String,
  val type: String,
  val preset: String? = null,
  val params: Map<String, Double> = emptyMap(),
  val view: String? = null,
  val seed: Long = 7L,
)

/** A student action a component allows, e.g. ("temp_hot", "property_changed"). */
data class InteractionSpec(val component: String, val event: String)

object SceneSchema {
  const val VERSION = "1.0"
  const val MAJOR = 1
  const val MINOR = 0
  const val MAX_COMPONENTS = 16
  const val MAX_SIMULATIONS = 4
  const val MAX_NARRATION = 6
  const val MAX_TEXT = 300
  const val MAX_JSON_CHARS = 64_000
  val ID = Regex("[a-z][a-z0-9_]{0,39}")
  val SCENE_ID = Regex("[a-z][a-z0-9_]*(\\.[a-z0-9_]+){0,4}")
  val DOMAINS = setOf("general", "chemistry", "physics", "biology", "mathematics")
  val SLOTS = setOf("stage", "controls", "notes")
  val EVENTS = setOf("play", "pause", "reset", "property_changed", "answer_submitted", "scene_completed", "student_interrupted")
}
