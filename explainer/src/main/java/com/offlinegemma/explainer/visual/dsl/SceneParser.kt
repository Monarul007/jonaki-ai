package com.offlinegemma.explainer.visual.dsl

import org.json.JSONArray
import org.json.JSONObject

/** One thing wrong with a scene: where ("components[2].properties.liquid_level"), a code, and words. */
data class Issue(val path: String, val code: Code, val message: String, val severity: Severity = Severity.ERROR) {
  enum class Code {
    PARSE, SCHEMA_VERSION, REQUIRED, TYPE, BOUNDS, TOO_LONG, BAD_ID, DUPLICATE_ID, UNKNOWN_COMPONENT,
    UNKNOWN_PROPERTY, BAD_REFERENCE, TOO_COMPLEX, UNKNOWN_SIMULATION, UNKNOWN_PRESET, BAD_PARAMETER, BAD_INTERACTION, RULE,
  }
  enum class Severity { ERROR, WARNING }
  override fun toString() = "$severity $code at $path: $message"
}

sealed interface ParseResult {
  data class Ok(val spec: SceneSpec, val warnings: List<Issue> = emptyList()) : ParseResult
  data class Failed(val issues: List<Issue>) : ParseResult
}

/**
 * JSON text -> [SceneSpec]. Never throws: anything malformed comes back as [ParseResult.Failed] with the
 * place it went wrong. It checks shape and JSON types only; what the values mean is [SceneValidator]'s job.
 */
object SceneParser {

  fun parse(json: String): ParseResult {
    if (json.length > SceneSchema.MAX_JSON_CHARS) return fail("$", Issue.Code.TOO_COMPLEX, "scene is ${json.length} characters, more than ${SceneSchema.MAX_JSON_CHARS}")
    val root = try { JSONObject(json.trim()) } catch (e: Exception) { return fail("$", Issue.Code.PARSE, "not a JSON object: ${e.message}") }
    val issues = mutableListOf<Issue>()
    fun str(o: JSONObject, key: String, path: String, required: Boolean = true): String? {
      if (!o.has(key) || o.isNull(key)) { if (required) issues += Issue("$path.$key", Issue.Code.REQUIRED, "missing"); return null }
      val v = o.get(key)
      if (v !is String) { issues += Issue("$path.$key", Issue.Code.TYPE, "must be text"); return null }
      return v
    }
    fun arr(o: JSONObject, key: String, path: String): JSONArray? {
      if (!o.has(key) || o.isNull(key)) return null
      return o.get(key) as? JSONArray ?: run { issues += Issue("$path.$key", Issue.Code.TYPE, "must be a list"); null }
    }
    fun obj(a: JSONArray, i: Int, path: String): JSONObject? =
      a.get(i) as? JSONObject ?: run { issues += Issue("$path[$i]", Issue.Code.TYPE, "must be an object"); null }
    fun strings(a: JSONArray?, path: String): List<String> = a?.let { (0 until it.length()).mapNotNull { i ->
      it.get(i) as? String ?: run { issues += Issue("$path[$i]", Issue.Code.TYPE, "must be text"); null }
    } }.orEmpty()

    val version = str(root, "schema_version", "$")
    val id = str(root, "scene_id", "$")
    val title = str(root, "title", "$")
    val domain = str(root, "domain", "$")
    val blueprint = str(root, "blueprint", "$", required = false)
    val anchors = strings(arr(root, "anchors", "$"), "$.anchors")
    val narration = strings(arr(root, "narration", "$"), "$.narration")

    val components = mutableListOf<ComponentSpec>()
    val comps = arr(root, "components", "$")
    if (comps == null) issues += Issue("$.components", Issue.Code.REQUIRED, "a scene needs components")
    comps?.let { a ->
      for (i in 0 until a.length()) {
        val path = "$.components[$i]"
        val o = obj(a, i, "$.components") ?: continue
        val cid = str(o, "id", path) ?: continue
        val type = str(o, "type", path) ?: continue
        val props = linkedMapOf<String, Any>()
        if (o.has("properties") && !o.isNull("properties")) {
          val p = o.get("properties") as? JSONObject
          if (p == null) issues += Issue("$path.properties", Issue.Code.TYPE, "must be an object")
          p?.keys()?.forEach { k ->
            when (val v = p.get(k)) {
              is Number -> props[k] = v.toDouble()
              is String, is Boolean -> props[k] = v
              is JSONArray -> props[k] = strings(v, "$path.properties.$k")
              else -> issues += Issue("$path.properties.$k", Issue.Code.TYPE, "must be a number, text, true/false or a list of text")
            }
          }
        }
        val layout = (o.opt("layout") as? JSONObject)?.let { l ->
          LayoutSpec(l.opt("slot") as? String, (l.opt("order") as? Number)?.toInt() ?: 0)
        } ?: LayoutSpec()
        components += ComponentSpec(cid, type, props, layout)
      }
    }

    val sims = mutableListOf<SimulationSpec>()
    // "simulation" (one) and "simulations" (several) are both accepted.
    val simList = arr(root, "simulations", "$") ?: (root.opt("simulation") as? JSONObject)?.let { JSONArray().put(it) }
    simList?.let { a ->
      for (i in 0 until a.length()) {
        val path = "$.simulations[$i]"
        val o = obj(a, i, "$.simulations") ?: continue
        val type = str(o, "type", path) ?: continue
        val params = linkedMapOf<String, Double>()
        (o.opt("params") as? JSONObject)?.let { p ->
          p.keys().forEach { k ->
            val v = p.get(k)
            if (v is Number) params[k] = v.toDouble() else issues += Issue("$path.params.$k", Issue.Code.TYPE, "must be a number")
          }
        }
        sims += SimulationSpec(
          id = (o.opt("id") as? String) ?: "simulation_${i + 1}",
          type = type,
          preset = o.opt("preset") as? String,
          params = params,
          view = o.opt("view") as? String,
          seed = (o.opt("seed") as? Number)?.toLong() ?: 7L,
        )
      }
    }

    val interactions = mutableListOf<InteractionSpec>()
    arr(root, "interactions", "$")?.let { a ->
      for (i in 0 until a.length()) {
        val o = obj(a, i, "$.interactions") ?: continue
        val c = str(o, "component", "$.interactions[$i]") ?: continue
        val e = str(o, "event", "$.interactions[$i]") ?: continue
        interactions += InteractionSpec(c, e)
      }
    }

    if (issues.any { it.severity == Issue.Severity.ERROR } || version == null || id == null || title == null || domain == null) {
      return ParseResult.Failed(issues.ifEmpty { listOf(Issue("$", Issue.Code.PARSE, "incomplete scene")) })
    }
    return ParseResult.Ok(SceneSpec(version, id, title, domain, anchors, blueprint, components, sims, interactions, narration))
  }

  private fun fail(path: String, code: Issue.Code, msg: String) = ParseResult.Failed(listOf(Issue(path, code, msg)))
}
