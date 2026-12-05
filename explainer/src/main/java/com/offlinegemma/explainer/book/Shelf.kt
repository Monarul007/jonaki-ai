package com.offlinegemma.explainer.book

/** The shelf's filters. Pure, so what "class 9" or a search matches is tested, not eyeballed. */
data class ShelfFilter(
  val classLevel: Int? = null,
  val subject: String? = null,
  val category: String? = null,
  val query: String = "",
) {
  fun matches(b: BookInfo): Boolean {
    if (classLevel != null && classLevel !in b.classes) return false
    if (subject != null && b.subject != subject) return false
    if (category != null && b.category != category) return false
    val q = query.trim()
    if (q.isEmpty()) return true
    val hay = listOf(b.title, b.titleEn, b.subject, b.subjectEn, b.publisher, b.note).joinToString(" ")
    return q.split(Regex("\\s+")).all { hay.contains(it, ignoreCase = true) }
  }

  val isEmpty: Boolean get() = classLevel == null && subject == null && category == null && query.isBlank()
}

object Shelf {
  fun filter(books: List<BookInfo>, f: ShelfFilter) = books.filter(f::matches)

  /** The choices each filter offers: only values some book actually has. */
  fun classes(books: List<BookInfo>) = books.flatMap { it.classes }.distinct().sorted()
  fun subjects(books: List<BookInfo>) = books.map { it.subject }.distinct().sorted()
  fun categories(books: List<BookInfo>) = books.map { it.category }.distinct().sorted()

  /** How a category is named on screen. */
  fun categoryLabel(c: String) = when (c) {
    "textbook" -> "পাঠ্যবই"
    "guide" -> "সহায়িকা"
    "reference" -> "রেফারেন্স"
    else -> c
  }

  private val BN = "০১২৩৪৫৬৭৮৯"

  /** 17 -> "১৭". */
  fun bn(n: Int): String = n.toString().map { if (it in '0'..'9') BN[it - '0'] else it }.joinToString("")

  /** [9, 10] -> "নবম-দশম শ্রেণি". */
  fun classLabel(classes: List<Int>): String {
    val names = classes.sorted().map { CLASS_NAMES.getOrElse(it) { bn(it) } }
    return when (names.size) {
      0 -> ""
      1 -> "${names[0]} শ্রেণি"
      else -> "${names.first()}-${names.last()} শ্রেণি"
    }
  }

  private val CLASS_NAMES = mapOf(
    1 to "প্রথম", 2 to "দ্বিতীয়", 3 to "তৃতীয়", 4 to "চতুর্থ", 5 to "পঞ্চম", 6 to "ষষ্ঠ",
    7 to "সপ্তম", 8 to "অষ্টম", 9 to "নবম", 10 to "দশম", 11 to "একাদশ", 12 to "দ্বাদশ",
  )
}
