package com.offlinegemma.explainer.visual.registry

/**
 * The approved visual components. A scene may only use a type registered here, with properties of the
 * declared kinds and ranges. Adding a component means registering it here and adding its renderer
 * (visual/rendering/NodeRenderers.kt); the parser, validator and compiler do not change.
 */
enum class PropKind { NUMBER, TEXT, BOOL, ENUM, REF, TEXT_LIST }

/**
 * One property: its kind, whether it is required, numeric bounds, the allowed words of an ENUM,
 * the longest text, and for a REF which component types (or "simulation") it may point at.
 */
data class PropSpec(
  val name: String,
  val kind: PropKind,
  val required: Boolean = false,
  val min: Double = -1e9,
  val max: Double = 1e9,
  val options: Set<String> = emptySet(),
  val maxLength: Int = 300,
  val refTo: Set<String> = emptySet(),
  val default: Any? = null,
)

interface VisualComponent {
  /** The type name a scene uses, e.g. "beaker". */
  val type: String
  /** general, chemistry, physics, biology or mathematics. */
  val domain: String
  /** Which part of the screen it goes to when the scene does not say: stage, controls or notes. */
  val slot: String
  val properties: List<PropSpec>
  /** The scene events a student can raise through it. */
  val interactions: Set<String>
  /** One line for the AI planner's catalogue. */
  val summary: String

  /** Rules beyond single properties (e.g. "min below max"); messages of what is wrong, empty if fine. */
  fun check(props: Map<String, Any>): List<String> = emptyList()
}

/** A component described entirely by data. */
data class SimpleComponent(
  override val type: String,
  override val domain: String,
  override val slot: String,
  override val properties: List<PropSpec>,
  override val interactions: Set<String> = emptySet(),
  override val summary: String = "",
  private val extra: (Map<String, Any>) -> List<String> = { emptyList() },
) : VisualComponent {
  override fun check(props: Map<String, Any>) = extra(props)
}

class VisualComponentRegistry {
  private val byType = linkedMapOf<String, VisualComponent>()

  fun register(c: VisualComponent): VisualComponentRegistry {
    require(c.type.matches(Regex("[a-z_]+"))) { "bad component type ${c.type}" }
    require(c.type !in byType) { "component ${c.type} registered twice" }
    byType[c.type] = c
    return this
  }

  operator fun get(type: String): VisualComponent? = byType[type]
  val types: Set<String> get() = byType.keys

  /** The planner's menu: every type, what it is for, and its properties. */
  fun catalogue(): String = byType.values.joinToString("\n") { c ->
    val props = c.properties.joinToString(", ") { p ->
      p.name + (if (p.required) "*" else "") + ":" + when (p.kind) {
        PropKind.NUMBER -> "${trim(p.min)}..${trim(p.max)}"
        PropKind.ENUM -> p.options.joinToString("|")
        PropKind.REF -> "id of " + p.refTo.joinToString("/")
        else -> p.kind.name.lowercase()
      }
    }
    "${c.type} (${c.domain}): ${c.summary} [$props]"
  }

  private fun trim(d: Double) = if (d == Math.floor(d)) d.toLong().toString() else d.toString()

  companion object {
    private const val SIM = "simulation"
    private val COLORS = setOf("purple", "pink", "blue", "red", "green", "orange")

    fun default(): VisualComponentRegistry = VisualComponentRegistry()
      // ---------- general ----------
      .register(SimpleComponent("text_label", "general", "notes", listOf(
        PropSpec("text", PropKind.TEXT, required = true),
        PropSpec("style", PropKind.ENUM, options = setOf("title", "body", "note"), default = "body"),
      ), summary = "a line of text"))
      .register(SimpleComponent("annotation", "general", "notes", listOf(
        PropSpec("target", PropKind.REF, required = true, refTo = setOf("beaker", "atom", "concentration_meter")),
        PropSpec("text", PropKind.TEXT, required = true, maxLength = 200),
      ), summary = "a note pointing at a stage item"))
      .register(SimpleComponent("highlight", "general", "notes", listOf(
        PropSpec("target", PropKind.REF, required = true, refTo = setOf("beaker", "atom")),
        PropSpec("color", PropKind.ENUM, options = COLORS, default = "orange"),
      ), summary = "draws attention to a stage item"))
      .register(SimpleComponent("play_pause", "general", "controls", listOf(
        PropSpec("targets", PropKind.TEXT_LIST),
      ), setOf("play", "pause"), "starts and stops the simulations"))
      .register(SimpleComponent("reset", "general", "controls", listOf(
        PropSpec("targets", PropKind.TEXT_LIST),
      ), setOf("reset"), "puts the simulations back to the start"))
      .register(SimpleComponent("slider", "general", "controls", listOf(
        PropSpec("target", PropKind.REF, required = true, refTo = setOf(SIM)),
        PropSpec("param", PropKind.TEXT, required = true, maxLength = 40),
        PropSpec("label", PropKind.TEXT, required = true, maxLength = 60),
        PropSpec("min", PropKind.NUMBER),
        PropSpec("max", PropKind.NUMBER),
        PropSpec("display", PropKind.ENUM, options = setOf("plain", "celsius"), default = "plain"),
      ), setOf("property_changed"), "changes one simulation parameter") { p ->
        val lo = p["min"] as? Double; val hi = p["max"] as? Double
        if (lo != null && hi != null && lo >= hi) listOf("min must be below max") else emptyList()
      })
      // ---------- chemistry ----------
      .register(SimpleComponent("beaker", "chemistry", "stage", listOf(
        PropSpec("liquid_level", PropKind.NUMBER, min = 0.1, max = 1.0, default = 0.75),
        PropSpec("label", PropKind.TEXT, maxLength = 60),
        PropSpec("liquid", PropKind.ENUM, options = setOf("water", "none"), default = "water"),
      ), summary = "a glass beaker with liquid"))
      .register(SimpleComponent("solute_particles", "chemistry", "stage", listOf(
        PropSpec("container", PropKind.REF, required = true, refTo = setOf("beaker")),
        PropSpec("substance", PropKind.TEXT, maxLength = 30),
        PropSpec("color", PropKind.ENUM, options = COLORS, default = "purple"),
      ), summary = "dissolved particles drawn inside a beaker"))
      .register(SimpleComponent("concentration_meter", "chemistry", "stage", listOf(
        PropSpec("source", PropKind.REF, required = true, refTo = setOf(SIM)),
        PropSpec("label", PropKind.TEXT, maxLength = 60),
      ), summary = "bars showing how much colour each layer holds"))
      .register(SimpleComponent("atom", "chemistry", "stage", listOf(
        PropSpec("source", PropKind.REF, required = true, refTo = setOf(SIM)),
        PropSpec("show_nucleus", PropKind.BOOL, default = true),
        PropSpec("show_labels", PropKind.BOOL, default = true),
      ), summary = "a Bohr-style atom: nucleus, K L M N shells and electrons"))
      .register(SimpleComponent("element_picker", "chemistry", "controls", listOf(
        PropSpec("target", PropKind.REF, required = true, refTo = setOf(SIM)),
        PropSpec("elements", PropKind.TEXT_LIST, required = true),
      ), setOf("property_changed"), "chips to choose the atom's element") { p ->
        @Suppress("UNCHECKED_CAST")
        val els = p["elements"] as? List<String> ?: emptyList()
        val bad = els.filter { com.offlinegemma.explainer.visual.simulation.ElectronArrangement.bySymbol(it) == null }
        buildList {
          if (els.isEmpty() || els.size > 8) add("elements must list 1 to 8 symbols")
          if (bad.isNotEmpty()) add("unsupported elements: ${bad.joinToString()}")
        }
      })
  }
}
