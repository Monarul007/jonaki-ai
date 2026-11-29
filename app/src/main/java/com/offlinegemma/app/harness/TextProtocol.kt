package com.offlinegemma.app.harness

import org.json.JSONObject

/**
 * The text protocol, as a fallback for when the runtime reports no native tool call.
 *
 * Native calls are the primary path and are what the harness is built on. But a small model on a
 * phone occasionally writes a call as text instead — usually right after a tool result, when the
 * chat template has it imitating the shape it just saw. Before this existed, that turn simply had
 * no tools: the model asked for `calculate` in prose, the harness saw an empty call list, and the
 * question went unanswered with the model looking like it refused.
 *
 * The shape is the same `<tool_call>{"name":…,"arguments":{…}}</tool_call>` the old path uses
 * (`Tools.parseCalls`), which is what agent.py taught models to write. This version is generic in
 * two ways the old one cannot be: it accepts **any** tool name the registry offers, and it keeps
 * argument values as their real JSON types (a list stays a list), so a tool that parses `items` as
 * an array sees an array rather than a stringified one.
 *
 * Anything that does not parse is treated as text, never as a call: inventing an argument is worse
 * than answering without the tool.
 */
object TextProtocol {
  const val OPEN = "<tool_call>"
  const val CLOSE = "</tool_call>"

  /** One `<tool_call>…</tool_call>` block. Deliberately simple: an escaped character class and a
   * body that spans newlines via `[\\s\\S]`. A cleverer pattern (`\\{.*?}` with DOT_MATCHES_ALL)
   * compiled on the JVM but threw PatternSyntaxException under Android's ICU engine at
   * class-initialisation time — which fails the whole class, so every turn died with a bare class
   * name as its error. */
  private val BLOCK = Regex(
    Regex.escape(OPEN) + "([\\s\\S]*?)(?:" + Regex.escape(CLOSE) + "|$)",
  )

  /**
   * Calls found in [text], keeping only names in [known]. An empty list means "this is ordinary
   * text", which is the common case and must stay cheap.
   */
  fun calls(text: String, known: Set<String>): List<ToolCall> {
    if (!text.contains(OPEN)) return emptyList()
    return BLOCK.findAll(text).mapNotNull { m ->
      val raw = jsonIn(m.groupValues[1].trim())
      runCatching {
        val o = JSONObject(raw)
        val name = o.optString("name").trim().ifBlank { return@runCatching null }
        // Arguments may be nested under "arguments" or written flat beside "name".
        val argsObj = o.optJSONObject("arguments") ?: o.also { j -> j.remove("name") }
        ToolCall(name, argsOf(argsObj))
      }.getOrNull()
    }.filter { it.name in known }.toList()
  }

  /** The JSON object inside a block body: the braces and everything between them. */
  private fun jsonIn(body: String): String {
    val start = body.indexOf('{')
    val end = body.lastIndexOf('}')
    return if (start >= 0 && end > start) body.substring(start, end + 1) else body
  }

  /** Converts a JSON object's values to Kotlin values, preserving lists and numbers. */
  private fun argsOf(o: JSONObject): Map<String, Any?> = buildMap {
    for (key in o.keys()) {
      put(key, value(o.get(key)))
    }
  }

  private fun value(v: Any?): Any? = when (v) {
    // JSONArray and JSONObject are awkward to carry around, so lists and maps are made plain.
    is org.json.JSONArray -> (0 until v.length()).map { value(v.get(it)) }
    is JSONObject -> v.keys().asSequence().associateWith { value(v.get(it)) }
    // A long that fits an int becomes an int, so toDoubleOrNull()/toInt() reads work as they do
    // for a native call.
    is Long -> if (v in Int.MIN_VALUE..Int.MAX_VALUE) v.toInt() else v
    else -> v
  }

  /** The answer with the call blocks removed, so the user never sees protocol markup. */
  fun strip(text: String): String = if (!text.contains(OPEN)) text else BLOCK.replace(text, "").trim()
}
