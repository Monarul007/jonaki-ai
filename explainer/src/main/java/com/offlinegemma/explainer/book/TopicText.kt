package com.offlinegemma.explainer.book

/**
 * A whole topic of a chapter (a section such as "৪.৩", with its sub-sections), cut into a few pieces a
 * small model can explain one at a time. Structure only: headings and block types decide everything.
 */
object TopicText {

  /** One block of the chapter, in reading order. */
  data class At(val page: Int, val index: Int, val block: Block)

  /** A piece of the topic: one sub-section, or one slice of a long section. [figure] is its first picture. */
  data class Piece(val title: String, val text: String, val figure: Block.Figure?)

  /**
   * The topic: its heading text, the rows it spans in [flat] ([from] until [to]), its pages, and pieces.
   */
  data class Topic(val title: String, val from: Int, val to: Int, val firstPage: Int, val lastPage: Int, val pieces: List<Piece>)

  /** About what one scene's prompt can carry. */
  const val PIECE_CHARS = 1400
  /** More pieces than this are merged, so a lesson stays a few minutes long. */
  const val MAX_PIECES = 5
  /** A lead-in shorter than this (before the first sub-section) is folded into the next piece. */
  private const val MIN_LEAD = 120

  fun flat(text: ChapterText): List<At> = text.pages.flatMap { p -> p.blocks.mapIndexed { i, b -> At(p.number, i, b) } }

  /**
   * The topic that row [at] belongs to: the section heading (level 2) at or above it, up to the next
   * section or chapter heading. Rows before the first section are the chapter's opening, titled
   * [chapterTitle].
   */
  fun around(flat: List<At>, at: Int, chapterTitle: String): Topic? {
    if (flat.isEmpty()) return null
    val i = at.coerceIn(0, flat.lastIndex)
    val head = (i downTo 0).firstOrNull { k -> (flat[k].block as? Block.Heading)?.level?.let { it <= 2 } == true }
    val headBlock = head?.let { flat[it].block as Block.Heading }
    val isSection = headBlock != null && headBlock.level == 2
    val from = if (isSection) head!! else 0
    val end = ((from + 1)..flat.lastIndex).firstOrNull { k ->
      (flat[k].block as? Block.Heading)?.level?.let { if (isSection) it <= 2 else it == 2 } == true
    } ?: flat.size
    val title = if (isSection) Inline.plain(headBlock!!.text) else chapterTitle
    val pieces = pieces(flat.subList(from, end), title)
    if (pieces.isEmpty()) return null
    return Topic(title, from, end, flat[from].page, flat[end - 1].page, pieces)
  }

  /** Split a topic's rows at its sub-section headings; slice a long piece; merge down to [MAX_PIECES]. */
  internal fun pieces(rows: List<At>, title: String): List<Piece> {
    val raw = mutableListOf<Piece>()
    var name = short(title)
    val text = StringBuilder()
    var fig: Block.Figure? = null
    var inSub = false
    fun flush() {
      val t = text.toString().trim()
      if (t.isNotEmpty()) raw += Piece(name, t, fig)
      text.clear(); fig = null
    }
    for (r in rows) {
      val b = r.block
      if (b is Block.Heading) {
        if (b.level >= 3) {
          // A short lead-in stays with the first sub-section instead of making a scene of its own.
          if (text.length >= MIN_LEAD || inSub) flush()
          name = short(Inline.plain(b.text))
          inSub = true
        }
        continue
      }
      if (fig == null) fig = firstFigure(b)
      if (b is Block.Figure) continue
      val s = BlockText.of(b).trim()
      if (s.isNotEmpty()) text.append(s).append('\n')
    }
    flush()
    val sliced = raw.flatMap(::slice)
    return merge(sliced)
  }

  /** A scene title without the English name the book adds in brackets: "৪.৩ বল (Force)" -> "৪.৩ বল". */
  internal fun short(title: String): String =
    title.replace(Regex("""\s*\([A-Za-z][^()]*\)\s*$"""), "").ifBlank { title }

  private fun firstFigure(b: Block): Block.Figure? = when (b) {
    is Block.Figure -> b
    is Block.Box -> b.blocks.firstNotNullOfOrNull(::firstFigure)
    else -> null
  }

  /** A piece too long for one scene becomes two or three, cut at line ends. */
  private fun slice(p: Piece): List<Piece> {
    if (p.text.length <= PIECE_CHARS) return listOf(p)
    val n = minOf(3, (p.text.length + PIECE_CHARS - 1) / PIECE_CHARS)
    val lines = p.text.lines().filter { it.isNotBlank() }
    val target = p.text.length / n
    val out = mutableListOf<StringBuilder>(StringBuilder())
    for (l in lines) {
      if (out.last().length >= target && out.size < n) out += StringBuilder()
      out.last().append(l).append('\n')
    }
    return out.mapIndexed { k, sb ->
      Piece(if (out.size > 1) "${p.title} (${Shelf.bn(k + 1)})" else p.title, sb.toString().trim(), if (k == 0) p.figure else null)
    }
  }

  /** Neighbouring pieces are joined until at most [MAX_PIECES] are left; each keeps its share of room. */
  private fun merge(ps: List<Piece>): List<Piece> {
    if (ps.size <= MAX_PIECES) return ps
    val groups = List(MAX_PIECES) { g -> ps.subList(g * ps.size / MAX_PIECES, (g + 1) * ps.size / MAX_PIECES) }
    return groups.filter { it.isNotEmpty() }.map { g ->
      if (g.size == 1) g[0] else Piece(
        g.joinToString(" · ") { it.title },
        g.joinToString("\n") { it.text.take(PIECE_CHARS / g.size) },
        g.firstNotNullOfOrNull { it.figure },
      )
    }
  }
}
