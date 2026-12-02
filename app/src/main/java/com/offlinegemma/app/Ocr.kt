package com.offlinegemma.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Reads printed text from a picture with Tesseract, fully on the phone.
 *
 * The model's picture support (vision) needs a working GPU/media backend. When that is not
 * available — CPU-only phones and the x86_64 emulator — the attached photo used to be dropped
 * silently. This gives the chat something to answer from: the text on the page, in Bengali
 * and English. ML Kit and PaddleOCR do not support the Bengali script; Tesseract does.
 *
 * Everything here is Tesseract: one mixed `ben+eng` pass for the page, an `eng` pass to fix the
 * Latin formulas that pass garbles, and a `ben` pass to fix the Bengali words it takes for Latin.
 * Google's ML Kit Latin recogniser was here too and was removed — 12.3 MB of APK for a reader the
 * English model already is.
 */
object Ocr {
  /** Both scripts are read in one pass; the language files ship in assets/tessdata. */
  private const val LANGUAGES = "ben+eng"
  private const val MAX_CHARS = 6000
  private const val TARGET_LONG_SIDE = 2000f

  private val lock = Mutex()
  private var engine: TessBaseAPI? = null

  /** True once the language files are on the phone (they are copied from assets on first use). */
  fun ready(context: Context): Boolean = File(tessDir(context), "ben.traineddata").exists()

  private fun dataDir(context: Context) = File(context.filesDir, "tesseract")
  private fun tessDir(context: Context) = File(dataDir(context), "tessdata")

  /** Copies the trained data out of the APK once. Tesseract needs a real file path. */
  private fun prepare(context: Context): Boolean {
    val dir = tessDir(context).apply { mkdirs() }
    for (name in listOf("ben.traineddata", "eng.traineddata")) {
      val out = File(dir, name)
      if (out.exists() && out.length() > 0) continue
      val ok = runCatching {
        context.assets.open("tessdata/$name").use { input ->
          out.outputStream().use { output -> input.copyTo(output) }
        }
      }.isSuccess
      if (!ok) {
        out.delete()
        android.util.Log.w("Ocr", "Could not copy $name from assets")
        return false
      }
    }
    return true
  }

  /** The text in the picture at [path] (a JPEG in the chat folder), or "" when none was found. */
  /**
   * Developer test only: when set, every picture "reads" as this text, so the model can be tested
   * on a perfectly read page (separates reading mistakes from answering mistakes).
   */
  @Volatile var overrideText: String? = null

  /** Tesseract's own 0-100 confidence in the last page read; -1 when it did not run. */
  @Volatile var lastConfidence: Int = -1
    private set

  /**
   * Where each [Line N] of the last page sits in the photo file that was read (its own pixels).
   * Used to show the model one garbled line up close: it copies a short strip exactly, while a whole
   * page reaches it too small to read a "100°C" that the text reader turned into "100” 0 ”".
   */
  @Volatile var lastLineBoxes: Map<Int, android.graphics.Rect> = emptyMap()
    private set

  // How the last photo was enlarged and framed for reading, to map boxes back to the file.
  private var readScale = 1f
  private var readMargin = 0

  /**
   * Developer test only: read nothing, so the picture goes to the model alone. This separates what
   * the model actually sees (its own vision) from what the phone's text reader supplied, which is
   * the only way to tell whether the OCR pass is helping or quietly doing all the work.
   */
  @Volatile var disabled: Boolean = false

  suspend fun readText(context: Context, path: String): String = lock.withLock {
    if (disabled) return@withLock ""
    lastLineBoxes = emptyMap()
    overrideText?.let { return@withLock numberLines(it.trim()) }
    withContext(Dispatchers.IO) {
      runCatching {
        if (!prepare(context)) return@runCatching ""
        val bitmap = decodeForOcr(File(path)) ?: return@runCatching ""
        val api = engine ?: TessBaseAPI().also { fresh ->
          if (!fresh.init(dataDir(context).absolutePath, LANGUAGES)) {
            android.util.Log.w("Ocr", "Tesseract init failed for $LANGUAGES")
            fresh.recycle()
            return@runCatching ""
          }
          // A whole page has headings, lists and sections; automatic page segmentation reads
          // that better than assuming one uniform block of text.
          fresh.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
          engine = fresh
        }
        api.clear()
        api.setImage(bitmap)
        val plain = api.utF8Text?.trim().orEmpty()
        // Read before the Latin pass consumes the iterator; this is the page's own verdict on how
        // well it could read the print, used to warn instead of answering from a bad scan.
        lastConfidence = runCatching { api.meanConfidence() }.getOrDefault(-1)
        val text = runCatching { latinFromEnglish(context, api, bitmap) }
          .onFailure { android.util.Log.w("Ocr", "Latin re-read failed", it) }
          .getOrNull()?.takeIf { it.isNotBlank() } ?: plain
        bitmap.recycle()
        android.util.Log.i("Ocr", "Read ${text.length} chars from ${File(path).name}")
        // The whole reading, for test runs: the chat keeps only the first 1500 characters of it.
        if (BuildConfig.DEBUG) android.util.Log.d("Ocr", "page:\n$text")
        text.take(MAX_CHARS)
      }.getOrElse {
        android.util.Log.w("Ocr", "OCR failed", it)
        ""
      }
    }
  }

  /**
   * Tesseract's mixed Bengali+English pass misreads Latin formulas on a Bengali page ("CuCl2" came
   * out as "00002", "CO2" as "0০02"). Each script goes to the reader built for it: the page is read
   * a second time with the English-only model, and any word that is not purely Bengali is replaced
   * by what that pass saw in the same place. A rule about scripts, never a list of words.
   * Line breaks follow the mixed pass's layout.
   *
   * This used to be Google's ML Kit Latin recogniser. It cost 12.3 MB of APK for one extra reader
   * and brought nothing the English model does not already do — both are on-device LSTM readers
   * trained on Latin script, and the English data was already shipped. Swapping it removed the
   * whole ML Kit OCR pipeline (`libmlkit_google_ocr_pipeline.so`, 11 MB) and its model assets.
   */
  private fun latinFromEnglish(context: Context, mixed: TessBaseAPI, bitmap: Bitmap): String {
    val reader = english ?: TessBaseAPI().also { fresh ->
      if (!fresh.init(dataDir(context).absolutePath, "eng")) {
        fresh.recycle()
        return ""
      }
      // Words around, since only per-word boxes are used and the whole page is being re-read.
      fresh.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
      english = fresh
    }
    reader.clear()
    reader.setImage(bitmap)
    // Recognition has to be forced before the iterator exists: `resultIterator` is null until the
    // page has actually been read. Calling utF8Text and dropping the result is what makes the
    // per-word boxes available. (The ML Kit pass did not need this — it returned its own boxes.)
    runCatching { reader.utF8Text }
    // Every word box from the English pass, in page order: what each spot on the page reads as in
    // Latin script. The two passes segment differently, so boxes are matched by centre, exactly as
    // the ML Kit pass was.
    val boxes = mutableListOf<Pair<android.graphics.Rect, String>>()
    runCatching {
      val it = reader.resultIterator
      if (it != null) {
        try {
          it.begin()
          do {
            val w = it.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD)?.trim().orEmpty()
            if (w.isNotEmpty()) boxes += it.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_WORD) to w
          } while (it.next(TessBaseAPI.PageIteratorLevel.RIL_WORD))
        } finally {
          it.delete()
        }
      }
    }
    android.util.Log.i("Ocr", "English pass: ${boxes.size} word boxes")
    val word = TessBaseAPI.PageIteratorLevel.RIL_WORD
    val it = mixed.resultIterator ?: return ""
    val out = StringBuilder()
    var swapped = 0
    // One box per line, in the same order as the lines of `out`.
    val lineBoxes = mutableListOf<android.graphics.Rect>()
    try {
      it.begin()
      do {
        val w = it.getUTF8Text(word) ?: continue
        val newLine = it.isAtBeginningOf(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE) && out.isNotEmpty()
        if (newLine) out.append("\n")
        else if (out.isNotEmpty()) out.append(' ')
        var best = w
        // A purely Bengali word (Bengali letters/digits and punctuation) is the mixed pass's job.
        val pureBengali = w.none { c -> c.isLetterOrDigit() && c !in 'ঀ'..'৿' }
        val r = it.getBoundingRect(word)
        if (newLine || lineBoxes.isEmpty()) lineBoxes += android.graphics.Rect(r) else lineBoxes.last().union(r)
        // English words whose centre lies inside this word's box (the two readers split differently).
        val e = boxes.filter { (b, _) -> r.contains(b.centerX(), b.centerY()) }
          .joinToString(" ") { (_, text) -> text }
        // Symbols (→, +, =) belong to no script; the English reader reads them, so its reading wins.
        // Only where the mixed pass saw no Bengali letter (a lone "৯" there is a misread arrow).
        val symbolsOnly = e.isNotBlank() && e.none { c -> c.isLetterOrDigit() } &&
          w.none { c -> c.isLetter() && c in 'ঀ'..'৿' }
        val hasLatinLetter = w.any { c -> c.isLetter() && c.code < 0x250 }
        if (hasLatinLetter && e.isBlank()) {
          // The mixed pass saw Latin letters where the English pass saw no text at all: it is a
          // Bengali word misread as Latin ("কেন" -> "CHA"). Read that spot again in Bengali only.
          // Only for a word that is ALL Latin — a Bengali word with a stray Latin letter in it is
          // the mixed pass's own reading and must not be replaced. Tesseract's English pass covers
          // several words in one box, so `e.isBlank()` also fires on Bengali text it simply did not
          // recognise; the all-Latin test keeps those out.
          val allLatin = w.none { c -> c in 'ঀ'..'৿' }
          if (allLatin) {
            val bn = bengaliWord(context, bitmap, r)
            if (bn.isNotBlank() && bn.any { c -> c in 'ঀ'..'৿' }) { best = bn; swapped++ }
            android.util.Log.d("Ocr", "word '$w' has no English text -> bengali '$bn'")
          }
        } else if (!pureBengali || symbolsOnly) {
          // Only replace when the English reading is a genuinely Latin word. Tesseract's English
          // model segments the page far more coarsely than ML Kit did, so its box often covers
          // several Bengali words and returns nonsense like "APM" — which then overwrote the
          // correct Bengali "বিক্রিয়ায়". Requiring the replacement to have Latin letters AND no
          // Bengali stops that: a reading that cannot be Latin is not used.
          val okEnglish = e.isNotBlank() && e != w &&
            e.none { c -> c in 'ঀ'..'৿' } &&
            e.any { c -> c.isLetter() && c.code < 0x250 }
          if (okEnglish) { best = e; swapped++ }
          android.util.Log.d("Ocr", "word '$w' vs english '$e' -> '$best'")
        }
        out.append(best)
      } while (it.next(word))
    } finally {
      it.delete()
    }
    android.util.Log.i("Ocr", "re-read: $swapped words replaced")
    // The same numbering as numberLines (blank lines are not counted), boxes in the file's pixels.
    val lines = out.toString().split("\n")
    if (lines.size != lineBoxes.size) return numberLines(out.toString().trim())
    // A two-column option grid comes back column by column; put each row back together (PageRows).
    val rows = PageRows.rows(
      lines.indices.filter { i -> lines[i].isNotBlank() }.map { i ->
        val b = lineBoxes[i]
        PageRows.Piece(lines[i], b.left, b.top, b.right, b.bottom)
      },
    )
    // The same numbering as numberLines (blank lines are not counted), boxes in the file's pixels.
    lastLineBoxes = rows.withIndex().associate { (i, b) ->
      i + 1 to android.graphics.Rect(
        ((b.left - readMargin) / readScale).toInt(), ((b.top - readMargin) / readScale).toInt(),
        ((b.right - readMargin) / readScale).toInt(), ((b.bottom - readMargin) / readScale).toInt(),
      )
    }
    return numberLines(rows.joinToString("\n") { it.text }.trim())
  }

  /** The Bengali-only reader, used to re-read one word the mixed pass took for Latin. */
  private var bengali: TessBaseAPI? = null

  /** The English-only reader, used to re-read Latin formulas the mixed pass garbled. */
  private var english: TessBaseAPI? = null

  /** One word box read by the Bengali-only model. */
  private fun bengaliWord(context: Context, bitmap: Bitmap, r: android.graphics.Rect): String {
    val api = bengali ?: TessBaseAPI().also { fresh ->
      if (!fresh.init(dataDir(context).absolutePath, "ben")) { fresh.recycle(); return "" }
      fresh.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_WORD)
      bengali = fresh
    }
    val pad = (r.height() / 4).coerceAtLeast(4)
    val left = (r.left - pad).coerceAtLeast(0)
    val top = (r.top - pad).coerceAtLeast(0)
    val right = (r.right + pad).coerceAtMost(bitmap.width)
    val bottom = (r.bottom + pad).coerceAtMost(bitmap.height)
    val crop = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
    return try {
      api.clear()
      api.setImage(crop)
      api.utF8Text?.trim().orEmpty()
    } finally {
      crop.recycle()
    }
  }

  /**
   * Tags every line of the page with its position: [Line 1], [Line 2], … Printed numbering such as
   * (ii) or 2. is small and every reader tried misread it (ours and banglaocr.com both turned "(ii)"
   * into "(i)"), so the model gets a reliable position for each line as well. Nothing about the
   * line's content is judged; the printed text stays as it was read.
   */
  internal fun numberLines(text: String): String {
    var n = 0
    return text.lines().filter { it.isNotBlank() }.joinToString("\n") { line -> "[Line ${++n}] ${line.trim()}" }
  }

  /**
   * Small photos are enlarged: Tesseract wants the smallest letters around 16–24 pixels.
   * The chat copy is at most 1024 px, so textbook pages need a 1.5–4× upscale.
   */
  private fun decodeForOcr(file: File): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val raw = BitmapFactory.decodeFile(file.path, BitmapFactory.Options()) ?: return null
    val longest = maxOf(raw.width, raw.height)
    val scale = (TARGET_LONG_SIDE / longest).coerceIn(1f, 4f)
    readScale = if (scale <= 1.05f) 1f else scale
    val scaled = if (scale <= 1.05f) raw else Bitmap.createScaledBitmap(
      raw,
      (raw.width * scale).toInt().coerceAtLeast(1),
      (raw.height * scale).toInt().coerceAtLeast(1),
      true,
    ).also { if (it !== raw) raw.recycle() }
    return clean(withMargin(scaled))
  }

  /**
   * A white border around the picture. Tesseract skips text touching the edge of the image
   * (a cropped screenshot lost its whole first line).
   */
  private fun withMargin(src: Bitmap): Bitmap {
    val m = (minOf(src.width, src.height) / 8).coerceIn(24, 120)
    readMargin = m
    val out = Bitmap.createBitmap(src.width + 2 * m, src.height + 2 * m, Bitmap.Config.ARGB_8888)
    Canvas(out).apply {
      drawColor(android.graphics.Color.WHITE)
      drawBitmap(src, m.toFloat(), m.toFloat(), null)
    }
    src.recycle()
    return out
  }

  /** Grey and a little more contrast: Tesseract's binarizer reads an even page better. */
  private fun clean(src: Bitmap): Bitmap {
    val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    val matrix = ColorMatrix().apply { setSaturation(0f) }
    matrix.postConcat(
      ColorMatrix(
        floatArrayOf(
          1.25f, 0f, 0f, 0f, -32f,
          0f, 1.25f, 0f, 0f, -32f,
          0f, 0f, 1.25f, 0f, -32f,
          0f, 0f, 0f, 1f, 0f,
        ),
      ),
    )
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
      colorFilter = ColorMatrixColorFilter(matrix)
    }
    Canvas(out).drawBitmap(src, 0f, 0f, paint)
    if (out !== src) src.recycle()
    return out
  }
}
