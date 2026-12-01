package com.offlinegemma.app

/**
 * Puts a two-column option grid back together, row by row, from where each line sits on the page.
 *
 * Measured on the phone (bn_exam, 2026-12-01): Tesseract read the left column of every question's
 * options first and the right column as separate scraps after the last question —
 *   "২. 235U এর নিউট্রন সংখ্যা কত? / ক) ৯২ / গ)২৩৫ / … / (ঘ / ১৪৩ / ৩২৭ / …"
 * so question 2 reached the model without its right answer (খ) ১৪৩, and it answered 235.
 *
 * Only a line that jumps back UP the page and is short (an option, a label) joins an earlier row it
 * sits beside. A second column of prose has long lines, so an article is never woven line by line.
 * Layout only: nothing about what the lines say.
 */
object PageRows {
  /** A line as read: its text and its box (left, top, right, bottom) in page pixels. */
  data class Piece(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val height get() = bottom - top
  }

  /** Longest line that may be moved beside another one. Options and labels are short; prose is not. */
  const val SHORT = 30

  fun rows(lines: List<Piece>): List<Piece> {
    val rows = mutableListOf<MutableList<Piece>>()
    var lowest = Int.MIN_VALUE
    var laterColumn = false
    for (p in lines) {
      // Reading order moving back up the page means a new column began; it lasts to the end, down
      // to the last row of the grid.
      if (p.bottom < lowest) laterColumn = true
      val home = if (laterColumn && p.text.trim().length <= SHORT) {
        rows.lastOrNull { row -> row.all { beside(it, p) } && row.any { sameRow(it, p) } }
      } else null
      if (home != null) home += p else rows += mutableListOf(p)
      lowest = maxOf(lowest, p.bottom)
    }
    return rows.map { row ->
      val sorted = row.sortedBy { it.left }
      Piece(
        sorted.joinToString(" ") { label(it.text.trim()) },
        sorted.minOf { it.left }, sorted.minOf { it.top }, sorted.maxOf { it.right }, sorted.maxOf { it.bottom },
      )
    }
  }

  /** Half the shorter line's height is shared: the two lines are on one printed row. */
  private fun sameRow(a: Piece, b: Piece): Boolean {
    val shared = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
    return shared * 2 >= minOf(a.height, b.height) && shared > 0
  }

  /** Side by side, not on top of each other. */
  private fun beside(a: Piece, b: Piece) = b.left >= a.right || b.right <= a.left

  /** A label the reader cut off from its bracket ("(ঘ", "খ") is written whole: "(ঘ)". */
  private fun label(s: String): String =
    if (BARE_LABEL.matches(s)) "(" + s.trim('(', ')') + ")" else s

  private val BARE_LABEL = Regex("""\(?[কখগঘ]\)?""")
}
