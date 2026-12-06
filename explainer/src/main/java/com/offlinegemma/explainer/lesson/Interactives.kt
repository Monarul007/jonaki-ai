package com.offlinegemma.explainer.lesson

import kotlin.math.abs

/**
 * Reads the interactive line types (TRY, PARTICLES, ORDER, MATCH, SORT, BARS). Each works for any
 * subject: the model fills in the words and numbers, the app checks them and draws the interaction.
 * Like the rest of [LessonText] it is forgiving about form and strict about sense: a part that would
 * show something wrong or unusable (a formula that does not compute, a match with one pair) is refused,
 * and the caller shows plain text or nothing instead.
 */
object Interactives {

  const val MAX_VALUES = 3
  const val MAX_ORDER = 7
  const val MAX_PAIRS = 6
  const val MAX_GROUPS = 4
  const val MAX_SORT_ITEMS = 12
  const val MAX_BARS = 8
  const val MAX_STATES = 4

  private fun cells(s: String) = s.split('|').map { it.trim() }.filter { it.isNotEmpty() }

  // ---------------- TRY ----------------

  private const val NUM = """[-+]?\d+(?:\.\d+)?(?:[eE][-+]?\d+)?"""
  private val RANGE = Regex("""($NUM)\s*(?:\.\.+|…|to|থেকে|–|—|~|-)\s*($NUM)""")
  private val NUMBER = Regex(NUM)
  private val FILLER = Regex("""(?i)\b(?:range|from|between|and|start|starts|at)\b|পর্যন্ত|শুরু|[()\[\],;:]""")
  /** The name a formula uses: Latin or Bengali letters, digits and _ ("v", "v_0", "m1", "ত"). */
  private val NAME_AT_END = Regex("""([\p{L}\p{M}π][\p{L}\p{M}\p{Nd}_]*)\s*$""")

  /**
   * "a = F / m | F = 10 (0 to 50) N | m = 2 (1 to 10) kg | m/s^2"
   * The first cell is the answer and its formula (words before the name are its label); each cell with
   * "=" is a value: where it starts, its range and its unit; a last cell without "=" is the answer's unit.
   */
  fun tryOf(body: String): Part.Try? {
    val c = cells(body)
    if (c.size < 2) return null
    val head = c[0]
    val eq = head.indexOf('=')
    if (eq <= 0) return null
    val (name, label) = nameOf(head.substring(0, eq).trim()) ?: return null
    val formulaText = head.substring(eq + 1).trim()
    val formula = Formula.parse(formulaText) ?: return null

    val values = mutableListOf<TryValue>()
    var unit = ""
    for (cell in c.drop(1)) {
      val e = cell.indexOf('=')
      if (e < 0) { if (unit.isEmpty()) unit = cell; continue }
      valueOf(cell.substring(0, e).trim(), cell.substring(e + 1).trim())?.let { v -> if (values.none { it.name == v.name }) values += v }
    }
    // The answer's unit is sometimes written as a value of its own ("I = 1 (1 to 10) A").
    if (unit.isEmpty()) unit = values.firstOrNull { it.name == name }?.unit.orEmpty()
    // Only the values the formula reads, in the order written; every value it reads must be there.
    val used = values.filter { it.name in formula.names }
    if (used.isEmpty() || used.size > MAX_VALUES) return null
    if (!used.map { it.name }.containsAll(formula.names)) return null
    if (!computes(formula, used)) return null
    return Part.Try(label, name, formulaText, formula, used, unit)
  }

  /**
   * "ত্বরণ a" -> (a, ত্বরণ); "তুল্য রোধ (R_eq)" -> (R_eq, তুল্য রোধ): the name is the last word, or what
   * stands in brackets at the end, and the words before it are its label.
   */
  private fun nameOf(lhs: String): Pair<String, String>? {
    val bracket = Regex("""^(.*?)\s*\(\s*([\p{L}\p{M}π][\p{L}\p{M}\p{Nd}_]*)\s*\)\s*$""").matchEntire(lhs)
    if (bracket != null) return bracket.groupValues[2] to bracket.groupValues[1].trim().trimEnd(':', '-', '—', ',').trim()
    val name = NAME_AT_END.find(lhs)?.groupValues?.get(1) ?: return null
    return name to lhs.removeSuffix(name).trim().trimEnd(':', '-', '—', ',').trim()
  }

  private fun valueOf(lhs: String, rhsRaw: String): TryValue? {
    val (name, label) = nameOf(lhs) ?: return null
    val rhs = LessonText.digits(rhsRaw).replace('−', '-')
    val range = RANGE.find(rhs) ?: return null
    val lo = range.groupValues[1].toDoubleOrNull() ?: return null
    val hi = range.groupValues[2].toDoubleOrNull() ?: return null
    val min = minOf(lo, hi); val max = maxOf(lo, hi)
    if (!min.isFinite() || !max.isFinite() || max - min <= 0.0) return null
    val rest = rhs.removeRange(range.range)
    val startMatch = NUMBER.find(rest)
    val start = (startMatch?.value?.toDoubleOrNull() ?: (min + max) / 2).coerceIn(min, max)
    val unit = (if (startMatch != null) rest.removeRange(startMatch.range) else rest)
      .replace(FILLER, " ").replace(Regex("""\s+"""), " ").trim()
      .split(' ').distinct().joinToString(" ")   // "Ω Ω" -> "Ω"
    return TryValue(name, label, start, min, max, unit)
  }

  /** True when the formula gives a real number at the start and over most of the sliders' ranges. */
  internal fun computes(f: Formula, values: List<TryValue>): Boolean {
    val start = values.associate { it.name to it.start }
    if (!f.eval(start).isFinite()) return false
    val grids = values.map { v -> List(5) { k -> v.min + (v.max - v.min) * k / 4.0 } }
    var ok = 0; var all = 0
    fun walk(i: Int, env: MutableMap<String, Double>) {
      if (i == values.size) { all++; if (f.eval(env).isFinite()) ok++; return }
      for (x in grids[i]) { env[values[i].name] = x; walk(i + 1, env) }
    }
    walk(0, start.toMutableMap())
    return ok >= all * 0.8
  }

  // ---------------- PARTICLES ----------------

  private val PACKED = listOf("packed", "fixed", "tight", "lattice", "close-packed", "ordered", "ঘন", "সুশৃঙ্খল", "স্থির অবস্থানে")
  private val LOOSE = listOf("loose", "close", "sliding", "flowing", "কাছাকাছি", "আলগা", "গড়িয়ে")
  private val FREE = listOf("free", "far", "spread", "flying", "apart", "random", "মুক্ত", "দূরে", "ছড়ানো")
  private val MIX = listOf("mix", "mixing", "diffuse", "diffusing", "spreading", "মিশ", "ছড়িয়ে পড়")
  private val SPEEDS = listOf(
    listOf("very fast", "খুব দ্রুত", "অনেক দ্রুত") to 2.8,
    listOf("still", "not moving", "no motion", "নড়ে না", "স্থির") to 0.0,
    listOf("very slow", "খুব ধীর") to 0.3,
    listOf("slow", "ধীর") to 0.7,
    listOf("medium", "moderate", "normal", "মাঝারি") to 1.3,
    listOf("fast", "quick", "দ্রুত") to 2.2,
  )

  /** "label = packed slow | label = loose medium | label = free fast" */
  fun particles(body: String): Part.Particles? {
    val states = cells(body).mapNotNull { cell ->
      val e = cell.indexOfFirst { it == '=' || it == ':' }
      val label = (if (e > 0) cell.substring(0, e) else "").trim()
      val words = (if (e > 0) cell.substring(e + 1) else cell).lowercase()
      val arr = when {
        MIX.any { it in words } -> Arrangement.MIX
        PACKED.any { it in words } -> Arrangement.PACKED
        FREE.any { it in words } -> Arrangement.FREE
        LOOSE.any { it in words } -> Arrangement.LOOSE
        else -> return@mapNotNull null
      }
      val speed = SPEEDS.firstOrNull { (keys, _) -> keys.any { it in words } }?.second ?: 1.0
      ParticleState(label.ifEmpty { words.trim() }, arr, speed)
    }
    if (states.isEmpty()) return null
    return Part.Particles(states.take(MAX_STATES))
  }

  // ---------------- ORDER / MATCH / SORT / BARS ----------------

  private val ARROWS = Regex("""\s*(?:->|→|=>|⟶)\s*""")

  /** "first -> second -> third" or "first | second | third", in the right order. */
  fun order(body: String): Part.Order? {
    val items = (if (ARROWS.containsMatchIn(body)) body.split(ARROWS) else body.split('|'))
      .map { it.trim() }.filter { it.isNotEmpty() }
    if (items.size < 3 || items.size > MAX_ORDER) return null
    if (items.map { it.lowercase() }.toSet().size != items.size) return null
    return Part.Order(items)
  }

  /** "left = right | left = right" (":" or "->" also join a pair). */
  fun match(body: String): Part.Match? {
    val pairs = cells(body).mapNotNull { cell ->
      val m = Regex("""^(.+?)\s*(?:=|->|→|:|—)\s*(.+)$""").matchEntire(cell) ?: return@mapNotNull null
      m.groupValues[1].trim() to m.groupValues[2].trim()
    }
    if (pairs.size < 2 || pairs.size > MAX_PAIRS) return null
    if (pairs.map { it.first.lowercase() }.toSet().size != pairs.size) return null
    if (pairs.map { it.second.lowercase() }.toSet().size != pairs.size) return null
    return Part.Match(pairs)
  }

  /** "group: item, item | group: item, item" */
  fun sort(body: String): Part.Sort? {
    val groups = cells(body).mapNotNull { cell ->
      val e = cell.indexOfFirst { it == ':' || it == '=' || it == '：' }
      if (e <= 0) return@mapNotNull null
      val items = cell.substring(e + 1).split(Regex("""[,،;]""")).map { it.trim() }.filter { it.isNotEmpty() }
      if (items.isEmpty()) null else cell.substring(0, e).trim() to items
    }
    if (groups.size < 2 || groups.size > MAX_GROUPS) return null
    val all = groups.flatMap { it.second }
    if (all.size < 3 || all.size > MAX_SORT_ITEMS) return null
    // An item in two groups could not be sorted right.
    if (all.map { it.lowercase() }.toSet().size != all.size) return null
    return Part.Sort(groups)
  }

  /** "label = 10 unit | label = 25 unit" */
  fun bars(body: String): Part.Bars? {
    val bars = cells(body).mapNotNull { cell ->
      val e = cell.lastIndexOf('=').takeIf { it > 0 } ?: cell.lastIndexOf(':').takeIf { it > 0 } ?: return@mapNotNull null
      val rhs = LessonText.digits(cell.substring(e + 1)).replace(",", "").trim()
      val n = NUMBER.find(rhs) ?: return@mapNotNull null
      val v = n.value.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: return@mapNotNull null
      Bar(cell.substring(0, e).trim(), v, rhs.removeRange(n.range).trim())
    }
    if (bars.size < 2 || bars.size > MAX_BARS) return null
    if (bars.all { it.value == 0.0 }) return null
    return Part.Bars(bars)
  }

  /** A fixed shuffle (same every time for the same items) that never leaves things in their right order. */
  fun <T> shuffled(items: List<T>, seed: Int): List<T> {
    if (items.size < 2) return items
    val r = java.util.Random(seed.toLong())
    repeat(6) {
      val s = items.shuffled(r)
      if (s != items) return s
    }
    return items.drop(1) + items.first()
  }

  /** "12.5", "0.0031", "6.02×10^23": a short, readable number. */
  fun show(v: Double, bengali: Boolean): String {
    val s = when {
      v == 0.0 -> "0"
      !v.isFinite() -> "—"
      abs(v) >= 1e6 || abs(v) < 1e-3 -> {
        val exp = kotlin.math.floor(kotlin.math.log10(abs(v))).toInt()
        val m = v / Math.pow(10.0, exp.toDouble())
        trim(String.format(java.util.Locale.US, "%.2f", m)) + "×10^{" + exp + "}"
      }
      abs(v) >= 100 -> trim(String.format(java.util.Locale.US, "%.1f", v))
      abs(v) >= 1 -> trim(String.format(java.util.Locale.US, "%.2f", v))
      else -> trim(String.format(java.util.Locale.US, "%.3f", v))
    }
    return if (bengali) s.map { if (it in '0'..'9') "০১২৩৪৫৬৭৮৯"[it - '0'] else it }.joinToString("") else s
  }

  private fun trim(s: String) = if ('.' in s) s.trimEnd('0').trimEnd('.') else s
}
