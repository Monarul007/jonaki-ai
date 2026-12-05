package com.offlinegemma.explainer.book

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.util.concurrent.ConcurrentHashMap

/**
 * The books bundled in the APK (`assets/books/`). Read lazily and kept in memory once read; a chapter
 * is a few dozen small JSON files, so nothing here is large.
 */
class BookRepository(private val assets: AssetManager) {

  private val books = ConcurrentHashMap<String, Book>()
  private val chapters = ConcurrentHashMap<String, ChapterText>()

  @Volatile private var shelf: List<BookInfo>? = null

  fun library(): List<BookInfo> = shelf ?: BookParser.library(read("books/library.json")).also { shelf = it }

  fun book(id: String): Book = books.getOrPut(id) {
    val info = library().firstOrNull { it.id == id } ?: throw BookParser.BookFormatException("No book '$id' on the shelf")
    BookParser.book(read("books/$id/book.json"), info)
  }

  /** Every page of [chapter], checked against the chapter: a page from another chapter is an error. */
  fun chapter(bookId: String, chapter: Chapter): ChapterText = chapters.getOrPut("$bookId#${chapter.n}") {
    val pages = chapter.pages.map { n ->
      val where = "$bookId/pages/${pageFile(n)}"
      BookParser.page(read("books/$where"), where).also {
        if (it.number != n) throw BookParser.BookFormatException("$where: says it is page ${it.number}")
        if (it.chapter != chapter.n) throw BookParser.BookFormatException("$where: says chapter ${it.chapter}, expected ${chapter.n}")
      }
    }
    ChapterText(chapter, pages)
  }

  /** A figure or cover picture, or null when it is missing or cannot be decoded. */
  fun picture(path: String): Bitmap? = runCatching {
    assets.open("books/$path").use { BitmapFactory.decodeStream(it) }
  }.getOrNull()

  private fun read(path: String): String = assets.open(path).use { it.readBytes().toString(Charsets.UTF_8) }

  companion object {
    fun pageFile(n: Int) = "p%03d.json".format(n)
  }
}
