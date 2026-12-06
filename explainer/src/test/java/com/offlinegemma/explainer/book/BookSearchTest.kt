package com.offlinegemma.explainer.book

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BookSearchTest {

  @Test fun wordEndingsStillMatch() {
    assertTrue(BookSearch.matches("ইলেকট্রনের", "ইলেকট্রন"))
    assertTrue(BookSearch.matches("isotopes", "isotope"))
    assertTrue(!BookSearch.matches("ইলেকট্রন", "ই"))
  }

  /** The real book: a free question lands on the passage that answers it. */
  @Test fun findsThePassageInTheBundledBook() {
    val root = File("src/main/assets/books")
    val info = BookParser.library(File(root, "library.json").readText()).first()
    val dir = File(root, info.id)
    val book = BookParser.book(File(dir, "book.json").readText(), info)
    val passages = book.chapters.filter { it.ready }.flatMap { ch ->
      val pages = ch.pages.map { BookParser.page(File(dir, "pages/p%03d.json".format(it)).readText(), "p$it") }
      BookSearch.passages(info.id, info.title, ChapterText(ch, pages))
    }
    assertTrue(passages.size > 50)
    val diffusion = BookSearch.search(passages, "ব্যাপন কাকে বলে?").first().passage
    assertEquals(2, diffusion.chapter)
    val isotope = BookSearch.search(passages, "আইসোটোপ কী").first().passage
    assertEquals(3, isotope.chapter)
    assertTrue(isotope.text, "আইসোটোপ" in isotope.text || "আইসোটোপ" in isotope.heading)
    assertEquals(emptyList<BookSearch.Hit>(), BookSearch.search(passages, "কী কেন"))
  }

  /** Every bundled book: a question about something in no book finds nothing, not a passage sharing one word. */
  @Test fun aQuestionOutsideTheBooksMatchesNothing() {
    val root = File("src/main/assets/books")
    val passages = BookParser.library(File(root, "library.json").readText()).flatMap { info ->
      val dir = File(root, info.id)
      val book = BookParser.book(File(dir, "book.json").readText(), info)
      book.chapters.filter { it.ready }.flatMap { ch ->
        val pages = ch.pages.map { BookParser.page(File(dir, "pages/p%03d.json".format(it)).readText(), "p$it") }
        BookSearch.passages(info.id, info.title, ChapterText(ch, pages))
      }
    }
    assertEquals(emptyList<BookSearch.Hit>(), BookSearch.search(passages, "How does photosynthesis work"))
    assertEquals(emptyList<BookSearch.Hit>(), BookSearch.search(passages, "Explain the causes of the French revolution"))
    // English terms the books print in brackets still find their passage
    assertTrue(BookSearch.search(passages, "What is diffusion").first().passage.text.isNotBlank())
    assertTrue(BookSearch.search(passages, "work power and energy").isNotEmpty())
  }
}
