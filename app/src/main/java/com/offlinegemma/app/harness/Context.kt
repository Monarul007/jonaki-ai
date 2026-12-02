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
    /** A digest of earlier turns that no longer fit in the window; "" when nothing was cut. */
    digest: String = "",
    /** False when the student switched the study files off: the study_search tool is not offered. */
    studyAllowed: Boolean = true,
    /** Names of the files the student added to the study files themselves. */
    ownFiles: List<String> = emptyList(),
  ): String = buildString {
    append(GemmaEngine.SYSTEM).append("\n\n")
    append("How you work: you can call tools, and you decide when. ")
    if (studyAllowed) {
      append("The study files — the offline knowledge pack (BCS, NTRCA, primary-teacher and ministry ")
      append("exam papers, textbooks) and the student's own added files — are searched for you before ")
      append("every reply; the best passages appear in my message. If one of them states the answer, ")
      append("use it and cite its number. Call study_search only when you need a different query or ")
      append("the passages do not cover the question. ")
      // Without the names the model had no idea the student's files existed: asked about a person in
      // the résumé the student had added, it answered "I do not have information" without searching.
      if (ownFiles.isNotEmpty()) {
        append("The study files include the student's own files: ${ownFiles.take(12).joinToString(", ")}. ")
        append("A question about anything in them must be answered from the passages provided, or searched with study_search. ")
      }
    }
    append(if (online && webAllowed) "Use web_search for current facts (people in office, news, prices, results) and cite results like [1]. " +
             // Seen on the emulator: a who-designed-it question answered from memory, wrongly, with an
             // invented [1]. A small model's recall of names and dates is the weak spot; checking costs seconds.
             "A question asking for a specific name, date, place or number is a fact to check: look it up before " +
             "answering unless you are certain. "
           else "There is no web search right now; say when a fact may be out of date. ")
    append("Write [n] only for a result a tool actually gave you this turn. ")
    append("Use calculate for every piece of arithmetic instead of working it out in your head. ")
    append("Use read_document when the student attached a document. ")
    if (pageText) append("The photo's text was read for you: use read_page for its exact [Line N] lines. ")
    else if (hasPhoto) append("A photo is attached: read the picture itself. If small print, options or a table " +
      "are hard to make out, call read_page to get the page as text. ")
    append("For a request with several parts, write a short plan with todo_write first and tick parts off. ")
    append("When the student tells you a lasting fact about themselves (class, exam, language), save it with memory_update. ")
    // "Writing tasks such as poems" used to stand alone here, and a request to QUOTE a known poem was
    // read as one: the model skipped the web, then said it did not have the text. Writing new and
    // quoting existing are opposite cases — memory cannot reproduce exact lines.
    append("Do not call tools for greetings, opinions, or writing something new (your own poem, a translation). ")
    append("Quoting an existing text — lines of a poem or song, a famous passage or speech — is different: " +
      "the words must be exact, so find the full text and copy it from the result; never fill lines in from memory. " +
      // Seen on the emulator: an exam passage quoting two lines of the poem counted as "found", and the
      // model invented the other eight.
      "A study passage that quotes only a line or two is not the full text" +
      (if (online && webAllowed) "; use web_search for it. " else ". "))
    if (studyAllowed) append("If study_search does not have what was asked" + (if (online && webAllowed) ", use web_search before saying you cannot. " else ", say so. "))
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
    // The start of a long chat, summarised instead of lost. Labelled as earlier context so the model
    // does not treat the digest as the current question.
    if (digest.isNotBlank()) {
      append("\n\nEarlier in this conversation (a digest; newer turns follow as messages):\n")
      append(digest.trim()).append("\n")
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

  /** What fits, and what had to go. [dropped] is oldest-first, which is the order a digest reads in. */
  data class Split(val kept: List<ChatLine>, val dropped: List<ChatLine>)

  /**
   * Chooses the turns that fit in [HISTORY_SHARE] of the window, newest first. Everything older that
   * would have been cut is returned as [dropped] so the caller can summarise it instead of losing it
   * — silently dropping the start of a conversation is how a follow-up like "now update it" stops
   * making sense.
   */
  fun split(lines: List<ChatLine>, windowTokens: Int): Split {
    val budget = (windowTokens * HISTORY_SHARE).toInt()
    val usable = lines.filter { it.done && it.error == null && it.text.isNotBlank() }
    // Walk backwards adding turns until the budget is gone; the index where that happened is the
    // cut point, and everything before it is what gets summarised.
    var firstKept = usable.size
    var used = 0
    for (i in usable.indices.reversed()) {
      val cost = tokens(forModel(usable[i]))
      if (used + cost > budget) break
      used += cost
      firstKept = i
    }
    // A history must start with the user, or the chat template is malformed: step forward past any
    // answer that would be first.
    while (firstKept < usable.size && usable[firstKept].who != Who.USER) firstKept++
    return Split(kept = usable.subList(firstKept, usable.size), dropped = usable.subList(0, firstKept))
  }

  fun history(lines: List<ChatLine>, windowTokens: Int): List<HMessage> = historyOf(split(lines, windowTokens).kept)

  /** Converts already-chosen turns to messages. */
  fun historyOf(lines: List<ChatLine>): List<HMessage> = lines.map {
    HMessage(if (it.who == Who.USER) HMessage.Role.USER else HMessage.Role.MODEL, forModel(it))
  }

  /** One turn as the model should see it: the user's own words, the finished answer, no UI furniture. */
  fun forModel(line: ChatLine): String =
    if (line.who == Who.USER) line.display.ifBlank { line.text }.take(1200)
    else clean(line.text).take(2400)

  /** Drops the follow-up line and picture markers from a stored answer: UI furniture, not content. */
  private fun clean(text: String) = text.lines().filterNot { it.trimStart().startsWith("NEXT:") }
    .joinToString("\n").replace(Regex("""\[FIGURE:[^\]]*]"""), "").trim()
}

/**
 * The digest of turns that were compacted out of the window, cached so the summarising call is not
 * paid on every turn. Keyed on the model, how many turns were dropped, and the first and last of
 * them: if the same prefix is compacted again the answer is reused, and once the conversation moves
 * on the key changes and the digest is rebuilt.
 */
object Digest {
  data class Key(val model: String, val count: Int, val first: String, val last: String)

  private var key: Key? = null
  private var text: String = ""

  fun get(k: Key): String? = if (k == key) text else null

  fun put(k: Key, value: String) { key = k; text = value }

  fun clear() { key = null; text = "" }

  /**
   * The instruction for the summarising sub-agent. It keeps what a follow-up turns on — names,
   * numbers, file or chapter names, decisions and what was asked — and drops small talk. Asking for
   * "a summary" without that list produced paragraphs of prose that cost more tokens than the turns
   * they replaced.
   */
  fun prompt(dropped: List<ChatLine>): String = buildString {
    append("Below is the start of a conversation between me and you. Write a compact digest of it ")
    append("for your own later use. Keep: every name, number, date, formula, book or chapter and ")
    append("the exact question I asked each time, plus any decision we reached. Drop greetings and ")
    append("small talk. Write 3-6 short lines, no preamble.\n\n")
    for (l in dropped.takeLast(12)) {
      append(if (l.who == Who.USER) "Me: " else "You: ")
      append(ContextManager.forModel(l).replace("\n", " ").take(500))
      append("\n")
    }
  }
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
