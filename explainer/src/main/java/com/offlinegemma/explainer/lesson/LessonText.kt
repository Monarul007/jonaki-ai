package com.offlinegemma.explainer.lesson

/**
 * Reads what the model wrote. Forgiving on purpose: a small model adds markdown bullets, bold, code
 * fences, a Bengali colon or a lower-case tag. All of that is cleaned; a line with no known tag
 * becomes plain text; a part that does not add up (a quiz with no right answer, rings with no dots)
 * is dropped rather than shown wrong.
 */
object LessonText {

  const val MAX_SCENES = 5
  private const val MAX_RINGS = 7
  private const val MAX_DOTS = 32
  private const val MAX_TABLE_ROWS = 10
  private const val MAX_PICKS = 8

  /** The picture types a scene can be built around (a plan may pick one per scene). */
  val LOOKS = listOf("POINT", "TABLE", "STEP", "FLOW", "RINGS", "PICK", "TRY", "PARTICLES", "ORDER", "MATCH", "SORT", "BARS")

  /** The looks the student does something with (see [Interactives]). */
  val INTERACTIVE = setOf("TRY", "PARTICLES", "ORDER", "MATCH", "SORT", "BARS", "PICK")

  /** Interactive tags whose items may come on the lines under a bare tag, one per line. */
  private val GATHERED = setOf("PARTICLES", "ORDER", "MATCH", "SORT", "BARS")

  private val TAGS = setOf(
    "LESSON", "SCENE", "TITLE", "SAY", "POINT", "TABLE", "ROW", "STEP", "FLOW", "RINGS", "PICK", "REMEMBER", "QUIZ",
    "TRY", "PARTICLES", "ORDER", "MATCH", "SORT", "BARS",
  )

  /** "**POINT**: x", "- point - x", "Point：x" -> ("POINT", "x"). Null when the line has no known tag. */
  internal fun tagged(raw: String): Pair<String, String>? {
    val line = clean(raw)
    val m = TAG_LINE.matchEntire(line) ?: return null
    val tag = m.groupValues[1].uppercase()
    if (tag !in TAGS) return null
    return tag to m.groupValues[2].trim()
  }

  private val TAG_LINE = Regex("""([A-Za-z]+)\s*\**\s*[:：]\s*(.*)""")

  /** Strips list marks, bold marks, quotes and fences around a line. Keeps `**` inside the text. */
  internal fun clean(raw: String): String {
    var s = math(raw).trim()
    if (s.startsWith("```")) return ""
    s = s.replace(Regex("""^(?:[-*•]+|[0-9০-৯]+[.)])\s+"""), "")
    // "**POINT:** text" or "**POINT**: text" -> "POINT: text"
    s = s.replace(Regex("""^\*\*([A-Za-z]+)\s*([:：])\s*\*\*"""), "$1$2").replace(Regex("""^\*\*([A-Za-z]+)\*\*"""), "$1")
    return s.trim()
  }

  private fun cells(s: String) = s.split('|').map { it.trim() }

  // ---------------- math ----------------

  private val SYMBOLS = mapOf(
    "times" to "×", "div" to "÷", "cdot" to "·", "pm" to "±", "mp" to "∓",
    "le" to "≤", "leq" to "≤", "ge" to "≥", "geq" to "≥", "neq" to "≠", "ne" to "≠", "approx" to "≈",
    "rightarrow" to "→", "to" to "→", "Rightarrow" to "⇒", "leftarrow" to "←", "rightleftharpoons" to "⇌",
    "infty" to "∞", "degree" to "°", "circ" to "°", "%" to "%",
    "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ", "Delta" to "Δ", "lambda" to "λ",
    "mu" to "μ", "pi" to "π", "theta" to "θ", "sigma" to "σ", "omega" to "ω", "Omega" to "Ω",
  )

  /**
   * A model writes math as LaTeX ("$2 \times 2^2 = 8$"); the lesson shows the book's own form
   * ("2 × 2^{2} = 8"), which the screen draws with real superscripts. Unknown commands lose only
   * their backslash, so nothing the model said disappears.
   */
  internal fun math(raw: String): String {
    if ('$' !in raw && '\\' !in raw && '^' !in raw && '*' !in raw) return raw
    var s = raw
    // 2*1^2 -> 2 × 1^2 (a * between numbers is times; a * at the end still marks a quiz answer).
    s = s.replace(Regex("""(?<=[0-9০-৯)])\s*\*\s*(?=[0-9০-৯]|\(\s*[0-9০-৯])"""), " × ")
    // Inline math delimiters: $…$, \( … \), \[ … \]. Inside them, _2 becomes _{2} (outside, _ is text).
    val inner: (String) -> String = { m ->
      m.replace(Regex("""_([0-9০-৯]+|[A-Za-z+\-])"""), "_{$1}")
    }
    s = s.replace(Regex("""\$\$?([^$\n]{1,160}?)\$\$?""")) { inner(it.groupValues[1]) }
    s = s.replace(Regex("""\\[(\[]([\s\S]{1,160}?)\\[)\]]""")) { inner(it.groupValues[1]) }
    // \frac{a}{b} -> a/b ; \sqrt{x} -> √x ; \text{x}, \mathrm{x} -> x
    repeat(3) {
      s = s.replace(Regex("""\\[dt]?frac\{([^{}]*)\}\{([^{}]*)\}""")) {
        val (a, b) = it.destructured
        fun wrap(x: String) = if (x.trim().length > 1 && x.any { c -> c in "+-×· " }) "(${x.trim()})" else x.trim()
        "${wrap(a)}/${wrap(b)}"
      }
      s = s.replace(Regex("""\\sqrt\{([^{}]*)\}"""), "√($1)")
      s = s.replace(Regex("""\\(?:text|mathrm|mathbf|textbf|operatorname|ce)\{([^{}]*)\}"""), "$1")
    }
    s = s.replace(Regex("""\\([A-Za-z]+|%)( ?)""")) {
      val sym = SYMBOLS[it.groupValues[1]] ?: it.groupValues[1]
      // "\Delta H" is ΔH: like LaTeX, a letter symbol takes the space after it; "\times 2" keeps it.
      if (sym.length == 1 && sym[0].isLetter()) sym else sym + it.groupValues[2]
    }
    // 2^2, n^12 -> 2^{2}, n^{12} (a ^ in plain prose is rare; this is how the book writes powers).
    s = s.replace(Regex("""\^([0-9০-৯]+|[A-Za-z+\-])"""), "^{$1}")
    s = s.replace("\\,", " ").replace("\\;", " ").replace("\\ ", " ").replace("\\{", "{").replace("\\}", "}")
    return s
  }

  // ---------------- plan ----------------

  /** "LESSON: t" + "SCENE: title | idea" lines. Null when no scene could be read. */
  fun plan(text: String): Plan? {
    var title = ""
    val scenes = mutableListOf<PlannedScene>()
    for (raw in text.lines()) {
      val (tag, body) = tagged(raw) ?: continue
      when (tag) {
        "LESSON", "TITLE" -> if (title.isBlank()) title = body
        "SCENE" -> {
          val c = cells(body)
          if (c[0].isNotBlank()) {
            // "title | idea | TABLE": a known picture type in the last cell is the scene's look.
            val look = c.drop(1).lastOrNull()?.let { bare(it) }?.takeIf { it in LOOKS } ?: ""
            val idea = (if (look.isNotEmpty()) c.drop(1).dropLast(1) else c.drop(1)).joinToString(" ").trim()
            scenes += PlannedScene(c[0], idea, look)
          }
        }
      }
    }
    if (scenes.isEmpty()) return null
    return Plan(title, scenes.take(MAX_SCENES))
  }

  // ---------------- scene ----------------

  /**
   * One scene. [kinds]: the tags this scene was asked for; other tagged lines are dropped (a small model
   * tends to use every type it was shown). If that would leave nothing, the scene is read in full.
   */
  fun scene(title: String, text: String, kinds: Set<String>? = null): Scene {
    if (kinds != null) {
      val only = read(title, text, kinds)
      if (only.parts.isNotEmpty()) return only
    }
    return read(title, text, null)
  }

  private fun read(title: String, text: String, kinds: Set<String>?): Scene {
    fun allowed(tag: String) = kinds == null || tag == "SAY" || tag in kinds || (tag == "ROW" && "TABLE" in kinds)
    val parts = mutableListOf<Part>()
    var sceneTitle = title
    val points = mutableListOf<String>()
    val steps = mutableListOf<String>()
    val picks = mutableListOf<PickOption>()
    var table: MutableList<List<String>>? = null
    // A quiz written over several lines: the question, then one option per line.
    var quizQ: String? = null
    val quizOptions = mutableListOf<String>()
    // An interactive tag alone on its line, with its items on the lines under it.
    var gatherTag: String? = null
    val gathered = mutableListOf<String>()

    fun flush(keep: String? = null) {
      gatherTag?.let { g ->
        // Steps one per line are one sequence; other items one per line are cells of one line.
        if (gathered.isNotEmpty()) interactive(g, gathered.joinToString(if (g == "ORDER") " → " else " | "))?.let(parts::add)
        gatherTag = null; gathered.clear()
      }
      quizQ?.let { q -> quiz((listOf(q) + quizOptions).joinToString(" | "))?.let(parts::add); quizQ = null; quizOptions.clear() }
      if (keep != "POINT" && points.isNotEmpty()) { parts += Part.Points(points.toList()); points.clear() }
      if (keep != "STEP" && steps.isNotEmpty()) { parts += Part.Steps(steps.toList()); steps.clear() }
      if (keep != "PICK" && picks.isNotEmpty()) {
        // A choice must say something when tapped; choices with no note are only a list of names.
        val told = picks.filter { it.note.isNotBlank() }
        if (told.size >= 2) parts += Part.Pick(told.take(MAX_PICKS))
        else if (picks.size >= 2) parts += Part.Points(picks.map { it.label }.take(MAX_PICKS))
        picks.clear()
      }
      if (keep != "ROW" && keep != "TABLE") table?.let { t -> tableOf(t)?.let(parts::add); table = null }
    }

    val flow = mutableListOf<String>()
    // A tag alone on its line ("TABLE", "POINT:") applies to the untagged lines under it.
    var pending: String? = null

    for (raw in text.lines()) {
      val line = clean(raw)
      if (line.isBlank()) continue
      var t = tagged(raw)
      if (t == null) {
        bare(line)?.let { tag ->
          if (flow.isNotEmpty() && tag != "FLOW") { flush(); endFlow(flow, parts) }
          pending = tag
          continue
        }
      }
      if (t == null && pending != null) {
        val p = pending!!
        when {
          // Rows need cells: a line without "|" ends the table and is read as text.
          (p == "TABLE" || p == "ROW") && '|' !in line -> pending = null
          p == "TABLE" -> { t = "TABLE" to line; pending = "ROW" }
          p == "FLOW" -> { if (allowed("FLOW")) { flush(); flow += arrows(line) }; continue }
          p == OPTIONS -> { quizOptions += line; continue }
          p in GATHERED -> { if (allowed(p)) { if (gatherTag != p) { flush(); gatherTag = p }; gathered += line }; continue }
          else -> t = p to line
        }
      }
      if (t == null) {
        flush(); endFlow(flow, parts)
        // An untagged line is plain text — unless it only repeats the scene's own title.
        val said = line.trim('#', ' ')
        if (said.replace(SCENE_LABEL, "").trim() != sceneTitle) parts += Part.Say(said)
        continue
      }
      val (tag, body) = t
      if (body.isBlank()) { pending = bare(tag); continue }
      if (tagged(raw) != null) pending = null
      endFlow(flow, parts)
      if (!allowed(tag)) { flush(); continue }
      when (tag) {
        "TITLE", "SCENE", "LESSON" -> { flush(); if (parts.isEmpty()) sceneTitle = cells(body)[0] }
        "SAY" -> { flush(); parts += Part.Say(body) }
        "POINT" -> { flush("POINT"); points += body }
        "STEP" -> { flush("STEP"); steps += body }
        "TABLE" -> { flush(); table = mutableListOf(cells(body)) }
        "ROW" -> { flush("ROW"); (table ?: mutableListOf<List<String>>().also { table = it }).add(cells(body)) }
        "FLOW" -> {
          flush()
          val items = arrows(body)
          if (items.size >= 2) parts += Part.Flow(items) else parts += Part.Say(body)
        }
        "RINGS" -> {
          flush()
          val c = cells(body)
          val rings = rings(c.drop(1).joinToString(",").ifBlank { c[0] })
          val label = if (c.size > 1) c[0] else ""
          if (rings != null) parts += Part.Rings(label, rings)
        }
        "PICK" -> {
          flush("PICK")
          val c = cells(body)
          val r = c.getOrNull(1)?.let { rings(it) }
          val note = (if (r != null) c.drop(2) else c.drop(1)).joinToString(" ").trim()
          if (c[0].isNotBlank()) picks += PickOption(c[0], r ?: emptyList(), note)
        }
        "REMEMBER" -> { flush(); parts += Part.Remember(body) }
        "TRY" -> { flush(); interactive(tag, body)?.let(parts::add) }
        // A small model often writes one item per line ("ORDER: first", "ORDER: second"): lines of the
        // same tag in a row are one part, like POINT lines.
        "PARTICLES", "ORDER", "MATCH", "SORT", "BARS" -> { if (gatherTag != tag) { flush(); gatherTag = tag }; gathered += body }
        "QUIZ" -> {
          flush()
          if ('|' in body) quiz(body)?.let(parts::add) else { quizQ = body; pending = OPTIONS }
        }
      }
    }
    flush()
    endFlow(flow, parts)
    return Scene(sceneTitle, parts)
  }

  /**
   * An interactive line, checked. When it does not add up, what still makes sense is kept: a formula
   * as text, steps as a flow; a broken match, sort or chart is left out rather than shown wrong.
   */
  private fun interactive(tag: String, body: String): Part? = when (tag) {
    // A broken TRY shows its formula as text only when it is a real formula, never range notes or prose.
    "TRY" -> Interactives.tryOf(body) ?: body.split('|').first().trim()
      .takeIf { '=' in it && Formula.parse(it.substringAfter('=')) != null }?.let { Part.Say(it) }
    "PARTICLES" -> Interactives.particles(body)
    "ORDER" -> Interactives.order(body) ?: arrows(body.replace('|', '→')).let { if (it.size >= 2) Part.Flow(it) else Part.Say(body) }
    "MATCH" -> Interactives.match(body)
    "SORT" -> Interactives.sort(body)
    "BARS" -> Interactives.bars(body)
    else -> null
  }

  /** "Scene 2: ", "দৃশ্য ২ - " before an echoed scene title. */
  private val SCENE_LABEL = Regex("""^(?:scene|দৃশ্য)\s*[0-9০-৯]*\s*[:：.-]?\s*""", RegexOption.IGNORE_CASE)

  /** "TABLE", "**Points:**" alone on a line -> its tag. */
  private fun bare(line: String): String? {
    val m = Regex("""([A-Za-z]+)\s*\**\s*[:：]?\s*\**""").matchEntire(line) ?: return null
    val tag = m.groupValues[1].uppercase()
    return if (tag in TAGS && tag != "LESSON" && tag != "SCENE" && tag != "TITLE") tag else null
  }

  private fun arrows(s: String) = s.split(Regex("""\s*(?:->|→|=>|⟶)\s*""")).map { it.trim() }.filter { it.isNotBlank() }

  /** Lines gathered under a bare FLOW: two or more steps are a flow, one is plain text. */
  private fun endFlow(flow: MutableList<String>, parts: MutableList<Part>) {
    if (flow.isEmpty()) return
    if (flow.size >= 2) parts += Part.Flow(flow.toList()) else parts += Part.Say(flow.single())
    flow.clear()
  }

  private fun tableOf(rows: List<List<String>>): Part.Table? {
    val r = rows.filter { row -> row.any { it.isNotBlank() } }.take(MAX_TABLE_ROWS + 1)
    if (r.size < 2) return null
    val cols = r.maxOf { it.size }
    if (cols < 2) return null
    return Part.Table(r.map { row -> List(cols) { row.getOrElse(it) { "" } } })
  }

  /** "K=2, L=8, M=1", "2, 8, 1", "২-৮-১" -> rings. Null when nothing sensible is there. */
  fun rings(s: String): List<Ring>? {
    val text = digits(s)
    val pieces = text.split(Regex("""[,،;/]|\s+-\s+|(?<=\d)-(?=\d)|\s{2,}""")).map { it.trim() }.filter { it.isNotBlank() }
    val out = mutableListOf<Ring>()
    for (p in pieces) {
      val named = Regex("""^(.{0,12}?)\s*[=:]\s*(\d{1,2})$""").matchEntire(p)
      val plain = Regex("""^(\d{1,2})$""").matchEntire(p)
      out += when {
        named != null -> Ring(named.groupValues[1].trim(), named.groupValues[2].toInt())
        plain != null -> Ring("", plain.groupValues[1].toInt())
        else -> return null
      }
    }
    if (out.isEmpty() || out.size > MAX_RINGS) return null
    if (out.any { it.count !in 0..MAX_DOTS } || out.all { it.count == 0 }) return null
    return out
  }

  private const val OPTIONS = "QUIZ-OPTIONS"

  /** "A) x", "(b) y", "ক. z" -> the option's own words. */
  private val OPTION_LABEL = Regex("""^(?:(?:option|অপশন|বিকল্প)\s*[0-9০-৯]+\s*[:：.)]\s*|\(?(?:[A-Da-d]|[ক-ঘ]|[0-9০-৯])[).:]\s+)""", RegexOption.IGNORE_CASE)
  private val QUESTION_LABEL = Regex("""^(?:question|প্রশ্ন)\s*[0-9০-৯]*\s*[:：.]\s*""", RegexOption.IGNORE_CASE)

  private fun quiz(body: String): Part.Quiz? {
    val c = cells(body).mapIndexed { i, x -> if (i == 0) x.replace(QUESTION_LABEL, "") else x.replace(OPTION_LABEL, "") }
    if (c.size < 3) return null
    // "18* (right answer)": the * marks it; a note in brackets after the * is dropped.
    val raw = c.drop(1).filter { it.isNotBlank() }.map { it.replace(Regex("""\*\s*\([^)]*\)\s*$"""), "*") }
    val right = raw.indices.filter { raw[it].endsWith("*") || raw[it].startsWith("*") }
    if (right.size != 1 || raw.size < 2) return null
    return Part.Quiz(c[0], raw.map { it.trim('*', ' ') }, right.single())
  }

  /** Bengali digits -> ASCII, so "২,৮,১" reads as numbers. */
  fun digits(s: String): String = s.map { if (it in '০'..'৯') '0' + (it - '০') else it }.joinToString("")

  // ---------------- saved lessons ----------------

  /** A finished lesson as text, to keep on the phone: the same tags the model writes. */
  fun save(title: String, scenes: List<Pair<String, String>>, kinds: List<Set<String>?> = emptyList()): String = buildString {
    append("LESSON: ").append(title).append('\n')
    scenes.forEachIndexed { i, (t, raw) ->
      append("@@ ").append(t)
      kinds.getOrNull(i)?.let { append(KINDS_MARK).append(it.joinToString(",")) }
      append('\n').append(raw.trim()).append('\n')
    }
  }

  private const val KINDS_MARK = " ## "

  fun load(text: String): Lesson? {
    val head = text.lineSequence().firstOrNull()?.let(::tagged) ?: return null
    if (head.first != "LESSON") return null
    val chunks = text.split(Regex("""(?m)^@@ """)).drop(1)
    val scenes = chunks.map { chunk ->
      val nl = chunk.indexOf('\n').let { if (it < 0) chunk.length else it }
      val head = chunk.substring(0, nl).split(KINDS_MARK)
      val kinds = head.getOrNull(1)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
      scene(head[0].trim(), chunk.substring(nl).trim(), kinds)
    }.filter { it.parts.isNotEmpty() }
    return if (scenes.isEmpty()) null else Lesson(head.second, scenes)
  }
}
