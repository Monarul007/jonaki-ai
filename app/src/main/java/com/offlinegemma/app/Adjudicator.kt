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
        ?: keyChoice(key, question) // the reader garbled the key's own option on the photo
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

  /**
   * The asked question IS this key's exam question: [answers], or — for a short question that
   * [answers] cannot judge ("ইস্ট কি?" has one content word, and binding needs two) — every word of
   * one is in the other and the two have the same number of words, with the same polarity.
   */
  fun sameQuestion(key: Key, question: String): Boolean {
    if (answers(key, question)) return true
    val qStem = stemOf(question)
    val pStem = stemOf(key.question)
    val q = words(qStem)
    val p = words(pStem)
    if (q.isEmpty() || q.size != p.size) return false
    if (negated(qStem) != negated(pStem)) return false
    return q.all { w -> p.any { same(it, w) } } && p.all { w -> q.any { same(it, w) } }
  }

  /**
   * [answers], or the same question in other words: a photo's question whose options are the key
   * question's options. Measured on the pack: "বাংলাদেশে এ পর্যন্ত কতবার জরুরি অবস্থা ঘোষণা করা হয়েছে?"
   * against the key's "…মোট কতবার জরুরি অবস্থা জারী করা হয়েছে?" (three words differ), and the
   * Chandidas line asked as "পদটির রচয়িতা কে?" against "কার লেখা?". Four matching options are the
   * exam's own fingerprint, so the stem only has to share half its words.
   */
  fun matches(key: Key, question: String): Boolean {
    if (answers(key, question)) return true
    val mine = options(question)
    val theirs = options(key.question)
    if (mine.size < 3 || theirs.size < 3) return false
    val shared = mine.count { o -> theirs.any { sameOption(o, it) } }
    if (shared < 3) return false
    if (keyChoice(key, question) == null) return false
    val qStem = stemOf(question)
    val pStem = stemOf(key.question)
    if (negated(qStem) != negated(pStem)) return false
    val q = words(qStem)
    val p = words(pStem)
    val found = q.count { w -> p.any { same(it, w) } }
    return found >= 2 && found * 2 >= q.size
  }

  /** "(ক) আল্লামা ইকবাল (খ) …" or the pack's "ক) … খ) …", as (label, text). Ends at the key's "উত্তর:". */
  fun options(s: String, keepEmpty: Boolean = false): List<Pair<String, String>> {
    val body = s.split(KEY_MARK, limit = 2).first()
    val marks = OPTION_START.findAll(body).toList()
    return marks.mapIndexed { i, m ->
      val end = if (i + 1 < marks.size) marks[i + 1].range.first else body.length
      m.groupValues[1] to body.substring(m.range.last + 1, end).trim().trimEnd('।', '.', ',', ';').trim()
    }.filter { keepEmpty || it.second.isNotBlank() }
  }

  /** The question's own option that the key names, or null when none of them is the key's answer. */
  fun keyOption(key: Key, opts: List<Pair<String, String>>): Pair<String, String>? =
    opts.firstOrNull { sameOption(it.second, key.answer) }

  private fun sameOption(a: Pair<String, String>, b: Pair<String, String>) = sameOption(a.second, b.second)

  /**
   * The key's option as the photo labels it. When the reader garbled exactly that option ("(খ) sÔ"
   * for চণ্ডীদাস) and every other option sits in the same place as in the key's question, the
   * garbled one is the key's: it is shown with the key's own words.
   */
  fun keyChoice(key: Key, question: String): Pair<String, String>? {
    // Empty options kept: the camera copy read "(খ) চণ্ডীদাস" as a bare "(খ)", and dropping it put
    // the other options out of place.
    val mine = options(question, keepEmpty = true)
    keyOption(key, mine)?.let { return it }
    val theirs = options(key.question)
    val at = theirs.indexOfFirst { sameOption(it.second, key.answer) }
    if (at < 0 || mine.size != theirs.size) return null
    val others = mine.indices.filter { it != at }
    if (others.size < 2 || !others.all { sameOption(mine[it], theirs[it]) }) return null
    return mine[at].first to theirs[at].second
  }

  /** "৫" and "৫ বার", "ICC" and "International Criminal Court (ICC)": one's words all in the other. */
  private fun sameOption(a: String, b: String): Boolean {
    val x = tokens(a)
    val y = tokens(b)
    if (x.isEmpty() || y.isEmpty()) return false
    val (short, long) = if (x.size <= y.size) x to y else y to x
    return short.all { it in long }
  }

  private fun tokens(s: String) = plainDigits(nfc(s)).lowercase().replace(Regex("""[^\p{L}\p{M}\p{N}]+"""), " ")
    .split(' ').filter { it.isNotEmpty() }.toSet()

  private val KEY_MARK = Regex("""উত্তর\s*[:：]""")
  // A look-behind, not a consumed space: "(খ) (গ) জ্ঞানদাস" has an empty (খ), and eating the space
  // after it hid the (গ) that follows.
  private val OPTION_START = Regex("""(?<![^\s])\(?([কখগঘ]|[a-dA-D])\)\s*""")

  /**
   * The keys for a photo's questions, as one note for the prompt. The model is told them up front so
   * it does not argue against the exam (measured: "honorary" → "(d) official", Golan → "Saudi
   * Arabia" with the key in the pack but never looked up for a page of several questions).
   */
  fun keyNote(keys: List<Pair<String, Key>>, bengali: Boolean): String = buildString {
    append(
      if (bengali) "[আমার ছবির প্রশ্নগুলোর অফিসিয়াল উত্তর-কী (আমার স্টাডি ফাইল থেকে)। এই উত্তরগুলোই সঠিক; এদের বিপক্ষে কিছু লিখবে না:"
      else "[The official answer key for questions on my photo, from my study files. These answers are correct; do not contradict them:",
    )
    for ((q, k) in keys) {
      val opt = keyChoice(k, q)
      append("\n- ").append(stemOf(q).trim().take(120)).append(" → ")
      append(opt?.let { "(${it.first}) ${it.second}" } ?: k.answer)
    }
    append("]")
  }

  /**
   * [enforce] for each keyed question on a photo, inside its own part of the answer. A page of several
   * questions is answered as numbered parts; each part that contradicts its key gets the key's option
   * and the pack's explanation, and the rest of the answer is left alone. Null when nothing changed.
   */
  fun enforceEach(answer: String, keys: List<Pair<String, Key>>, bengali: Boolean): String? {
    val lines = answer.lines().toMutableList()
    val heads = lines.indices.filter { PART_HEAD.containsMatchIn(lines[it]) }
    var changed = false
    // Last part first, so replacing one never moves the lines of the parts still to come.
    for ((q, key) in keys.sortedByDescending { PageRead.number(it.first)?.toIntOrNull() ?: 0 }) {
      val n = PageRead.number(q) ?: continue
      val head = heads.firstOrNull { i -> PART_HEAD.find(lines[i])?.groupValues?.get(1)?.let(::plainDigits) == n } ?: continue
      val end = heads.firstOrNull { it > head } ?: lines.size
      // The heading line usually repeats the question; when the part is only that line, it is the answer.
      val bodyFrom = if ((head + 1 until end).any { lines[it].isNotBlank() }) head + 1 else head
      val body = lines.subList(bodyFrom, end).joinToString("\n")
      val opts = options(q)
      val keyOpt = keyChoice(key, q)
      val picked = firstLabel(body.trim().lineSequence().firstOrNull().orEmpty(), opts)
      val wrong = when {
        keyOpt != null && picked != null -> picked != keyOpt.first
        else -> contradicts(body, key)
      }
      if (!wrong) continue
      val headline = keyOpt?.let { "(${it.first}) ${it.second}" } ?: key.answer
      val why = key.explanation.take(300).ifBlank {
        if (bengali) "এটি পরীক্ষার অফিসিয়াল উত্তর-কী অনুযায়ী সঠিক উত্তর।" else "This is the answer in the official exam answer key."
      }
      val replacement = if (bodyFrom == head) listOf("${PART_HEAD.find(lines[head])!!.groupValues[1]}. $headline", why)
        else listOf(headline, why, "")
      for (i in end - 1 downTo bodyFrom) lines.removeAt(i)
      lines.addAll(bodyFrom, replacement)
      changed = true
    }
    return if (changed) lines.joinToString("\n").trimEnd() else null
  }

  /**
   * An option named with the wrong letter gets its own letter back: measured "(c) Sodium" where the
   * page has "(a) Sodium", and "(৫) বার" where the page has "(ক) ৫". The words are what the model
   * chose; the letter is the part it copies badly. Changed only when exactly one option of the
   * [questions] fits, so a text two questions share is left alone.
   */
  fun fixLetters(answer: String, questions: List<String>): String {
    val all = questions.map { options(it) }.filter { it.size >= 2 }.flatten().distinct()
    if (all.isEmpty()) return answer
    val labels = all.map { it.first }.toSet()
    return LABELED.replace(answer) { m ->
      val label = m.groupValues[1]
      val after = m.groupValues[2]
      val fits = all.filter { startsWith(after, it.second) }.distinctBy { it.first }
      val named = all.filter { tokens(label) == tokens(it.second) }.distinctBy { it.first }
      when {
        label in labels && fits.size == 1 && fits[0].first != label && all.none { it.first == label && startsWith(after, it.second) } ->
          "(${fits[0].first}) $after"
        // Only as a short answer ("(৫) বার।"), never a numbered step "(1) First, …" on a page whose
        // options happen to be numbers.
        label !in labels && named.size == 1 && after.trim().length <= 12 -> "(${named[0].first}) $label $after"
        else -> m.value
      }
    }
  }

  private val LABELED = Regex("""\(([^()\s]{1,4})\)[ \t]*([^\n()]{1,80})""")

  /** [text] opens with the whole of [option], word for word. */
  private fun startsWith(text: String, option: String): Boolean {
    val t = plainDigits(nfc(text)).lowercase().replace(Regex("""[^\p{L}\p{M}\p{N}]+"""), " ").trim().split(' ')
    val o = plainDigits(nfc(option)).lowercase().replace(Regex("""[^\p{L}\p{M}\p{N}]+"""), " ").trim().split(' ')
    return o.isNotEmpty() && o.first().isNotEmpty() && t.size >= o.size && t.subList(0, o.size) == o
  }

  /** The first option label an answer's opening line names, when it is one of the question's. */
  private fun firstLabel(line: String, opts: List<Pair<String, String>>): String? =
    Regex("""\(([কখগঘa-dA-D])\)""").findAll(line).map { it.groupValues[1] }.firstOrNull { l -> opts.any { it.first == l } }

  /** A numbered part of an answer: "**2. What is…**", "### ৩)", "1." at the start of a line. */
  private val PART_HEAD = Regex("""^\s*(?:#{1,4}\s*)?\**\s*([০-৯0-9]{1,2})\s*[.)।:]""")

  private fun plainDigits(s: String) = s.map { if (it in '০'..'৯') '0' + (it - '০') else it }.joinToString("")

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
