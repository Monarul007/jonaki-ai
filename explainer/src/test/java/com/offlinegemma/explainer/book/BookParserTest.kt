package com.offlinegemma.explainer.book

import com.offlinegemma.explainer.book.BookParser.BookFormatException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BookParserTest {

  private val lib = """
    {"version": 1, "books": [{"id": "chem-9", "title": "রসায়ন", "classes": [9, 10],
      "subject": "রসায়ন", "category": "textbook", "cover": "chem-9/cover.webp"}]}
  """

  private val info get() = BookParser.library(lib).single()

  private fun expectError(part: String, block: () -> Unit) {
    try {
      block()
      fail("expected an error mentioning '$part'")
    } catch (e: BookFormatException) {
      assertTrue("'${e.message}' should mention '$part'", e.message!!.contains(part))
    }
  }

  @Test fun readsTheLibrary() {
    val b = info
    assertEquals("chem-9", b.id)
    assertEquals(listOf(9, 10), b.classes)
    assertEquals("chem-9/cover.webp", b.cover)
  }

  @Test fun libraryRejectsBadIdsClassesVersionsAndRepeats() {
    expectError("lower-case") { BookParser.library(lib.replace("\"chem-9\"", "\"Chem 9\"")) }
    expectError("classes") { BookParser.library(lib.replace("[9, 10]", "[13]")) }
    expectError("version") { BookParser.library(lib.replace("\"version\": 1", "\"version\": 2")) }
    expectError("not valid JSON") { BookParser.library("{") }
    val twice = """{"version": 1, "books": [
      {"id": "a", "title": "x", "classes": [9], "subject": "s", "category": "c"},
      {"id": "a", "title": "y", "classes": [9], "subject": "s", "category": "c"}]}"""
    expectError("used twice") { BookParser.library(twice) }
  }

  private fun bookJson(chapters: String) = """{"version": 1, "id": "chem-9", "chapters": [$chapters]}"""

  @Test fun readsChaptersAndTopics() {
    val book = BookParser.book(
      bookJson(
        """{"n": 1, "title": "এক", "pages": [1, 16]},
           {"n": 2, "title": "দুই", "pages": [17, 34], "ready": true,
            "topics": [{"title": "২.১", "page": 18, "block": 2, "level": 1}]}""",
      ),
      info,
    )
    assertEquals(2, book.chapters.size)
    assertFalse(book.chapters[0].ready)
    assertTrue(book.chapters[1].ready)
    assertEquals(17..34, book.chapters[1].pages)
    assertEquals(Topic("২.১", 18, 2, 1), book.chapters[1].topics.single())
  }

  @Test fun bookRejectsOverlapsOrderAndStrayTopics() {
    expectError("inside chapter 1") {
      BookParser.book(bookJson("""{"n": 1, "title": "a", "pages": [1, 20]}, {"n": 2, "title": "b", "pages": [20, 30]}"""), info)
    }
    expectError("out of order") {
      BookParser.book(bookJson("""{"n": 2, "title": "a", "pages": [1, 5]}, {"n": 1, "title": "b", "pages": [6, 9]}"""), info)
    }
    expectError("outside the chapter") {
      BookParser.book(bookJson("""{"n": 1, "title": "a", "pages": [1, 5], "topics": [{"title": "t", "page": 9}]}"""), info)
    }
    expectError("does not match") {
      BookParser.book("""{"version": 1, "id": "other", "chapters": []}""", info)
    }
  }

  @Test fun readsEveryBlockType() {
    val page = BookParser.page(
      """{"page": 40, "chapter": 3, "blocks": [
        {"t": "h2", "text": "৩.৫"},
        {"t": "p", "text": "H_{2}O"},
        {"t": "list", "items": ["a", "b"]},
        {"t": "list", "items": ["a"], "ordered": true},
        {"t": "ol", "items": ["a"]},
        {"t": "box", "kind": "example", "title": "উদাহরণ", "blocks": [{"t": "eq", "text": "1 + 1 = 2"}]},
        {"t": "fig", "src": "fig/p040_1.webp", "caption": "চিত্র", "w": 0.5},
        {"t": "table", "header": false, "rows": [["(ক) 8", "(খ) 9"]]}
      ]}""",
      "p040",
    )
    assertEquals(40, page.number)
    assertEquals(3, page.chapter)
    val b = page.blocks
    assertEquals(Block.Heading(2, "৩.৫"), b[0])
    assertEquals(Block.Para("H_{2}O"), b[1])
    assertFalse((b[2] as Block.ListBlock).ordered)
    assertTrue((b[3] as Block.ListBlock).ordered)
    assertTrue((b[4] as Block.ListBlock).ordered)
    assertEquals(Block.Equation("1 + 1 = 2"), (b[5] as Block.Box).blocks.single())
    assertEquals(Block.Figure("fig/p040_1.webp", "চিত্র", 0.5f), b[6])
    assertEquals(Block.Table(listOf(listOf("(ক) 8", "(খ) 9")), header = false), b[7])
  }

  @Test fun pageRejectsBadBlocks() {
    fun page(block: String) = BookParser.page("""{"page": 1, "chapter": 1, "blocks": [$block]}""", "p001")
    expectError("unknown block type") { page("""{"t": "video", "text": "x"}""") }
    expectError("unknown box kind") { page("""{"t": "box", "kind": "ad", "blocks": [{"t": "p", "text": "x"}]}""") }
    expectError("inside the book") { page("""{"t": "fig", "src": "../secret.png"}""") }
    expectError("inside the book") { page("""{"t": "fig", "src": "/sdcard/x.png"}""") }
    expectError("width") { page("""{"t": "fig", "src": "fig/a.webp", "w": 3}""") }
    expectError("no items") { page("""{"t": "list", "items": []}""") }
    expectError("an empty box") { page("""{"t": "box", "kind": "note", "blocks": []}""") }
    expectError("'text'") { page("""{"t": "p", "text": "  "}""") }
    expectError("no blocks") { BookParser.page("""{"page": 1, "chapter": 1, "blocks": []}""", "p001") }
    expectError("'page'") { BookParser.page("""{"page": "1", "chapter": 1, "blocks": [{"t": "p", "text": "x"}]}""", "p001") }
  }
}
