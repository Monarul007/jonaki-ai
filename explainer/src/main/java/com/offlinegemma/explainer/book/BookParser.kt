package com.offlinegemma.explainer.book

import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads the library's JSON files. Strict: a field of the wrong type, an unknown block or a page number
 * outside its chapter is an error with a sentence that names the place, never a silent skip — a page
 * that quietly loses a paragraph is worse than one that refuses to open.
 */
object BookParser {

  class BookFormatException(message: String) : IllegalArgumentException(message)

  const val VERSION = 1

  fun library(json: String): List<BookInfo> {
    val root = obj(json, "library.json")
    checkVersion(root, "library.json")
    val arr = root.getArrayOr("books", "library.json")
    val books = (0 until arr.length()).map { info(arr.getJSONObject(it), "library.json book ${it + 1}") }
    val dup = books.groupBy { it.id }.filter { it.value.size > 1 }.keys
    if (dup.isNotEmpty()) fail("library.json: book id used twice: ${dup.joinToString()}")
    return books
  }

  fun book(json: String, info: BookInfo): Book {
    val where = "${info.id}/book.json"
    val root = obj(json, where)
    checkVersion(root, where)
    if (root.optString("id") != info.id) fail("$where: id '${root.optString("id")}' does not match the library's '${info.id}'")
    val arr = root.getArrayOr("chapters", where)
    val chapters = (0 until arr.length()).map { chapter(arr.getJSONObject(it), "$where chapter ${it + 1}") }
    chapters.zipWithNext().forEach { (a, b) ->
      if (b.n <= a.n) fail("$where: chapters out of order (${a.n} then ${b.n})")
      if (b.firstPage <= a.lastPage) fail("$where: chapter ${b.n} starts on page ${b.firstPage}, inside chapter ${a.n}")
    }
    return Book(info, chapters)
  }

  fun page(json: String, where: String): Page {
    val root = obj(json, where)
    val number = root.requireInt("page", where)
    val chapter = root.requireInt("chapter", where)
    val blocks = blocks(root.getArrayOr("blocks", where), where)
    if (blocks.isEmpty()) fail("$where: a page with no blocks")
    return Page(number, chapter, blocks)
  }

  // ---- pieces ----

  private fun info(o: JSONObject, where: String): BookInfo {
    val classes = o.getArrayOr("classes", where).let { a -> (0 until a.length()).map { a.getInt(it) } }
    if (classes.isEmpty() || classes.any { it !in 1..12 }) fail("$where: classes must be 1..12")
    return BookInfo(
      id = o.requireString("id", where).also {
        if (!Regex("[a-z0-9-]+").matches(it)) fail("$where: id '$it' must be lower-case letters, digits and '-'")
      },
      title = o.requireString("title", where),
      titleEn = o.optString("titleEn"),
      classes = classes,
      subject = o.requireString("subject", where),
      subjectEn = o.optString("subjectEn"),
      category = o.requireString("category", where),
      publisher = o.optString("publisher"),
      year = o.optInt("year"),
      cover = o.optString("cover").ifBlank { null },
      note = o.optString("note"),
    )
  }

  private fun chapter(o: JSONObject, where: String): Chapter {
    val pages = o.getArrayOr("pages", where)
    if (pages.length() != 2) fail("$where: 'pages' must be [first, last]")
    val first = pages.getInt(0)
    val last = pages.getInt(1)
    if (first < 1 || last < first) fail("$where: bad page range $first..$last")
    val topicsArr = o.optJSONArray("topics") ?: JSONArray()
    val topics = (0 until topicsArr.length()).map {
      val t = topicsArr.getJSONObject(it)
      val tw = "$where topic ${it + 1}"
      Topic(t.requireString("title", tw), t.requireInt("page", tw), t.optInt("block", 0), t.optInt("level", 1)).also { tp ->
        if (tp.page !in first..last) fail("$tw: page ${tp.page} is outside the chapter ($first..$last)")
        if (tp.block < 0) fail("$tw: negative block index")
      }
    }
    return Chapter(
      n = o.requireInt("n", where),
      title = o.requireString("title", where),
      titleEn = o.optString("titleEn"),
      firstPage = first,
      lastPage = last,
      ready = o.optBoolean("ready", false),
      topics = topics,
    )
  }

  private fun blocks(arr: JSONArray, where: String): List<Block> =
    (0 until arr.length()).map { block(arr.getJSONObject(it), "$where block ${it + 1}") }

  private fun block(o: JSONObject, where: String): Block = when (val t = o.requireString("t", where)) {
    "h1", "h2", "h3" -> Block.Heading(t[1] - '0', o.requireString("text", where))
    "p" -> Block.Para(o.requireString("text", where))
    "list", "ol" -> {
      val a = o.getArrayOr("items", where)
      if (a.length() == 0) fail("$where: a list with no items")
      Block.ListBlock((0 until a.length()).map { a.getString(it) }, ordered = t == "ol" || o.optBoolean("ordered", false))
    }
    "box" -> Block.Box(
      kind = o.requireString("kind", where).also { if (it !in BOX_KINDS) fail("$where: unknown box kind '$it'") },
      title = o.optString("title"),
      blocks = blocks(o.getArrayOr("blocks", where), where).also { if (it.isEmpty()) fail("$where: an empty box") },
    )
    "fig" -> Block.Figure(
      src = o.requireString("src", where).also {
        if (".." in it || it.startsWith("/")) fail("$where: figure path '$it' must stay inside the book")
      },
      caption = o.optString("caption"),
      width = o.optDouble("w", 1.0).toFloat().also { if (it !in 0.2f..1f) fail("$where: figure width $it is outside 0.2..1") },
    )
    "table" -> {
      val a = o.getArrayOr("rows", where)
      val rows = (0 until a.length()).map { r -> a.getJSONArray(r).let { row -> (0 until row.length()).map { row.getString(it) } } }
      if (rows.isEmpty() || rows.any { it.isEmpty() }) fail("$where: a table needs rows with cells")
      Block.Table(rows, o.optBoolean("header", true))
    }
    "eq" -> Block.Equation(o.requireString("text", where))
    else -> fail("$where: unknown block type '$t'")
  }

  /** The kinds of printed box the reader knows how to draw. */
  val BOX_KINDS = setOf("outcomes", "activity", "experiment", "info", "note", "example", "exercise")

  // ---- helpers ----

  private fun obj(json: String, where: String): JSONObject =
    runCatching { JSONObject(json) }.getOrElse { fail("$where: not valid JSON (${it.message})") }

  private fun checkVersion(o: JSONObject, where: String) {
    val v = o.optInt("version", -1)
    if (v != VERSION) fail("$where: format version $v, this app reads version $VERSION")
  }

  private fun JSONObject.requireString(key: String, where: String): String {
    val v = opt(key)
    if (v !is String || v.isBlank()) fail("$where: '$key' must be a non-empty text")
    return v
  }

  private fun JSONObject.requireInt(key: String, where: String): Int {
    val v = opt(key)
    if (v !is Int) fail("$where: '$key' must be a whole number")
    return v
  }

  private fun JSONObject.getArrayOr(key: String, where: String): JSONArray =
    optJSONArray(key) ?: fail("$where: '$key' must be a list")

  private fun fail(msg: String): Nothing = throw BookFormatException(msg)
}
