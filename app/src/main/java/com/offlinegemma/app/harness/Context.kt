package com.offlinegemma.app.harness

import android.content.Context
import com.offlinegemma.app.ChatLine
import com.offlinegemma.app.GemmaEngine
import com.offlinegemma.app.Who
import java.io.File

/**
 * The system prompt, assembled per turn like Claude Code's: identity, how to work with the tools,
 * the environment (date, online, language, what the phone can see/hear), the mode, and the student's
 * memory. The tool *schemas* are not repeated here: native tool calling declares them to the runtime.
 */
object PromptBuilder {
  enum class Mode { CHAT, VOICE }

  fun build(
    mode: Mode,
    bengali: Boolean,
    online: Boolean,
    webAllowed: Boolean,
    canSee: Boolean,
    memory: List<String>,
    /** True when the phone's text reader supplied the photo's text, so read_page has lines to give. */
    pageText: Boolean = false,
    /** True when a picture is attached and the model must use its own eyes on it. */
    hasPhoto: Boolean = false,
  ): String = buildString {
    append(GemmaEngine.SYSTEM).append("\n\n")
    append("How you work: you can call tools, and you decide when. ")
    append("Use study_search first for exam, textbook and Bangladesh questions. ")
    append(if (online && webAllowed) "Use web_search for current facts (people in office, news, prices, results) and cite results like [1]. "
           else "There is no web search right now; say when a fact may be out of date. ")
    append("Use calculate for every piece of arithmetic instead of working it out in your head. ")
    append("Use read_document when the student attached a document. ")
    if (pageText) append("The photo's text was read for you: use read_page for its exact [Line N] lines. ")
    else if (hasPhoto) append("A photo is attached: read the picture itself. If small print, options or a table " +
      "are hard to make out, call read_page to get the page as text. ")
    append("For a request with several parts, write a short plan with todo_write first and tick parts off. ")
    append("When the student tells you a lasting fact about themselves (class, exam, language), save it with memory_update. ")
    append("Do not call tools for greetings, opinions or writing tasks such as poems or translations. ")
    append("After tool results, answer the question directly. Never write a list of sources or URLs; cite [n] only.\n\n")
    append("Today is ${today()}. ")
    if (canSee) append("You can see attached pictures. ")
    if (bengali) append("Answer in Bengali unless the student writes in English. ")
    if (mode == Mode.VOICE) {
      append("This is a spoken conversation: answer in two or three short sentences, in one language, ")
      append("with no lists, figures, code or links. ")
    }
    if (memory.isNotEmpty()) {
      append("\n\nWhat you know about this student (they told you earlier):\n")
      memory.forEach { append("- ").append(it).append("\n") }
    }
  }
}

/**
 * Keeps each turn inside the phone's memory budget. The history is the user's own words and the
 * finished answers — not the rule blocks, document dumps and evidence the old path replayed on every
 * rebuild — newest first, until [HISTORY_SHARE] of the window is used. That is the main memory saving:
 * a smaller prefill and a smaller KV cache on every turn.
 */
object ContextManager {
  const val HISTORY_SHARE = 0.40

  /** Rough tokens for [text]: ~4 chars/token for Latin script, ~2 for Bengali. */
  fun tokens(text: String): Int {
    if (text.isEmpty()) return 0
    val bn = text.count { it in 'ঀ'..'৿' }.toDouble() / text.length
    return (text.length / (4.0 - 2.0 * bn)).toInt() + 1
  }

  fun history(lines: List<ChatLine>, windowTokens: Int): List<HMessage> {
    val budget = (windowTokens * HISTORY_SHARE).toInt()
    val usable = lines.filter { it.done && it.error == null && it.text.isNotBlank() }
    val picked = ArrayDeque<HMessage>()
    var used = 0
    for (line in usable.asReversed()) {
      val text = if (line.who == Who.USER) line.display.ifBlank { line.text }.take(1200) else clean(line.text).take(2400)
      val cost = tokens(text)
      if (used + cost > budget) break
      used += cost
      picked.addFirst(HMessage(if (line.who == Who.USER) HMessage.Role.USER else HMessage.Role.MODEL, text))
    }
    // A history must start with the user, or the chat template is malformed.
    while (picked.isNotEmpty() && picked.first().role != HMessage.Role.USER) picked.removeFirst()
    return picked.toList()
  }

  /** Drops the follow-up line and picture markers from a stored answer: UI furniture, not content. */
  private fun clean(text: String) = text.lines().filterNot { it.trimStart().startsWith("NEXT:") }
    .joinToString("\n").replace(Regex("""\[FIGURE:[^\]]*]"""), "").trim()
}

/**
 * The student's memory, like Claude Code's CLAUDE.md: a short plain-text file of lasting facts the
 * student told Jonaki, injected into every system prompt. Viewable and clearable in Settings.
 */
object Memory {
  private const val FILE = "memory.md"
  private const val MAX = 20

  private fun file(context: Context) = File(context.filesDir, FILE)

  fun facts(context: Context): List<String> = runCatching {
    file(context).readLines().map { it.removePrefix("- ").trim() }.filter { it.isNotBlank() }
  }.getOrDefault(emptyList())

  fun add(context: Context, new: List<String>) {
    if (new.isEmpty()) return
    val all = (facts(context) + new.map { it.trim() }).distinctBy { it.lowercase() }.takeLast(MAX)
    file(context).writeText(all.joinToString("\n") { "- $it" } + "\n")
  }

  fun remove(context: Context, fact: String) {
    file(context).writeText(facts(context).filterNot { it == fact }.joinToString("\n") { "- $it" } + "\n")
  }

  fun clear(context: Context) { file(context).delete() }
}
