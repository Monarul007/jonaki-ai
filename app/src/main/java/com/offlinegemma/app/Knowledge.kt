package com.offlinegemma.app

import android.content.Context
import android.util.Log
import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.math.ln
import org.json.JSONObject

/**
 * What the site's analysis says about a question: how important it is, how hard, how often it has
 * been asked and where. Shown as a collapsible "Do you know?" card under an answer taken from the
 * study files. Built into the pack, parsed from each chunk's `m` object.
 */
data class StudyFact(
  val importance: Int = 0,
  val importanceLabel: String = "",
  val difficulty: String = "",
  val accuracy: String = "",
  val advice: String = "",
  val totalExams: String = "",
  val repeated: Boolean = false,
  val exams: List<String> = emptyList(),
)

/**
 * The user's own study material, searched on the phone.
 *
 * The pack (built by tools/build_knowledge_pack.py) is side-loaded into the app's
 * private folder; it is never shipped in the APK or the repository, because every
 * source it was built from is marked "personal study only, do not redistribute".
 *
 * Search is BM25 over pre-computed postings, so nothing but plain Kotlin is needed and
 * the model is only given the few passages that match. That keeps the answer inside the
 * 4k/8k token window instead of trying to feed a whole textbook to a 2B model.
 */
object Knowledge {
  private const val TAG = "Knowledge"
  const val FILE_NAME = "knowledge.pack"

  /** One passage of the user's material. */
  data class Passage(val source: String, val title: String, val text: String, val fact: StudyFact? = null)

  private class Pack(
    val passages: List<Passage>,
    val postings: Map<String, List<Pair<Int, Int>>>,
    val avgLength: Double,
  )
  @Volatile private var pack: Pack? = null
  @Volatile private var loadedFor: Long = -1

  fun file(context: Context) = File(context.filesDir, FILE_NAME)

  /** The pack shipped inside the APK; see [installBundled]. */
  private const val ASSET_NAME = "knowledge.pack"
  private const val PREFS = "settings"
  private const val KEY_HASH = "bundled_pack_hash"
  private const val KEY_SOURCE = "pack_source"

  /**
   * Copies the study pack bundled in the APK into the app's storage on first run, and again when a
   * new build ships a different pack. A pack the user imported, or one they removed, is left alone.
   * A recopy changes the file's stamp, so the index is rebuilt; content hashes mean only passages
   * that actually changed are embedded again.
   */
  fun installBundled(context: Context) {
    val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val source = sp.getString(KEY_SOURCE, null)
    if (source == "user" || source == "removed") return
    val assetHash = runCatching { hashOfAsset(context) }.getOrNull() ?: return
    if (sp.getString(KEY_HASH, null) == assetHash && file(context).isFile) return
    runCatching {
      context.assets.open(ASSET_NAME).use { input ->
        file(context).outputStream().use { out -> input.copyTo(out) }
      }
      sp.edit().putString(KEY_HASH, assetHash).putString(KEY_SOURCE, "bundled").apply()
      Log.i(TAG, "bundled study pack installed (${file(context).length()} bytes)")
    }.onFailure {
      file(context).delete()
      Log.w(TAG, "could not install the bundled pack", it)
    }
  }

  /** A pack the user chose in Settings outranks the bundled one from then on. */
  fun markUserPack(context: Context) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_SOURCE, "user").apply()
  }

  /** The user removed the pack: do not bring the bundled one back on the next launch. */
  fun markRemoved(context: Context) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_SOURCE, "removed").apply()
  }

  private fun hashOfAsset(context: Context): String {
    val md = java.security.MessageDigest.getInstance("SHA-256")
    context.assets.open(ASSET_NAME).use { input ->
      val buf = ByteArray(1 shl 16)
      while (true) {
        val n = input.read(buf)
        if (n < 0) break
        md.update(buf, 0, n)
      }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
  }

  /** True when there is anything to search: the study pack, the student's own files, or both. */
  fun isInstalled(context: Context) = file(context).isFile || MyFiles.count(context) > 0

  /** The study pack itself (not the student's own files). */
  fun hasPack(context: Context) = file(context).isFile

  /** Every passage, for the semantic index. Empty when the pack is not installed. */
  fun passages(context: Context): List<Passage> = load(context)?.passages ?: emptyList()

  /**
   * Identifies this exact pack file, so a semantic index can tell whether it still describes it.
   * Null when there is no pack.
   */
  fun packStamp(context: Context): Long? {
    val f = file(context)
    val mine = MyFiles.stamp(context)
    if (!f.isFile && mine == 0L) return null
    val main = if (f.isFile) f.length() * 31 + f.lastModified() else 0L
    return main * 1_000_003L + mine
  }

  /** How many passages and their total size, for Settings. */
  fun stats(context: Context): String? {
    val p = load(context) ?: return null
    val chars = p.passages.sumOf { it.text.length }
    val sources = p.passages.map { sourceLabel(it.source) }.distinct().sorted()
    return "${p.passages.size} passages · ${formatBytes(chars.toLong())} of text · ${sources.joinToString(", ")}"
  }

  /**
   * The pack file carries the build sources ("bdniyog", "nctb-chemistry", …). Those are ours, not
   * the student's: showing them read like a list of things they never chose. Settings names the
   * kind of material instead.
   */
  fun sourceLabel(source: String): String = when (source) {
    MyFiles.SOURCE -> "your files"
    "nctb-chemistry" -> "textbook"
    "bdniyog", "biddabari", "uttoron", "bpsc-written" -> "exam papers"
    else -> "study pack"
  }

  /**
   * A passage's title as the student should see it. The build source is appended only when it says
   * something the title does not: an exam paper already names its exam, so "(bdniyog)" was noise —
   * and read like the app was citing a website.
   */
  fun displayTitle(p: Passage): String = when (p.source) {
    MyFiles.SOURCE -> "${p.title} (your file)"
    else -> p.title
  }

  /** Loads the pack once per file version (a re-pushed pack is picked up on next load). */
  private fun load(context: Context): Pack? {
    val f = file(context)
    val stamp = packStamp(context) ?: return null
    pack?.let { if (loadedFor == stamp) return it }
    synchronized(this) {
      pack?.let { if (loadedFor == stamp) return it }
      val started = System.currentTimeMillis()
      val main = if (f.isFile) runCatching { parse(f) }.onFailure {
        Log.w(TAG, "Could not read ${f.name}", it)
      }.getOrNull() else null
      val mine = MyFiles.passages(context)
      val loaded = withOwn(main, mine) ?: return null
      pack = loaded
      loadedFor = stamp
      Log.i(TAG, "Loaded ${loaded.passages.size} passages in ${System.currentTimeMillis() - started} ms")
      return loaded
    }
  }

  /** The per-question analysis the pack carries, or null for a source that has none. */
  private fun factOf(o: JSONObject): StudyFact? {
    val m = o.optJSONObject("m") ?: return null
    val exams = m.optJSONArray("exams")
    return StudyFact(
      importance = m.optInt("imp"),
      importanceLabel = m.optString("impl"),
      difficulty = m.optString("dif"),
      accuracy = m.optString("acc"),
      advice = m.optString("adv"),
      totalExams = m.optString("tot"),
      repeated = m.optInt("rep") == 1,
      exams = if (exams == null) emptyList() else (0 until exams.length()).map { exams.optString(it) },
    )
  }

  private fun parse(f: File): Pack {
    val text = GZIPInputStream(f.inputStream().buffered()).bufferedReader().use { it.readText() }
    val root = JSONObject(text)
    val arr = root.getJSONArray("chunks")
    val passages = ArrayList<Passage>(arr.length())
    for (i in 0 until arr.length()) {
      val o = arr.getJSONObject(i)
      passages.add(Passage(o.optString("s"), o.optString("t"), o.optString("x"), factOf(o)))
    }
    val idx = root.getJSONObject("index")
    val postings = HashMap<String, List<Pair<Int, Int>>>(idx.length() * 2)
    for (term in idx.keys()) {
      val raw = idx.optString(term)
      if (raw.isBlank()) continue
      val list = ArrayList<Pair<Int, Int>>(8)
      for (entry in raw.split(',')) {
        val colon = entry.indexOf(':')
        if (colon <= 0) continue
        val doc = entry.substring(0, colon).toIntOrNull(16) ?: continue
        val tf = entry.substring(colon + 1).toIntOrNull(16) ?: continue
        if (doc in passages.indices) list.add(doc to tf)
      }
      postings[term] = list
    }
    // Lengths in the SAME unit as the scorer's `len` (characters). The pack's "avgdl" counts tokens
    // (34.6 against 259 characters per passage), so every passage looked ~7x longer than average and
    // the 45%-of-best cut left one candidate: "সিএফসি কী ক্ষতি করে?" never saw its own exam question.
    return Pack(passages, postings, passages.map { it.text.length }.average().takeIf { it > 0 } ?: 260.0)
  }

  /**
   * The passages that best match [query], best first. Empty when the pack is not
   * installed or nothing matches, so the caller can simply answer from the model.
   */
  fun search(context: Context, query: String, limit: Int = 3): List<Passage> {
    val p = load(context) ?: return emptyList()
    return searchIn(p, query, limit)
  }

  @Volatile private var own: Pack? = null
  @Volatile private var ownFor: Long = -1

  /**
   * The same search over the student's own files only. In the whole pack their passages can lose to
   * thousands of exam passages that share a common word, so a question about their own notes is also
   * searched here on its own.
   */
  fun searchOwn(context: Context, query: String, limit: Int = 3): List<Passage> {
    val stamp = MyFiles.stamp(context)
    if (stamp == 0L) return emptyList()
    val p = own?.takeIf { ownFor == stamp } ?: synchronized(this) {
      own?.takeIf { ownFor == stamp } ?: (withOwn(null, MyFiles.passages(context)) ?: return emptyList()).also {
        own = it
        ownFor = stamp
      }
    }
    return searchIn(p, query, limit)
  }

  /** [search] over a pack file directly, for tests against the real pack. */
  internal fun searchFile(f: File, query: String, limit: Int): List<Passage> = searchIn(parse(f), query, limit)

  private fun searchIn(p: Pack, query: String, limit: Int): List<Passage> {
    val terms = tokens(query).distinct()
    if (terms.isEmpty()) return emptyList()

    // Score, and remember which query terms each passage actually matched. A high score with
    // a single common word matched almost everything, which was worse than no reference at all.
    val n = p.passages.size.toDouble()
    val k1 = 1.4
    val b = 0.75
    val scores = HashMap<Int, Double>()
    val matched = HashMap<Int, Int>()
    /** Rare terms matched, summed. A passage matching "আফ্রিকার" beats one matching "নাম". */
    val rarity = HashMap<Int, Double>()
    for (term in terms) {
      val plist = p.postings[term] ?: continue
      val idf = ln(1.0 + (n - plist.size + 0.5) / (plist.size + 0.5))
      for ((doc, tf) in plist) {
        val len = p.passages[doc].text.length.toDouble()
        val denom = tf + k1 * (1 - b + b * len / p.avgLength)
        scores[doc] = (scores[doc] ?: 0.0) + idf * (tf * (k1 + 1)) / denom
        matched[doc] = (matched[doc] ?: 0) + 1
        rarity[doc] = (rarity[doc] ?: 0.0) + idf
      }
    }
    if (scores.isEmpty()) return emptyList()

    // A passage must cover a real share of the question: with two or more words, one word in
    // common is a coincidence ("Capital of Australia" matched a passage about capital letters).
    val need = if (terms.size >= 2) 2 else 1
    val best = scores.values.max()
    // Rank by how much RARE vocabulary the passage shares, then by BM25.
    //
    // Measured on the real pack, "দক্ষিণ আফ্রিকার মুদ্রার নাম কী" ranked a passage about দক্ষিণ কোরিয়া
    // first (16.63) above the correct one (11.42): both share দক্ষিণ / মুদ্রার / নাম, so counting
    // matched terms ties them, and the Korean passage is shorter so BM25 rewards its density. The term
    // that actually distinguishes the question is "আফ্রিকার", which has a high idf and appears in only
    // the correct passage. Ordering by summed idf puts it first; verified against the real pack, where
    // the correct answer-key passage "…উত্তর: র‌্যান্ড" moves to rank 1 and Korea to rank 2.
    return order(scores, matched, rarity, need, best, limit).map { p.passages[it] }
  }

  /**
   * Which candidate passages to keep, and in what order. Pure, so the rule can be tested against a
   * real score distribution instead of asserted by eye.
   *
   * [scores] = BM25 per passage, [matched] = how many query terms it shares, [rarity] = summed idf of
   * those terms, [need] = minimum shared terms, [best] = the highest score seen.
   */
  internal fun order(
    scores: Map<Int, Double>,
    matched: Map<Int, Int>,
    rarity: Map<Int, Double>,
    need: Int,
    best: Double,
    limit: Int,
  ): List<Int> = scores.entries
    .filter { (matched[it.key] ?: 0) >= need }
    .filter { it.value >= MIN_SCORE && it.value >= best * 0.45 }
    .sortedWith(
      compareByDescending<Map.Entry<Int, Double>> { rarity[it.key] ?: 0.0 }
        .thenByDescending { it.value },
    )
    .take(limit)
    .map { it.key }

  /** Below this the "match" is noise, and adding it to the prompt makes answers worse. */
  private const val MIN_SCORE = 2.0

  private val WORD = Regex("[0-9A-Za-z\u0980-\u09FF]+")
  private val BENGALI = Regex("[\u0980-\u09FF]")
  private val SUFFIXES = listOf("গুলো", "গুলি", "দের", "কে", "ের", "ে", "টি", "রা", "তে", "য়")

  /**
   * The study pack plus the student's own passages, indexed here with the same tokenizer the pack
   * builder used, so one search covers both.
   */
  private fun withOwn(main: Pack?, own: List<Passage>): Pack? {
    if (own.isEmpty()) return main
    val passages = ArrayList<Passage>((main?.passages?.size ?: 0) + own.size)
    main?.let { passages.addAll(it.passages) }
    val postings = HashMap<String, MutableList<Pair<Int, Int>>>()
    main?.postings?.forEach { (term, list) -> postings[term] = list.toMutableList() }
    for (p in own) {
      val doc = passages.size
      passages.add(p)
      tokens(p.title + " " + p.text).groupingBy { it }.eachCount().forEach { (term, tf) ->
        postings.getOrPut(term) { ArrayList(4) }.add(doc to tf)
      }
    }
    val avg = main?.avgLength ?: own.map { it.text.length }.average()
    return Pack(passages, postings, avg)
  }

  /** Same tokenizer as the pack builder, so the index and the query agree. */
  private fun tokens(text: String): List<String> {
    val out = ArrayList<String>()
    for (m in WORD.findAll(asciiDigits(text.lowercase()))) {
      val w = m.value
      if (w.length < 2 || w in STOP) continue
      out.add(w)
      // "35তম" -> also "35": a question with only the number still finds the paper.
      val digits = Regex("^(\\d+)\\D+$").find(w)?.groupValues?.get(1)
      if (digits != null) out.add(digits)
      if (BENGALI.containsMatchIn(w)) {
        for (suf in SUFFIXES) {
          if (w.length > suf.length + 3 && w.endsWith(suf)) {
            out.add(w.dropLast(suf.length))
            break
          }
        }
      }
    }
    return out
  }

  /** Bengali digits are indexed as ASCII ("৩৫তম" and "35th" both become 35). */
  private fun asciiDigits(s: String): String {
    val b = StringBuilder(s.length)
    for (c in s) b.append(if (c in '০'..'৯') ('0' + (c - '০')) else c)
    return b.toString()
  }

  private val STOP = setOf(
    "the", "and", "for", "are", "was", "were", "what", "which", "who", "when", "where",
    "why", "how", "does", "did", "this", "that", "these", "those", "with", "from",
    // Bengali function words appear in nearly every question and paper.
    "না", "কি", "কী", "কে", "কেন", "কত", "কোন", "কোনটি", "এই", "সেই", "এবং", "বা", "ও",
    "এর", "একটি", "একটা", "এক", "হয়", "হবে", "ছিল", "থেকে", "জন্য", "সাথে", "করে", "করা",
    "করে", "করেন", "বলে", "বলা", "যায়", "যাবে", "পাওয়া", "থাকে", "থাকবে", "তবে", "কিন্তু",
    "আর", "তার", "পরে", "আগে", "উপর", "নিচে", "মধ্যে", "সব", "সকল", "অনেক", "কিছু", "এটি",
    "তা", "এটা", "যেমন", "তেমন", "হলে", "যদি",
  )
}
