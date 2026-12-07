package com.offlinegemma.app

/**
 * Mechanical repairs to a finished answer. Two defects repeat in the app's own recorded answers
 * (`evals/results`): the model appends the source list the prompt told it not to write, and it
 * stops mid-sentence when the output ceiling is reached without saying so.
 *
 * Structure only — labels, punctuation and URLs. No subject words, and nothing is rewritten.
 */
internal object AnswerTidy {

  /** A web address, or a bare host the model wrote without a scheme. */
  private val URL = Regex("""https?://|www\.""", RegexOption.IGNORE_CASE)

  /** A line that is nothing but a markdown link: `[Title](https://…)`. */
  private val LINK_ONLY = Regex("""^\s*\[[^]]*]\([^)]*\)\s*$""")

  /** A footer that starts with its label: `Source: …`, `**সূত্র:** …`, `- References:`. */
  private val SOURCE_LABEL = Regex(
    """^\s*(?:[-*•]\s*|\d+[.)]\s*)?\**\s*(?:sources?|references?|further reading|read more|""" +
      """উৎস|সূত্র|তথ্যসূত্র|আরও তথ্য|রেফারেন্স|আরও জানতে)\s*[:：]""",
    RegexOption.IGNORE_CASE,
  )

  /** A footer that is only its label: `Sources`, `**তথ্যসূত্র**`. */
  private val SOURCE_HEADING = Regex(
    """^\s*\**\s*(?:sources?|references?|further reading|read more|""" +
      """উৎস|সূত্র|তথ্যসূত্র|আরও তথ্য|রেফারেন্স|আরও জানতে)\s*\**\s*$""",
    RegexOption.IGNORE_CASE,
  )

  /** The user asked for the address, so a trailing address is the answer, not junk. */
  private val ASKS_FOR_LINK = Regex(
    """\b(?:link|links|url|website|web site|site|address)\b|লিংক|লিঙ্ক|ঠিকানা|ওয়েবসাইট|ওয়েব\s*সাইট|সাইট""",
    RegexOption.IGNORE_CASE,
  )

  fun asksForLink(question: String): Boolean = ASKS_FOR_LINK.containsMatchIn(question)

  /**
   * [text] with a trailing source/footer block removed. Walks up from the end while the line is a
   * blank, a source label, a URL or a bare markdown link, and stops at the answer's last real line.
   * Never returns an empty answer: text that is only a footer is returned untouched.
   */
  fun stripTrailingSources(text: String, question: String): String {
    if (text.isBlank()) return text
    if ("```" in text) return text // a demo or code block: a URL inside it is content
    if (asksForLink(question)) return text
    val lines = text.lines()
    var end = lines.size
    while (end > 0) {
      val line = lines[end - 1].trim()
      if (line.isEmpty() || isFooter(line)) end-- else break
    }
    if (end == lines.size) return text
    val kept = lines.subList(0, end).joinToString("\n").trimEnd()
    return kept.ifBlank { text }
  }

  private fun isFooter(line: String): Boolean =
    SOURCE_LABEL.containsMatchIn(line) || SOURCE_HEADING.matches(line) ||
      URL.containsMatchIn(line) || LINK_ONLY.matches(line)

  /**
   * True when a prose answer stops without any closing mark.
   *
   * Conservative on purpose: a short answer ("২৫", "হ্যাঁ"), a labelled stop, a code block, a
   * finished formula and the tutor's `NEXT:` line are all complete by design. Only a final prose
   * line longer than a phrase, with no closing punctuation at all, counts as cut short.
   */
  fun looksCutShort(text: String): Boolean {
    val t = text.trimEnd()
    if (t.length < 120 || "```" in t) return false
    if (t.contains(ChatController.STOPPED_EN) || t.contains(ChatController.STOPPED_BN)) return false
    val last = t.lineSequence().lastOrNull { it.isNotBlank() }?.trim().orEmpty()
    if (last.length < 40 || last.startsWith("NEXT:")) return false
    // An exam answer that states its key ("উত্তর: ১৯১৩ সালে") is finished without a full stop.
    if (ANSWER_LABEL.containsMatchIn(last)) return false
    // A trailing web address is a finished line: the user asked for a link, so tidy kept it.
    if (URL_AT_END.containsMatchIn(t)) return false
    if (t.endsWith("$$")) return false // a displayed formula is a finished unit
    return t.last() !in CLOSING
  }

  /** A web address at the very end of the text. */
  private val URL_AT_END = Regex("""(?:https?://|www\.)\S*$""", RegexOption.IGNORE_CASE)

  /** A line that IS the answer key, not an unfinished sentence. */
  private val ANSWER_LABEL = Regex("""^\s*\**\s*(?:answer|ans|উত্তর)\s*\**\s*[:：]""", RegexOption.IGNORE_CASE)

  /** Marks that a sentence has finished. A trailing comma or dash is deliberately absent. */
  private const val CLOSING = ".।?!…:;\"'”’)]}*_`>—–。！？；"

  /** What the model is asked when its answer stopped mid-sentence. */
  const val CONTINUE_RULE =
    "Continue writing your answer from exactly where it stopped. Do not repeat anything you " +
      "already wrote, do not start over, and do not comment on this request. If the answer is " +
      "already complete, reply with only: DONE"

  /** A reply to [CONTINUE_RULE] saying nothing was missing. */
  const val DONE = "DONE"

  /**
   * [continuation] appended to [base], dropping an echo of the base's own tail. Models asked to
   * continue often repeat the last sentence before carrying on; without this the answer stutters.
   */
  fun joinContinuation(base: String, continuation: String): String {
    val b = base.trimEnd()
    var c = continuation.trimStart()
    val most = minOf(b.length, c.length, 400)
    for (n in most downTo 12) {
      if (b.regionMatches(b.length - n, c, 0, n, ignoreCase = true)) {
        c = c.substring(n).trimStart()
        break
      }
    }
    if (c.isBlank()) return b
    // A stripped overlap leaves the continuation starting at punctuation (", because…"): join it
    // straight onto the base instead of leaving a space before the comma.
    val sep = if (c.first() in ",.;:!?।，、") "" else " "
    return b + sep + c
  }
}
