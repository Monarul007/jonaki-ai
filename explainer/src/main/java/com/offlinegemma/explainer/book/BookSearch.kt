package com.offlinegemma.explainer.book

import kotlin.math.ln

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

  /**
   * The passages that best match [query], best first. A passage must cover most of what the question is
   * about, weighing rare words more than common ones: "how does photosynthesis work" must not land on a
   * passage about "work" because "photosynthesis" is in no book. Then nothing matches, and the lesson is
   * written without a book passage.
   */
  fun search(passages: List<Passage>, query: String, limit: Int = 3): List<Hit> {
    val q = words(query).distinct()
    if (q.isEmpty()) return emptyList()
    val split = passages.map { words(it.heading) to words(it.text) }
    // How many passages each question word appears in; a word in none is the most telling of all.
    val n = passages.size.toDouble()
    val weight = q.associateWith { w ->
      val df = split.count { (h, b) -> h.any { matches(it, w) } || b.any { matches(it, w) } }
      ln((n + 1) / (df + 1)) + 1.0
    }
    val total = weight.values.sum()
    return passages.indices.map { k ->
      val (head, body) = split[k]
      var score = 0.0
      var covered = 0.0
      for (w in q) {
        val inHead = head.any { matches(it, w) }
        val c = body.count { matches(it, w) }
        if (inHead) score += 2.0
        if (c > 0) score += 1.0 + minOf(c - 1, 3) * 0.25
        if (inHead || c > 0) covered += weight.getValue(w)
      }
      Triple(passages[k], score / q.size, covered / total)
    }.filter { (_, score, cover) -> score >= 0.5 && cover >= MIN_COVER }
      .map { (p, score, cover) -> Hit(p, score * cover) }
      .sortedByDescending { it.score }.take(limit)
  }

  /** Share of the question's weight a passage must cover to count as about the same thing. */
  private const val MIN_COVER = 0.6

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
    "does", "do", "did", "can", "which", "when", "where", "who", "it", "its", "this", "that", "for", "on", "with", "me", "tell",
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
