package com.offlinegemma.app

/**
 * The lines of a photographed page, as the text reader tagged them ("[Line 7] …"), and the part of
 * them a question is about. Structure only: line tags, line text, question marks — never subject words.
 */
object PageRead {
  /** The tool row that holds "What I read": shown above the answer with a "Fix the words" button. */
  const val TOOL = "page_question"

  private val TAG = Regex("""^\s*\[Line\s+(\d+)]\s?""")

  /** The page as line number → text. */
  fun lines(page: String): Map<Int, String> =
    page.lines().mapNotNull { l ->
      val m = TAG.find(l) ?: return@mapNotNull null
      m.groupValues[1].toInt() to l.substring(m.range.last + 1).trim()
    }.toMap()

  /** Text without the [Line N] tags, one line per line, blanks dropped. */
  fun plain(text: String): String =
    text.lines().map { TAG.replace(it, "").trim() }.filter { it.isNotEmpty() }.joinToString("\n")

  /**
   * The page's own lines that the model's [reply] names, in page order, tagged. The text comes from
   * the PAGE, not from the reply: the reply only says which lines. A small model asked to "copy"
   * lines also rewrites them, and once it added a question that is not on the page. A reply with no
   * tags keeps only lines that are really on the page.
   */
  fun keepRealLines(reply: String, page: String): String {
    val all = lines(page)
    if (all.isEmpty()) return ""
    val named = reply.lines().mapNotNull { TAG.find(it)?.groupValues?.get(1)?.toIntOrNull() }
      .filter { it in all }.distinct().sorted()
    if (named.isNotEmpty()) return named.joinToString("\n") { "[Line $it] ${all[it]}" }
    val norm = { s: String -> s.filter { it.isLetterOrDigit() } }
    val wanted = reply.lines().map(norm).filter { it.length >= 6 }
    return all.entries.filter { (_, text) -> norm(text).length >= 6 && wanted.any { w -> norm(text) in w || w in norm(text) } }
      .joinToString("\n") { (n, text) -> "[Line $n] $text" }
  }

  // A line that starts a new numbered item: "১.", "2)", "(ক)", "©." (a misread "৩.").
  private val ITEM = Regex("""^\s*(\(\S{1,2}\)|\S{1,3}[.)।])\s+""")

  /**
   * The separate questions in [text] (plain lines): a numbered line starts a new one and the lines
   * after it continue it. An unnumbered line before them (a section heading) is dropped when there
   * are numbered items; "explain …" items have no question mark, so that cannot be the test.
   */
  fun questions(text: String): List<String> {
    val units = mutableListOf<MutableList<String>>()
    for (l in text.lines().map { it.trim() }.filter { it.isNotEmpty() }) {
      if (units.isEmpty() || ITEM.containsMatchIn(l)) units += mutableListOf(l) else units.last() += l
    }
    val all = units.map { it.joinToString(" ") }
    val numbered = all.filter { ITEM.containsMatchIn(it) }
    return (numbered.ifEmpty { all }).take(MAX_QUESTIONS)
  }

  /** A question as a search phrase: its own words, without the item number in front. */
  fun searchQuery(question: String): String {
    var q = question.trim()
    repeat(2) { q = ITEM.replaceFirst(q, "").trim() }
    return q.take(120)
  }

  /** The focus step's own label: "CALC: YES" means the answer needs numbers worked out. */
  fun saysCalc(reply: String): Boolean =
    reply.lines().any { Regex("""^\W*CALC\W*:\W*YES""", RegexOption.IGNORE_CASE).containsMatchIn(it.trim()) }

  /**
   * The page without lines the reader made out of a picture or a stain: most of their pieces are a
   * single mark (a lone digit, a vowel sign with no letter, "_"). Measured: a profile picture next to
   * the binary on a screenshot came out as "আজ না পে +।। আদ ৬ ৬০ ৬ ৬ ৬ ৬ ৬ ৬ _ে েুে দ্".
   */
  fun dropNoise(page: String): String =
    page.lines().filterNot { l -> noise(TAG.replace(l, "")) }.joinToString("\n")

  internal fun noise(line: String): Boolean {
    val tokens = line.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
    if (tokens.size < 4) return false
    val bad = tokens.count { t ->
      t.count { it.isLetterOrDigit() } <= 1 || Character.getType(t[0]).let {
        it == Character.NON_SPACING_MARK.toInt() || it == Character.COMBINING_SPACING_MARK.toInt()
      } || '_' in t
    }
    return bad * 2 > tokens.size
  }

  private const val MAX_QUESTIONS = 4

  /** More lines than this make a close-up too tall for the model to read letter by letter. */
  const val PROOFREAD_MAX_LINES = 8

  /** How close a proofread line must stay to the reader's line (1 = identical). */
  private const val PROOF_SIMILAR = 0.6

  /**
   * The reader's tagged [focus] lines with the model's corrections from [reply] taken in, line by line.
   * A correction is taken only for a line the reader had, and only when it stays close to what the
   * reader saw: fixing "NH," to "NH₃" is a small change, a rewritten or answered question is not.
   */
  fun proofread(focus: String, reply: String): String {
    val mine = lines(focus)
    if (mine.isEmpty()) return focus
    val cleaned = reply.lines().map { it.trim().trim('*', '`').trim() }.filter { it.isNotEmpty() && !it.startsWith("```") }
    val theirs = lines(cleaned.joinToString("\n"))
    if (theirs.isNotEmpty()) {
      return mine.entries.joinToString("\n") { (n, text) ->
        val fixed = plainMath(theirs[n]?.trim().orEmpty())
        val take = fixed.isNotBlank() && similarity(text, fixed) >= PROOF_SIMILAR
        "[Line $n] ${if (take) merge(text, fixed) else text}"
      }
    }
    // An untagged copy (the model read the strip blind): each reader line is merged with the copied
    // line most like it, if close enough, and each copied line is used once.
    val free = cleaned.map(::plainMath).toMutableList()
    return mine.entries.joinToString("\n") { (n, text) ->
      val best = free.maxByOrNull { similarity(text, it) }
      val take = best != null && similarity(text, best) >= PROOF_SIMILAR
      if (take) free.remove(best)
      "[Line $n] ${if (take) merge(text, best!!) else text}"
    }
  }

  /**
   * One line from two readers, word by word. Measured on the phone, they fail in opposite places: the
   * text reader got every Bengali word right and the small marks wrong ("NH," "HCI" "©." "100” 0 ”"),
   * while the model's copy of the same strip got the marks right ("NH₃" "HCl" "৩." "100°C") and
   * changed Bengali words ("তরল" → "সরল", "ব্যাপনের" → "বাষ্পনের", which flipped the answer). So a
   * Bengali word keeps the reader's spelling and everything else (numbers, Latin letters, symbols)
   * takes the copy's. A rule about scripts, never a list of words.
   */
  fun merge(reader: String, copy: String): String {
    val a = reader.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
    val b = copy.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
    if (a.isEmpty()) return copy.trim()
    if (b.isEmpty()) return reader.trim()
    // Word alignment (edit distance over words; a substitution costs how different the two words are).
    val cost = Array(a.size + 1) { DoubleArray(b.size + 1) }
    for (i in 0..a.size) cost[i][0] = i.toDouble()
    for (j in 0..b.size) cost[0][j] = j.toDouble()
    for (i in 1..a.size) for (j in 1..b.size) {
      cost[i][j] = minOf(cost[i - 1][j] + 1, cost[i][j - 1] + 1, cost[i - 1][j - 1] + (1 - similarity(a[i - 1], b[j - 1])) * 1.5)
    }
    val out = ArrayDeque<String>()
    var i = a.size
    var j = b.size
    while (i > 0 || j > 0) {
      when {
        i > 0 && j > 0 && cost[i][j] == cost[i - 1][j - 1] + (1 - similarity(a[i - 1], b[j - 1])) * 1.5 -> {
          out.addFirst(if (bengaliWord(a[i - 1])) a[i - 1] else noTrailingQuote(b[j - 1])); i--; j--
        }
        i > 0 && cost[i][j] == cost[i - 1][j] + 1 -> {
          // Only the reader saw it: a Bengali word stays, a stray mark ("0", "”", "|") goes.
          if (bengaliWord(a[i - 1])) out.addFirst(a[i - 1]); i--
        }
        else -> {
          // Only the copy has it: a mark the reader lost stays, a Bengali word the copy made up goes.
          if (!bengaliWord(b[j - 1])) out.addFirst(b[j - 1]); j--
        }
      }
    }
    return out.joinToString(" ")
  }

  /** "100°C\"" → "100°C": a closing quote stuck to a number reads as a misreading and kept the line "garbled". */
  private fun noTrailingQuote(t: String): String {
    val trimmed = t.trimEnd { it in STRAY }
    return if (trimmed.isNotEmpty() && trimmed.last().let { it.isLetterOrDigit() || it == '°' } && trimmed.any { it.isDigit() }) trimmed else t
  }

  private const val BN_PUNCT ="?।,;:!'‘’\"()-–—"

  /** A word written in Bengali letters (with its own punctuation), and nothing else. */
  internal fun bengaliWord(w: String): Boolean =
    w.any { it.isLetter() && it in 'ঀ'..'৿' } && w.all { it in 'ঀ'..'৿' || it in BN_PUNCT || it == '\u200c' || it == '\u200d' }

  private val SUB = mapOf('0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄', '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉')

  /**
   * The model writes print it copies as LaTeX ("$\text{NH}_3$", "$100^\circ\text{C}$"); a student
   * reads plain text. Only the notation is changed: NH₃, 100°C.
   */
  fun plainMath(s: String): String {
    var t = s.replace("$", "")
    // Every brace escaped: Android's regex engine rejects a bare "}" that the JVM accepts (measured:
    // every photo turn failed with "Syntax error in regexp pattern" while the unit tests passed).
    t = Regex("""\\(?:text|mathrm|mathbf)\{([^\{\}]*)\}""").replace(t) { it.groupValues[1] }
    t = Regex("""\^\{?\\circ\}?""").replace(t, "°")
    t = Regex("""_\{?(\d+)\}?""").replace(t) { m -> m.groupValues[1].map { SUB[it] ?: it }.joinToString("") }
    t = Regex("""\\([%&#])""").replace(t) { it.groupValues[1] }
    return t
  }

  /** 1 − edit distance / longer length, over characters. */
  internal fun similarity(a: String, b: String): Double {
    if (a == b) return 1.0
    val x = a.codePoints().toArray()
    val y = b.codePoints().toArray()
    if (x.isEmpty() || y.isEmpty()) return 0.0
    var prev = IntArray(y.size + 1) { it }
    for (i in 1..x.size) {
      val cur = IntArray(y.size + 1)
      cur[0] = i
      for (j in 1..y.size) {
        cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (x[i - 1] == y[j - 1]) 0 else 1)
      }
      prev = cur
    }
    return 1.0 - prev[y.size].toDouble() / maxOf(x.size, y.size)
  }

  /** At least half of the text's visible characters are digits. */
  fun mostlyNumbers(text: String): Boolean {
    val shown = text.filterNot { it.isWhitespace() }
    return shown.length >= 8 && shown.count { it.isDigit() } * 2 >= shown.length
  }
  private const val STRAY = "”“\"'‘’©®"

  /**
   * A line the reader garbled around a number or symbol: a piece that mixes digits with quote marks
   * ("100”", "0”") or is only such marks ("”", "©."). Measured: "100°C" came out as "100” 0 ”".
   * A quote mark in front of a word ("'পানির") is ordinary text and does not count.
   */
  fun garbled(line: String): Boolean =
    TAG.replace(line, "").split(Regex("""\s+""")).filter { it.isNotEmpty() }.any { t ->
      val stray = t.any { it in STRAY }
      stray && (t.any { it.isDigit() } || t.all { it in STRAY || it in ".,:;" })
    }

  /** At most one question in [text], so one answer key can stand for it. */
  fun singleQuestion(text: String): Boolean =
    text.isNotBlank() && text.count { it == '?' || it == '？' } <= 1
}
