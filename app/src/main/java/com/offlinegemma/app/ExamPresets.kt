package com.offlinegemma.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Ready-made practice-test settings for real Bangladeshi job exams (BCS, NTRCA, primary teacher,
 * bank), read from `assets/exam_presets.json`. Every number is a default the student can change:
 * circulars move (the 50th BCS cut Bangla and English from 35 to 30), so the app must not freeze them.
 *
 * A section draws questions whose SUBJECT LABEL (as exam.pack records it) contains one of its `match`
 * labels; the longest matching label wins, so "বাংলাদেশ বিষয়াবলি" goes to Bangladesh affairs, not to
 * Bangla. When the question set has no subject labels at all (the knowledge.pack fallback marks every
 * question "সাধারণ"), the test is still built at the right size, timing and marking, with questions
 * mixed, and [Built.mixed] says so.
 */
object ExamPresets {

  data class Section(val bn: String, val en: String, val count: Int, val match: List<String>)

  data class Preset(
    val id: String,
    val nameBn: String,
    val nameEn: String,
    /** Tab labels. */
    val shortBn: String,
    val shortEn: String,
    val pool: List<String>,
    val minutes: Int,
    val negative: Double,
    val passPercent: Int,
    val noteBn: String,
    val noteEn: String,
    val source: String,
    val sections: List<Section>,
  ) {
    val total: Int get() = sections.sumOf { it.count }
  }

  /** A built test, and how many sections could be filled by subject rather than from the mixed pool. */
  data class Built(val paper: ExamPaper, val mixed: Boolean, val short: Int)

  private const val ASSET = "exam_presets.json"
  private const val PREFS = "exam_presets"

  @Volatile private var cached: List<Preset>? = null

  /** The shipped defaults. */
  fun defaults(context: Context): List<Preset> = cached ?: runCatching {
    parse(context.assets.open(ASSET).bufferedReader().use { it.readText() })
  }.getOrDefault(emptyList()).also { cached = it }

  /** The defaults with the student's own edits applied (stored per preset id). */
  fun all(context: Context): List<Preset> {
    val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    return defaults(context).map { p ->
      sp.getString(p.id, null)?.let { raw -> runCatching { fromJson(JSONObject(raw)) }.getOrNull() } ?: p
    }
  }

  fun save(context: Context, p: Preset) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(p.id, toJson(p).toString()).apply()
  }

  fun reset(context: Context, id: String) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(id).apply()
  }

  fun isEdited(context: Context, id: String): Boolean =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains(id)

  fun parse(json: String): List<Preset> {
    val arr = JSONObject(json).getJSONArray("presets")
    return (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
  }

  private fun strings(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.getString(it) }

  fun fromJson(o: JSONObject): Preset {
    val s = o.getJSONArray("sections")
    return Preset(
      id = o.getString("id"),
      nameBn = o.optString("nameBn"),
      nameEn = o.optString("nameEn"),
      shortBn = o.optString("shortBn").ifBlank { o.optString("nameBn") },
      shortEn = o.optString("shortEn").ifBlank { o.optString("nameEn") },
      pool = strings(o.optJSONArray("pool")),
      minutes = o.optInt("minutes", 60),
      negative = o.optDouble("negative", 0.0),
      passPercent = o.optInt("passPercent", 0),
      noteBn = o.optString("noteBn"),
      noteEn = o.optString("noteEn"),
      source = o.optString("source"),
      sections = (0 until s.length()).map { i ->
        val x = s.getJSONObject(i)
        Section(x.optString("bn"), x.optString("en"), x.optInt("count", 0).coerceAtLeast(0), strings(x.optJSONArray("match")))
      },
    )
  }

  fun toJson(p: Preset): JSONObject = JSONObject()
    .put("id", p.id).put("nameBn", p.nameBn).put("nameEn", p.nameEn).put("shortBn", p.shortBn).put("shortEn", p.shortEn)
    .put("pool", JSONArray(p.pool)).put("minutes", p.minutes).put("negative", p.negative)
    .put("passPercent", p.passPercent).put("noteBn", p.noteBn).put("noteEn", p.noteEn).put("source", p.source)
    .put("sections", JSONArray(p.sections.map { s ->
      JSONObject().put("bn", s.bn).put("en", s.en).put("count", s.count).put("match", JSONArray(s.match))
    }))

  /** Which section a subject label belongs to: the one with the longest label it contains, or -1. */
  fun sectionOf(subject: String, sections: List<Section>): Int {
    val label = subject.lowercase()
    var best = -1
    var bestLen = 0
    sections.forEachIndexed { i, s ->
      for (m in s.match) {
        val ml = m.lowercase()
        if (ml.isNotBlank() && label.contains(ml) && ml.length > bestLen) { best = i; bestLen = ml.length }
      }
    }
    return best
  }

  /**
   * Builds a fresh test from [preset]: per-section counts from the preset, questions from the papers
   * in its pool (any paper if the pool is empty or has none), no question twice, options shuffled.
   */
  fun build(preset: Preset, papers: List<ExamPaper>, seed: Long): Built? {
    val random = kotlin.random.Random(seed)
    val inPool = papers.filter { it.category in preset.pool && it.questions.isNotEmpty() }
    val pool = (inPool.ifEmpty { papers.filter { it.questions.isNotEmpty() } }).flatMap { it.questions }
    if (pool.isEmpty() || preset.total <= 0) return null

    val bySection = HashMap<Int, MutableList<ExamQuestion>>()
    for (q in pool) {
      val i = sectionOf(q.subject, preset.sections)
      if (i >= 0) bySection.getOrPut(i) { mutableListOf() }.add(q)
    }
    val mixed = bySection.isEmpty()

    val taken = HashSet<String>()
    val picked = mutableListOf<ExamQuestion>()
    var short = 0
    preset.sections.forEachIndexed { i, s ->
      if (s.count == 0) return@forEachIndexed
      val source = if (mixed) pool else bySection[i].orEmpty()
      var got = 0
      for (q in source.shuffled(random)) {
        if (got >= s.count) break
        if (!taken.add(q.text.take(60))) continue
        // The section's name becomes the subject, so the result breakdown reads like the real paper.
        // Not when mixed: a question drawn from the whole pool is not a Bangla question just because
        // it filled the Bangla slot, and labelling it so would mislead the result breakdown.
        picked += shuffle(q, random).let { if (mixed) it else it.copy(subject = s.bn.ifBlank { s.en }) }
        got++
      }
      short += s.count - got
    }
    if (picked.isEmpty()) return null
    // In the real papers each subject sits together, so sections stay in order.
    val numbered = picked.mapIndexed { idx, q -> q.copy(n = idx + 1) }
    val counts = LinkedHashMap<String, Int>()
    for (q in numbered) counts[q.subject] = (counts[q.subject] ?: 0) + 1
    val tag = (1..6).map { "0123456789abcdef"[random.nextInt(16)] }.joinToString("")
    return Built(
      paper = ExamPaper(
        id = "mock-${preset.id}-$tag",
        title = "${preset.nameEn} - practice, ${numbered.size} questions",
        titleBn = "${preset.nameBn} - অনুশীলন, ${numbered.size} প্রশ্ন",
        category = preset.pool.firstOrNull() ?: "other",
        durationMinutes = preset.minutes.coerceAtLeast(1),
        negative = preset.negative.coerceAtLeast(0.0),
        subjects = counts.map { ExamSubject(it.key, it.value) },
        questions = numbered,
      ),
      mixed = mixed,
      short = short,
    )
  }

  private fun shuffle(q: ExamQuestion, random: kotlin.random.Random): ExamQuestion {
    if (q.options.size != 4 || q.answer !in 0..3) return q
    val order = listOf(0, 1, 2, 3).shuffled(random)
    return q.copy(options = order.map { q.options[it] }, answer = order.indexOf(q.answer))
  }
}
