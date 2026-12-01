package com.offlinegemma.app

import android.content.Context
import android.net.Uri
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * The student's own study files: notes, books or papers they add on the phone. Each one is read to
 * text once, cut into short passages, and saved in the app's private folder; [Knowledge] searches
 * them together with the study pack. Nothing here trains the model: the right passages are found
 * for each question and handed to it, like the pack's.
 */
object MyFiles {
  /** Shown as the passage's source, so an answer can say where a fact came from. */
  const val SOURCE = "my files"

  /** About a paragraph: long enough to hold a fact with its context, short enough that a few fit. */
  private const val PASSAGE_CHARS = 700

  /**
   * Limits for one file. A whole textbook fits (a 500-page book is ~1.5 M characters); past that the
   * phone spends minutes reading and indexing, and the study search slows for every question.
   */
  const val MAX_FILE_BYTES = 200L * 1024 * 1024
  const val MAX_PAGES = 1000
  const val MAX_CHARS = 3_000_000

  /** [note]: set right after adding when only part of the file was kept. */
  data class Info(val id: String, val name: String, val passages: Int, val chars: Int, val added: Long, val note: String = "")

  private fun dir(context: Context) = File(context.filesDir, "my_study").apply { mkdirs() }

  private fun files(context: Context) =
    dir(context).listFiles { f -> f.isFile && f.name.endsWith(".json") }?.toList().orEmpty()

  fun count(context: Context) = files(context).size

  /** Changes whenever a file is added or removed, so the search and the meaning index refresh. */
  fun stamp(context: Context): Long =
    files(context).fold(0L) { acc, f -> acc * 31 + f.name.hashCode() * 7L + f.length() + f.lastModified() }

  fun list(context: Context): List<Info> = files(context).mapNotNull { f ->
    runCatching {
      val o = JSONObject(f.readText())
      val chunks = o.getJSONArray("chunks")
      Info(
        f.nameWithoutExtension, o.optString("name", "File"), chunks.length(),
        (0 until chunks.length()).sumOf { chunks.getString(it).length }, o.optLong("added"),
      )
    }.getOrNull()
  }.sortedByDescending { it.added }

  fun passages(context: Context): List<Knowledge.Passage> = files(context).flatMap { f ->
    runCatching {
      val o = JSONObject(f.readText())
      val name = o.optString("name", "File")
      val chunks = o.getJSONArray("chunks")
      (0 until chunks.length()).map { Knowledge.Passage(SOURCE, name, chunks.getString(it)) }
    }.getOrDefault(emptyList())
  }

  /**
   * Reads [uri] (PDF, Word, PowerPoint, Excel, text…) and keeps its text as study passages.
   * Returns the saved file, or null with a reason when it has no readable text.
   */
  fun add(context: Context, uri: Uri, onProgress: (String) -> Unit = {}): Result<Info> = runCatching {
    val name = Attachments.displayName(context, uri)
    val tmp = File(context.cacheDir, "study-import-${System.nanoTime()}")
    try {
      onProgress("Copying $name…")
      context.contentResolver.openInputStream(uri)!!.use { input -> tmp.outputStream().use { input.copyTo(it) } }
      require(tmp.length() <= MAX_FILE_BYTES) {
        "$name is ${formatBytes(tmp.length())}; files up to ${formatBytes(MAX_FILE_BYTES)} can be added."
      }
      val mime = context.contentResolver.getType(uri)
      val isPdf = name.endsWith(".pdf", ignoreCase = true) || mime == "application/pdf"
      var cutNote = ""
      val text = if (isPdf) {
        val (t, total) = Attachments.pdfPages(context, tmp, MAX_PAGES) { done, of ->
          if (done == 1 || done % 5 == 0 || done == of) onProgress("Reading $name: page $done of $of")
        }
        if (total > MAX_PAGES) cutNote = " Only the first $MAX_PAGES of its $total pages were added."
        t
      } else {
        onProgress("Reading $name…")
        Attachments.extractText(context, tmp, name, mime)
      }
      val plain = text.replace(Regex("\\[page \\d+/\\d+]"), "").trim()
      require(plain.length >= 20) {
        if (isPdf) "$name has no text in it: it is probably scanned pictures of pages, which can't be added yet."
        else "No readable text in $name."
      }
      val kept = if (text.length > MAX_CHARS) {
        cutNote += " It was cut to its first ${MAX_CHARS / 1000}k characters."
        text.take(MAX_CHARS)
      } else text
      onProgress("Saving $name…")
      val chunks = split(kept)
      require(chunks.isNotEmpty()) { "No readable text in $name." }
      val id = "f" + System.currentTimeMillis().toString(36) + (0..999).random()
      val added = System.currentTimeMillis()
      File(dir(context), "$id.json").writeText(
        JSONObject().put("name", name).put("added", added).put("chunks", JSONArray(chunks)).toString(),
      )
      Info(id, name, chunks.size, chunks.sumOf { it.length }, added, cutNote.trim())
    } finally {
      tmp.delete()
    }
  }

  fun remove(context: Context, id: String) {
    File(dir(context), "$id.json").delete()
  }

  /**
   * Cuts text into passages of about [PASSAGE_CHARS], at paragraph ends where it can, then at
   * sentence ends, so a fact is not split across two passages more often than it has to be.
   */
  internal fun split(text: String): List<String> {
    val paragraphs = text.replace("﻿", "").replace("\r", "").split(Regex("\n\\s*\n|\n(?=\\[(?:slide|sheet|page) )"))
      .map { it.replace(Regex("[ \t]+"), " ").trim() }.filter { it.isNotBlank() }
    val out = ArrayList<String>()
    val cur = StringBuilder()
    fun flush() { if (cur.isNotBlank()) out.add(cur.toString().trim()); cur.setLength(0) }
    for (p in paragraphs) {
      val pieces = if (p.length <= PASSAGE_CHARS) listOf(p)
        else p.split(Regex("(?<=[.!?।])\\s+")).flatMap { s -> s.chunked(PASSAGE_CHARS) }
      for (piece in pieces) {
        if (cur.isNotEmpty() && cur.length + piece.length + 1 > PASSAGE_CHARS) flush()
        if (cur.isNotEmpty()) cur.append('\n')
        cur.append(piece)
      }
    }
    flush()
    return out.filter { it.length >= 20 }
  }
}
