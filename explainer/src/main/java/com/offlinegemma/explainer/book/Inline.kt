package com.offlinegemma.explainer.book

/**
 * The small markup inside a book's text: `KMnO_{4}` (lowered), `x^{2}` (raised), `**word**` (bold).
 * Anything else is plain text. Pure, so the rules are tested without a phone; the screen turns the
 * runs into styled text.
 */
object Inline {
  enum class Style { PLAIN, SUB, SUP, BOLD }

  data class Run(val text: String, val style: Style)

  fun parse(s: String): List<Run> {
    val out = mutableListOf<Run>()
    val buf = StringBuilder()
    fun flush(style: Style = Style.PLAIN) {
      if (buf.isNotEmpty()) out.add(Run(buf.toString(), style))
      buf.clear()
    }
    var i = 0
    while (i < s.length) {
      val c = s[i]
      if ((c == '_' || c == '^') && i + 1 < s.length && s[i + 1] == '{') {
        val end = s.indexOf('}', i + 2)
        if (end > i + 2) {
          flush()
          out.add(Run(s.substring(i + 2, end), if (c == '_') Style.SUB else Style.SUP))
          i = end + 1
          continue
        }
      }
      if (c == '*' && s.startsWith("**", i)) {
        val end = s.indexOf("**", i + 2)
        if (end > i + 2) {
          flush()
          out.add(Run(s.substring(i + 2, end), Style.BOLD))
          i = end + 2
          continue
        }
      }
      buf.append(c)
      i++
    }
    flush()
    return out
  }

  /** The text without markup, for search and for handing a passage to the explainer. */
  fun plain(s: String): String = parse(s).joinToString("") { it.text }
}
