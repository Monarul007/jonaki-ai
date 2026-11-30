package com.offlinegemma.app

/**
 * Picks the one passage that actually answers the question, before the model sees anything.
 *
 * Why this exists: recall was already fine and answers were still wrong. Retrieved verbatim from the
 * study pack (and placed FIRST in the prompt):
 *
 *   "প্রশ্ন: বাংলাদেশের মুক্তিযুদ্ধের সময় pertama কোন জেলা শত্রুমুক্ত হয়? … উত্তর: যশোর"
 *
 * and the model answered "ঝিনাইদহ… [4]", citing a web page. Nothing arbitrated: two sources were in
 * the prompt, the web block was three times longer (1919ch vs 642ch), and length won.
 *
 * Rules in the prompt telling the model which kind of source is authoritative are advisory, and a 4B
 * model under a large prompt ignores advice. So the choice is made here, deterministically, and a
 * study passage that answers the question is marked as binding — with the conflicting web text simply
 * not offered to the model. Cheap (no model call), explainable, and testable.
 */
object Adjudicator {
  /** A multiple-choice/answer-key passage is "প্রশ্ন: … উত্তর: X" — the pack is built from exam keys. */
  private val ANSWER_KEY = Regex("""উত্তর\s*[:：]\s*(.+)""")
  private val QUESTION = Regex("""প্রশ্ন\s*[:：]\s*(.+)""")

  /** Where a multiple-choice question's options begin: "(ক)", "ক)", "(a)", "a)", "(1)". */
  private val OPTION_MARK = Regex("""(?:^|\s)\(?(?:[কখগঘ]|[a-dA-D]|[1-4১-৪])\)\s""")

  /** What a passage says the answer is, when it is an answer-key passage. */
  data class Key(val answer: String, val question: String, val explanation: String = "")

  fun answerKey(passage: Knowledge.Passage): Key? {
    // The pack writes "উত্তর: X ব্যাখ্যা: …" on one line; the explanation is not the answer.
    val line = ANSWER_KEY.find(passage.text)?.groupValues?.get(1) ?: return null
    val answer = line.substringBefore("ব্যাখ্যা").trim().trimEnd('।', '.', ',', ';').trim()
    if (answer.isBlank() || answer.length > 80) return null
    val question = QUESTION.find(passage.text)?.groupValues?.get(1)?.trim().orEmpty()
    val explanation = if ("ব্যাখ্যা" in line) line.substringAfter("ব্যাখ্যা").trimStart(':', '：', ' ', '-').trim().take(500) else ""
    return Key(answer, question, explanation)
  }

  /**
   * The answer to show instead of [answer] when it contradicts the official [key], or null when it
   * agrees. Measured: with the right key bound, E2B still opened "(ঘ) অর্ণব" for the পৃথিবী synonym and
   * "(c) respected" for honorary's antonym. The key is the exam's own answer, so the app does not
   * let a contradiction through — it shows the key's option and the pack's explanation instead.
   *
   * - With options: the option the answer opens with must be the key's option.
   * - Without options: the key's answer must appear in the answer.
   * When the key's option cannot be found among the question's options, nothing is changed.
   */
  fun enforce(answer: String, key: Key, question: String, bengali: Boolean): String? {
    val options = Tools.optionsOf(question)
    val keyText = key.answer.lowercase()
    val headline = if (options.isNotEmpty()) {
      val keyOption = options.firstOrNull { it.second.lowercase() == keyText }
        ?: options.firstOrNull { it.second.lowercase().contains(keyText) || keyText.contains(it.second.lowercase()) }
        ?: return null
      val chosen = Tools.openingOption(answer, question)
      if (chosen == null) {
        // No option stated first: fine as long as it does not contradict the key.
        if (!contradicts(answer, key)) return null
      } else if (chosen.first == keyOption.first) return null
      "(${keyOption.first}) ${keyOption.second}"
    } else {
      if (!contradicts(answer, key)) return null
      key.answer
    }
    val why = key.explanation.ifBlank {
      if (bengali) "এটি পরীক্ষার অফিসিয়াল উত্তর-কী অনুযায়ী সঠিক উত্তর।" else "This is the answer in the official exam answer key."
    }
    return "$headline\n\n$why"
  }

  /**
   * Does an answer-key passage actually answer [question]?
   *
   * Word overlap on the question, ignoring the words every question contains. A key passage with no
   * notionally shared words is a passage that merely reached the same search result, and treating it
   * as binding would be worse than leaving the model to decide.
   */
  fun answers(key: Key, question: String): Boolean {
    // Stems only, on BOTH sides: options are not the question. "May Bangladesh prosper ___ (day by
    // day)" once matched "July Martyrs' Day" on the words in its options.
    val qStem = stemOf(question)
    val pStem = stemOf(key.question.ifBlank { key.answer })
    val q = words(qStem)
    val p = words(pStem)
    if (q.isEmpty() || p.isEmpty()) return false
    // A key whose answer the student already wrote cannot be what they are asking: "the first lines
    // of Tagore's Sonar Tori" shares words with "which poem is this line from? → সোনার তরী", and binding
    // it dropped the web pages that held the poem.
    val answerWords = words(key.answer)
    if (answerWords.isNotEmpty() && answerWords.all { a -> q.any { same(it, a) } }) return false
    // "Which is NOT a synonym" is the opposite question to "which is a synonym" — the পৃথিবী question
    // was bound to a NOT-question's key and answered with a word that means water.
    if (negated(qStem) != negated(pStem)) return false
    // A word the student put in quotes is what the question is about. 'পেয়ারা' must not take the key
    // for "ব্যাকরণ শব্দটি কোন ভাষা থেকে এসেছে?" just because both ask which language a word came from.
    if (quoted(qStem).any { w -> p.none { same(it, w) } }) return false
    // Nearly every word of the question must be in the exam question — not any two, which is how
    // three unrelated keys bound in one test. One may be missing in a longer question, for a typo or
    // a voice slip ("কুন" for "কোন").
    val missing = q.count { w -> p.none { same(it, w) } }
    val allowed = if (q.size >= 5) 1 else 0
    return missing <= allowed && q.size - missing >= 2
  }

  private fun stemOf(s: String) = s.split(OPTION_MARK, limit = 2).first()

  /** Equal, or one is the other plus an ending (ঠাকুর / ঠাকুরের, honorary / honorary's). */
  private fun same(a: String, b: String) =
    a == b || (minOf(a.length, b.length) >= 3 && (a.startsWith(b) || b.startsWith(a)))

  private fun negated(s: String) = words(s, keepStop = true).any { it in NEGATION }

  private val QUOTED = Regex("""['‘’"“”]([^'‘’"“”]{1,40})['‘’"“”]""")
  private fun quoted(s: String) = QUOTED.findAll(s).flatMap { words(it.groupValues[1]) }.toSet()

  /**
   * True when [answer] contradicts [key]: the key names something the answer never mentions.
   *
   * Compared by containment rather than equality because the key is a short option label ("যশোর")
   * and the answer is a sentence ("…প্রথম শত্রুমুক্ত জেলা হলো যশোর").
   */
  fun contradicts(answer: String, key: Key): Boolean {
    val said = words(answer)
    val want = words(key.answer)
    return want.isNotEmpty() && want.none { w -> said.any { it.startsWith(w) || w.startsWith(it) } }
  }

  private fun nfc(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC)

  private val STOP = setOf(
    "প্রথম", "কোন", "কোনটি", "কি", "কী", "কে", "কত", "হয়", "হয়েছে", "হলো", "এর", "এই", "সেই", "এবং",
    "the", "a", "an", "is", "are", "was", "were", "of", "in", "on", "to", "what", "which", "who",
  ).map(::nfc).toSet()

  /** Grammar, not subject: the words that turn a question into its opposite. */
  private val NEGATION = setOf("না", "নয়", "নেই", "নহে", "not", "except", "never", "incorrect").map(::nfc).toSet()

  // Vowel signs (\p{M}) are part of a Bengali word: without them "শব্দটি" was split into pieces and
  // every comparison ran on fragments. NFC, because য় can be one code point or two.
  private fun words(s: String, keepStop: Boolean = false): List<String> = nfc(s).lowercase()
    .replace(Regex("""[^\p{L}\p{M}\p{N}]+"""), " ")
    .split(' ')
    .filter { it.length >= 2 && (keepStop || it !in STOP) }
}
