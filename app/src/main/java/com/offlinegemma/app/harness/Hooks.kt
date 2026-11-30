package com.offlinegemma.app.harness

import com.offlinegemma.app.MathCheck

/**
 * Claude Code–style hooks: the app's guard rails around an AI-driven loop. A hook never decides what
 * to answer; it checks STRUCTURE (numbers, citations, alphabet, emptiness, tool hygiene) and, when
 * something is wrong, tells the model in one sentence so the model fixes it — the same way Claude
 * Code's Stop / PreToolUse hooks block with a reason. No subject words, no answer wording rules.
 */
interface Hook {
  /** Before a tool runs. A non-null return blocks the call; the text becomes the tool's result. */
  fun preTool(call: ToolCall, ctx: TurnContext): String? = null

  /** After a tool ran: may trim or annotate the result. */
  fun postTool(call: ToolCall, result: ToolResult, ctx: TurnContext): ToolResult = result

  /** Before the answer is final. A non-null return is sent to the model as a fix request. */
  fun onStop(answer: String, ctx: TurnContext): String? = null

  /**
   * Before [onStop]: a purely mechanical repair the app can make itself, without a model round.
   * Only for defects with exactly one fix; anything that needs judgement stays an [onStop] request.
   */
  fun tidy(answer: String, ctx: TurnContext): String = answer
}

/** Shared script detection (one place, instead of five copies across the app). */
object Script {
  private fun bengaliChar(c: Char) = c in 'ঀ'..'৿'
  fun isBengali(text: String) = text.any(::bengaliChar)

  /** Share of letters that are Bengali, ignoring maths markup and [n] citations. */
  fun bengaliShare(text: String): Double {
    val plain = text.replace(Regex("""\$[^$]*\$|\\\(.*?\\\)|\[\d+]"""), " ")
    val letters = plain.filter { it.isLetter() }
    if (letters.isEmpty()) return 1.0
    return letters.count(::bengaliChar).toDouble() / letters.length
  }
}

/** Web tools when the phone is offline or web search is switched off: say so instead of failing. */
class OfflineGuard : Hook {
  override fun preTool(call: ToolCall, ctx: TurnContext): String? {
    if (call.name !in WEB_TOOLS) return null
    return when {
      !ctx.webAllowed -> "Web search is switched off in settings. Answer from the study files or your own knowledge."
      !ctx.online -> "The phone is offline. Answer from the study files or your own knowledge, and say the facts may be out of date."
      else -> null
    }
  }

  companion object { val WEB_TOOLS = setOf("web_search", "web_fetch", "jina_search") }
}

/** The same search twice in one turn only costs time: point the model back at what it already has. */
class DuplicateGuard : Hook {
  override fun preTool(call: ToolCall, ctx: TurnContext): String? {
    if (call.name !in setOf("web_search", "jina_search", "study_search")) return null
    val key = call.name + ":" + call.arg("query").lowercase().replace(Regex("\\s+"), " ")
    return if (!ctx.searched.add(key)) "You already ran this exact search; use the results above, or search different words." else null
  }
}

/** Tool output is trimmed so one big page cannot push the conversation out of the window. */
class ResultBudget(private val maxChars: Int = 2400) : Hook {
  override fun postTool(call: ToolCall, result: ToolResult, ctx: TurnContext): ToolResult =
    if (result.text.length <= maxChars) result else result.copy(text = result.text.take(maxChars) + "\n…(trimmed)")
}

/** Never show an empty bubble. */
class EmptyAnswerHook : Hook {
  override fun onStop(answer: String, ctx: TurnContext): String? =
    if (answer.isBlank()) "Your reply was empty. Answer my question now, in a few clear sentences." else null
}

/** Arithmetic stated in the answer is re-checked by the app (MathCheck); a wrong line is sent back. */
class MathHook : Hook {
  override fun onStop(answer: String, ctx: TurnContext): String? {
    val wrong = runCatching { MathCheck.wrongClaims(answer) }.getOrDefault(emptyList())
    if (wrong.isEmpty()) return null
    return "Some arithmetic in your answer is wrong: " + wrong.take(3).joinToString("; ") {
      "${it.expression} is ${fmt(it.actual)}, not ${fmt(it.stated)}"
    } + ". Fix these lines (use the calculate tool if you need to) and give the corrected answer."
  }

  private fun fmt(v: Double) = if (v == Math.rint(v)) v.toLong().toString() else "%.4f".format(v).trimEnd('0').trimEnd('.')
}

/** Every [n] must be a source the model actually read this turn. */
class CitationHook : Hook {
  override fun onStop(answer: String, ctx: TurnContext): String? {
    val cited = Regex("""\[(\d{1,2})(?:\s*,\s*(\d{1,2}))*]""").findAll(answer)
      .flatMap { m -> m.value.trim('[', ']').split(',').mapNotNull { it.trim().toIntOrNull() } }.toSet()
    val bad = cited.filterNot { ctx.sources.exists(it) }
    if (bad.isEmpty()) return null
    val have = ctx.sources.all.size
    return "Your answer cites " + bad.joinToString { "[$it]" } + ", which " +
      (if (have == 0) "do not exist: you read no web sources, so remove the numbers." else "do not exist: only [1]–[$have] were read. Fix or remove them.")
  }

  /**
   * With no sources read at all, every [n] is invented and the only fix is to drop it — so the app
   * drops it. Asking the model instead once got a correct one-line answer replaced by an apology
   * about links. Code (inline or fenced) is left alone: `arr[1]` is an index, not a citation.
   */
  override fun tidy(answer: String, ctx: TurnContext): String {
    if (ctx.sources.all.isNotEmpty()) return answer
    return answer.split("```").mapIndexed { i, part ->
      if (i % 2 == 1) part // inside a code fence
      else part.split("`").mapIndexed { j, piece -> if (j % 2 == 1) piece else CITE.replace(piece, "") }.joinToString("`")
    }.joinToString("```")
  }

  private companion object {
    /** A citation marker and the space before it; not an index (no letter, digit or ] right before). */
    val CITE = Regex("""\s*(?<![\p{L}\p{N}\]_])\[\d{1,2}(?:\s*,\s*\d{1,2})*]""")
  }
}

/** A Bengali question gets a Bengali answer (names and formulas may stay Latin). */
class LanguageHook : Hook {
  override fun onStop(answer: String, ctx: TurnContext): String? =
    if (ctx.bengali && answer.isNotBlank() && Script.bengaliShare(answer) < 0.5) {
      "The question is in Bengali. Write the whole answer in Bengali (names and formulas may stay as they are)."
    } else null
}

/**
 * After a DuckDuckGo search, ask once whether the answer covers everything asked, and if not, to try
 * jina_search. The model judges what is missing; the hook only knows THAT a web search ran and Jina
 * has not. Seen on the emulator: a reminder inside the results was not enough — the model wrote "not
 * stated in the search results" and stopped. Only with the user's Jina key, once per turn.
 */
class SearchDeeperHook : Hook {
  override fun onStop(answer: String, ctx: TurnContext): String? {
    if (!JinaSearchTool.offered(ctx)) return null
    if (ctx.searched.none { it.startsWith("web_search:") }) return null
    if (!ctx.searched.add(NUDGED)) return null
    return "Check your answer against my question. If any part of what I asked is not answered by the results, " +
      "call jina_search now with different words. If everything is answered, write the same answer again."
  }

  private companion object { const val NUDGED = "hook:search_deeper" }
}

object DefaultHooks {
  fun all(): List<Hook> = listOf(
    OfflineGuard(), DuplicateGuard(), ResultBudget(), EmptyAnswerHook(), MathHook(), CitationHook(), LanguageHook(),
    SearchDeeperHook(),
  )
}
