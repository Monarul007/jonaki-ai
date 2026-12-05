package com.offlinegemma.explainer.book

import com.offlinegemma.explainer.book.Inline.Run
import com.offlinegemma.explainer.book.Inline.Style
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InlineAndShelfTest {

  @Test fun subscriptsSuperscriptsAndBold() {
    assertEquals(
      listOf(Run("KMnO", Style.PLAIN), Run("4", Style.SUB), Run(" + x", Style.PLAIN), Run("2", Style.SUP)),
      Inline.parse("KMnO_{4} + x^{2}"),
    )
    assertEquals(listOf(Run("সংজ্ঞা", Style.BOLD), Run(" বাকি", Style.PLAIN)), Inline.parse("**সংজ্ঞা** বাকি"))
    assertEquals(listOf(Run("10", Style.PLAIN), Run("-19", Style.SUP)), Inline.parse("10^{-19}"))
  }

  @Test fun unfinishedMarkupStaysPlainText() {
    assertEquals(listOf(Run("a_{4 and **b", Style.PLAIN)), Inline.parse("a_{4 and **b"))
    assertEquals(listOf(Run("x_{}", Style.PLAIN)), Inline.parse("x_{}"))
    assertEquals(emptyList<Run>(), Inline.parse(""))
  }

  @Test fun plainDropsTheMarks() {
    assertEquals("H2SO4 সংজ্ঞা", Inline.plain("H_{2}SO_{4} **সংজ্ঞা**"))
  }

  private fun book(id: String, classes: List<Int>, subject: String, category: String = "textbook", title: String = id) =
    BookInfo(id, title, "", classes, subject, "", category, "", 2026, null)

  private val books = listOf(
    book("chem", listOf(9, 10), "রসায়ন", title = "রসায়ন"),
    book("phys", listOf(9, 10), "পদার্থবিজ্ঞান"),
    book("math8", listOf(8), "গণিত", category = "guide"),
  )

  @Test fun filtersByClassSubjectCategoryAndWords() {
    assertEquals(listOf("chem", "phys"), Shelf.filter(books, ShelfFilter(classLevel = 9)).map { it.id })
    assertEquals(listOf("math8"), Shelf.filter(books, ShelfFilter(category = "guide")).map { it.id })
    assertEquals(listOf("chem"), Shelf.filter(books, ShelfFilter(subject = "রসায়ন", classLevel = 10)).map { it.id })
    assertEquals(listOf("chem"), Shelf.filter(books, ShelfFilter(query = "  রসায়ন ")).map { it.id })
    assertEquals(emptyList<String>(), Shelf.filter(books, ShelfFilter(classLevel = 8, subject = "রসায়ন")).map { it.id })
    assertTrue(ShelfFilter().isEmpty)
    assertFalse(ShelfFilter(query = "x").isEmpty)
  }

  @Test fun filterChoicesComeFromTheBooks() {
    assertEquals(listOf(8, 9, 10), Shelf.classes(books))
    assertEquals(listOf("guide", "textbook"), Shelf.categories(books))
  }

  @Test fun bengaliLabels() {
    assertEquals("১৭", Shelf.bn(17))
    assertEquals("নবম-দশম শ্রেণি", Shelf.classLabel(listOf(10, 9)))
    assertEquals("অষ্টম শ্রেণি", Shelf.classLabel(listOf(8)))
    assertEquals("পাঠ্যবই", Shelf.categoryLabel("textbook"))
  }
}
