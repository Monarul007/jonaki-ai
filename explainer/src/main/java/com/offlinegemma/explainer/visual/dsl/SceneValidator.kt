package com.offlinegemma.explainer.visual.dsl

import com.offlinegemma.explainer.visual.registry.PropKind
import com.offlinegemma.explainer.visual.registry.VisualComponentRegistry
import com.offlinegemma.explainer.visual.simulation.SimulationPresets
import com.offlinegemma.explainer.visual.simulation.SimulationRegistry

/** Everything wrong with a scene; it may be compiled only when [ok]. */
data class ValidationResult(val issues: List<Issue>) {
  val errors get() = issues.filter { it.severity == Issue.Severity.ERROR }
  val warnings get() = issues.filter { it.severity == Issue.Severity.WARNING }
  val ok get() = errors.isEmpty()
}

/**
 * Checks a parsed scene against the schema, the component registry and the simulation registry:
 * version, ids, component types, property kinds and bounds, references, simulation types, presets and
 * parameter ranges, interactions, and size limits. Bad scientific parameters are errors, never clamped.
 *
 * Versions: a scene with the same major version is read. A newer MINOR version may add optional fields,
 * so an unknown property is then only a warning; for this version or older it is an error.
 */
class SceneValidator(
  private val components: VisualComponentRegistry = VisualComponentRegistry.default(),
  private val simulations: SimulationRegistry = SimulationRegistry.default(),
) {
  fun validate(s: SceneSpec): ValidationResult {
    val out = mutableListOf<Issue>()
    fun err(path: String, code: Issue.Code, msg: String) { out += Issue(path, code, msg) }

    // version
    val parts = s.schemaVersion.split('.')
    val major = parts.getOrNull(0)?.toIntOrNull()
    val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
    if (major == null || parts.size !in 1..3) err("$.schema_version", Issue.Code.SCHEMA_VERSION, "'${s.schemaVersion}' is not a version like 1.0")
    else if (major != SceneSchema.MAJOR) err("$.schema_version", Issue.Code.SCHEMA_VERSION, "version ${s.schemaVersion} is not supported (this app reads ${SceneSchema.MAJOR}.x)")
    val newerMinor = major == SceneSchema.MAJOR && minor > SceneSchema.MINOR

    if (!s.sceneId.matches(SceneSchema.SCENE_ID)) err("$.scene_id", Issue.Code.BAD_ID, "'${s.sceneId}' must look like chemistry.diffusion")
    if (s.title.isBlank()) err("$.title", Issue.Code.REQUIRED, "empty title")
    if (s.title.length > 80) err("$.title", Issue.Code.TOO_LONG, "title longer than 80 characters")
    if (s.domain !in SceneSchema.DOMAINS) err("$.domain", Issue.Code.TYPE, "domain must be one of ${SceneSchema.DOMAINS}")
    if (s.components.isEmpty()) err("$.components", Issue.Code.REQUIRED, "no components")
    if (s.components.size > SceneSchema.MAX_COMPONENTS) err("$.components", Issue.Code.TOO_COMPLEX, "${s.components.size} components, at most ${SceneSchema.MAX_COMPONENTS}")
    if (s.simulations.size > SceneSchema.MAX_SIMULATIONS) err("$.simulations", Issue.Code.TOO_COMPLEX, "${s.simulations.size} simulations, at most ${SceneSchema.MAX_SIMULATIONS}")
    if (s.narration.size > SceneSchema.MAX_NARRATION) err("$.narration", Issue.Code.TOO_COMPLEX, "more than ${SceneSchema.MAX_NARRATION} lines")
    s.narration.forEachIndexed { i, n -> if (n.length > SceneSchema.MAX_TEXT) err("$.narration[$i]", Issue.Code.TOO_LONG, "longer than ${SceneSchema.MAX_TEXT} characters") }

    // ids: components and simulations share one namespace
    val ids = mutableMapOf<String, String>()
    s.components.forEachIndexed { i, c ->
      if (!c.id.matches(SceneSchema.ID)) err("$.components[$i].id", Issue.Code.BAD_ID, "'${c.id}' must be lower-case letters, digits, _")
      if (ids.put(c.id, c.type) != null) err("$.components[$i].id", Issue.Code.DUPLICATE_ID, "'${c.id}' is used twice")
    }
    s.simulations.forEachIndexed { i, sim ->
      if (!sim.id.matches(SceneSchema.ID)) err("$.simulations[$i].id", Issue.Code.BAD_ID, "'${sim.id}' must be lower-case letters, digits, _")
      if (ids.put(sim.id, SIM) != null) err("$.simulations[$i].id", Issue.Code.DUPLICATE_ID, "'${sim.id}' is used twice")
    }

    // components and their properties
    s.components.forEachIndexed { i, c ->
      val path = "$.components[$i]"
      val def = components[c.type]
      if (def == null) { err("$path.type", Issue.Code.UNKNOWN_COMPONENT, "'${c.type}' is not an approved component"); return@forEachIndexed }
      c.layout.slot?.let { if (it !in SceneSchema.SLOTS) err("$path.layout.slot", Issue.Code.TYPE, "slot must be one of ${SceneSchema.SLOTS}") }
      def.properties.filter { it.required && it.name !in c.properties }.forEach { err("$path.properties.${it.name}", Issue.Code.REQUIRED, "missing") }
      c.properties.forEach { (k, v) ->
        val p = def.properties.firstOrNull { it.name == k }
        val pp = "$path.properties.$k"
        if (p == null) {
          val issue = Issue(pp, Issue.Code.UNKNOWN_PROPERTY, "'${c.type}' has no property '$k'",
            if (newerMinor) Issue.Severity.WARNING else Issue.Severity.ERROR)
          out += issue
          return@forEach
        }
        when (p.kind) {
          PropKind.NUMBER -> {
            val d = v as? Double
            if (d == null) err(pp, Issue.Code.TYPE, "must be a number")
            else if (d.isNaN() || d < p.min || d > p.max) err(pp, Issue.Code.BOUNDS, "$d is outside ${p.min}..${p.max}")
          }
          PropKind.TEXT -> {
            val t = v as? String
            if (t == null) err(pp, Issue.Code.TYPE, "must be text")
            else if (t.length > p.maxLength) err(pp, Issue.Code.TOO_LONG, "longer than ${p.maxLength} characters")
            else if (p.required && t.isBlank()) err(pp, Issue.Code.REQUIRED, "empty")
          }
          PropKind.BOOL -> if (v !is Boolean) err(pp, Issue.Code.TYPE, "must be true or false")
          PropKind.ENUM -> if (v !is String || v !in p.options) err(pp, Issue.Code.TYPE, "must be one of ${p.options}")
          PropKind.TEXT_LIST -> if (v !is List<*>) err(pp, Issue.Code.TYPE, "must be a list of text")
          PropKind.REF -> {
            val ref = v as? String
            val to = ref?.let { ids[it] }
            when {
              ref == null -> err(pp, Issue.Code.TYPE, "must be an id")
              to == null -> err(pp, Issue.Code.BAD_REFERENCE, "no component or simulation '$ref'")
              to !in p.refTo -> err(pp, Issue.Code.BAD_REFERENCE, "'$ref' is a $to, expected ${p.refTo.joinToString(" or ")}")
            }
          }
        }
      }
      // "targets" lists (play/reset) must name simulations
      (c.properties["targets"] as? List<*>)?.forEach { t ->
        if (ids[t as? String] != SIM) err("$path.properties.targets", Issue.Code.BAD_REFERENCE, "'$t' is not a simulation")
      }
      def.check(c.properties).forEach { err(path, Issue.Code.RULE, it) }
    }

    // simulations
    s.simulations.forEachIndexed { i, sim ->
      val path = "$.simulations[$i]"
      if (!simulations.has(sim.type)) { err("$path.type", Issue.Code.UNKNOWN_SIMULATION, "'${sim.type}' is not a known simulation"); return@forEachIndexed }
      sim.preset?.let { id ->
        val preset = SimulationPresets.get(id)
        if (preset == null) err("$path.preset", Issue.Code.UNKNOWN_PRESET, "no preset '$id'")
        else if (preset.type != sim.type) err("$path.preset", Issue.Code.UNKNOWN_PRESET, "'$id' is a ${preset.type} preset, not ${sim.type}")
      }
      val specs = simulations.params(sim.type)
      sim.params.forEach { (k, v) ->
        val spec = specs.firstOrNull { it.name == k }
        if (spec == null) err("$path.params.$k", Issue.Code.BAD_PARAMETER, "${sim.type} has no parameter '$k'")
        else if (v.isNaN() || v < spec.min || v > spec.max) err("$path.params.$k", Issue.Code.BAD_PARAMETER, "$v is outside ${spec.min}..${spec.max} ${spec.unit}".trim())
      }
      sim.view?.let { v -> if (v !in ids || ids[v] == SIM) err("$path.view", Issue.Code.BAD_REFERENCE, "no component '$v' to draw it") }
    }

    // sliders: the parameter must exist on the target's type, and the slider's range inside it
    s.components.filter { it.type == "slider" }.forEach { c ->
      val sim = s.simulations.firstOrNull { it.id == c.properties["target"] } ?: return@forEach
      val spec = simulations.params(sim.type).firstOrNull { it.name == c.properties["param"] }
      val path = "$.components[${s.components.indexOf(c)}]"
      if (spec == null) err("$path.properties.param", Issue.Code.BAD_PARAMETER, "${sim.type} has no parameter '${c.properties["param"]}'")
      else {
        val lo = c.properties["min"] as? Double ?: spec.min
        val hi = c.properties["max"] as? Double ?: spec.max
        if (lo < spec.min || hi > spec.max) err(path, Issue.Code.BOUNDS, "slider range $lo..$hi goes outside ${spec.min}..${spec.max}")
      }
    }

    // interactions
    s.interactions.forEachIndexed { i, x ->
      val path = "$.interactions[$i]"
      val type = ids[x.component]
      val def = type?.let { components[it] }
      when {
        x.event !in SceneSchema.EVENTS -> err("$path.event", Issue.Code.BAD_INTERACTION, "unknown event '${x.event}'")
        def == null -> err("$path.component", Issue.Code.BAD_REFERENCE, "no component '${x.component}'")
        x.event !in def.interactions -> err("$path.event", Issue.Code.BAD_INTERACTION, "'${def.type}' does not raise '${x.event}'")
      }
    }
    return ValidationResult(out)
  }

  companion object { const val SIM = "simulation" }
}
