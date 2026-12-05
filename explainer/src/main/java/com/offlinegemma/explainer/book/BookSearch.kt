package com.offlinegemma.explainer.book

/**
 * Finds the book passage a free question is about, so a lesson asked from "explain anything" still
 * stands on the textbook's own words. Plain word matching: no subject lists, no fixed phrases.
 */
object BookSearch {

  /** One readable passage: a paragraph (or list, box, table) with the heading it sits under. */
  data class Passage(
    val bookId: String,
    val bookTitle: String,
    val chapter: Int,
    val page: Int,
    val block: Int,
    val heading: String,
    val text: String,
    /** A picture on the same page, "fig/p046_1.webp", if there is one. */
    val picture: String?,
    val pictureCaption: String,
  )

  data class Hit(val passage: Passage, val score: Double)

  /** Every passage of a chapter, in reading order. */
  fun passages(bookId: String, bookTitle: String, text: ChapterText): List<Passage> {
    val out = mutableListOf<Passage>()
    var heading = text.chapter.title
    for (p in text.pages) {
      val fig = figures(p.blocks).firstOrNull()
      p.blocks.forEachIndexed { i, b ->
        if (b is Block.Heading) { heading = Inline.plain(b.text); return@forEachIndexed }
        val t = BlockText.of(b).trim()
        if (t.length >= 20) out += Passage(bookId, bookTitle, text.chapter.n, p.number, i, heading, t, fig?.src, fig?.caption.orEmpty())
      }
    }
    return out
  }

  /** The passages that best match [query], best first. */
  fun search(passages: List<Passage>, query: String, limit: Int = 3): List<Hit> {
    val q = words(query).distinct()
    if (q.isEmpty()) return emptyList()
    return passages.map { p ->
      val head = words(p.heading)
      val body = words(p.text)
      var score = 0.0
      for (w in q) {
        if (head.any { matches(it, w) }) score += 2.0
        val n = body.count { matches(it, w) }
        if (n > 0) score += 1.0 + minOf(n - 1, 3) * 0.25
      }
      Hit(p, score / q.size)
    }.filter { it.score >= 0.5 }.sortedByDescending { it.score }.take(limit)
  }

  /** Words of 2+ letters, lower-case. Bengali vowel signs stay inside their word. */
  fun words(s: String): List<String> =
    Regex("""[\p{L}\p{M}\p{N}]{2,}""").findAll(Inline.plain(s).lowercase()).map { it.value }.filter { it !in SMALL }.toList()

  /** Same word, allowing a short ending: Bengali adds -এর, -কে, -গুলো; English adds -s, -ed. */
  internal fun matches(word: String, query: String): Boolean {
    if (word == query) return true
    val stem = if (query.length >= 5) query.dropLast(minOf(2, query.length - 3)) else query
    return query.length >= 3 && word.startsWith(stem) && word.length - stem.length <= 4
  }

  /** Words too common to say what a question is about (grammar only, in both languages). */
  private val SMALL = setOf(
    "কী", "কি", "কেন", "কীভাবে", "কাকে", "বলে", "এবং", "ও", "করে", "হয়", "একটি", "এই", "সেই", "যে", "থেকে",
    "the", "and", "what", "why", "how", "is", "are", "of", "to", "in", "a", "an", "explain", "about",
    "বুঝিয়ে", "দাও", "ব্যাখ্যা", "করো",
  )

  private fun figures(blocks: List<Block>): List<Block.Figure> = blocks.flatMap {
    when (it) {
      is Block.Figure -> listOf(it)
      is Block.Box -> figures(it.blocks)
      else -> emptyList()
    }
  }
}

/** A block as plain text, to hand to the explainer or to search. */
object BlockText {
  fun of(b: Block): String = when (b) {
    is Block.Heading -> Inline.plain(b.text)
    is Block.Para -> Inline.plain(b.text)
    is Block.ListBlock -> b.items.joinToString("\n") { "• " + Inline.plain(it) }
    is Block.Box -> (listOf(Inline.plain(b.title)) + b.blocks.map(::of)).filter { it.isNotBlank() }.joinToString("\n")
    is Block.Figure -> Inline.plain(b.caption)
    is Block.Table -> b.rows.joinToString("\n") { row -> row.joinToString(" | ") { Inline.plain(it) } }
    is Block.Equation -> Inline.plain(b.text)
  }
}
