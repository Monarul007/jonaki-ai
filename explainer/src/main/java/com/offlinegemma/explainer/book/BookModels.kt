package com.offlinegemma.explainer.book

/**
 * The library's data: which books exist, how each is divided, and what is printed on each page.
 * Plain Kotlin, no Android types, so it can be tested on the computer. The file format is described
 * in tools/book/BOOK-FORMAT.md.
 */

/** One book on the shelf, as listed in `books/library.json`. */
data class BookInfo(
  val id: String,
  val title: String,
  val titleEn: String,
  /** The classes the book is for, e.g. [9, 10]. Used by the class filter. */
  val classes: List<Int>,
  val subject: String,
  val subjectEn: String,
  /** "textbook", "guide", … Used by the category filter. */
  val category: String,
  val publisher: String,
  val year: Int,
  /** Asset path of the cover picture, relative to `books/`, or null. */
  val cover: String?,
  /** A short line shown on the shelf card, e.g. the edition. */
  val note: String = "",
)

/** A book's table of contents (`books/<id>/book.json`). */
data class Book(
  val info: BookInfo,
  val chapters: List<Chapter>,
)

data class Chapter(
  val n: Int,
  val title: String,
  val titleEn: String,
  /** First and last printed page. */
  val firstPage: Int,
  val lastPage: Int,
  /** False while the chapter's pages are not proofread yet: listed, but not opened. */
  val ready: Boolean,
  val topics: List<Topic>,
) {
  val pages: IntRange get() = firstPage..lastPage
}

/** A heading inside a chapter that the index can jump to. */
data class Topic(
  val title: String,
  val page: Int,
  /** Index of the heading block on that page. */
  val block: Int,
  /** 1 = section, 2 = sub-section. */
  val level: Int = 1,
)

/** One printed page (`books/<id>/pages/pNNN.json`). */
data class Page(
  val number: Int,
  val chapter: Int,
  val blocks: List<Block>,
)

/**
 * What a page is made of. Text fields carry the light inline markup of [Inline]
 * (`KMnO_{4}`, `x^{2}`, `**bold**`).
 */
sealed interface Block {
  /** A chapter title (1), section (2) or sub-section (3). */
  data class Heading(val level: Int, val text: String) : Block

  data class Para(val text: String) : Block

  data class ListBlock(val items: List<String>, val ordered: Boolean) : Block

  /** A printed box: an activity, an experiment, a "learning outcomes" list, a note. */
  data class Box(val kind: String, val title: String, val blocks: List<Block>) : Block

  /** A picture cut from the page. [src] is relative to the book's folder; [width] is 0.2..1 of the column. */
  data class Figure(val src: String, val caption: String, val width: Float) : Block

  data class Table(val rows: List<List<String>>, val header: Boolean) : Block

  /** A displayed formula or equation, on a line of its own. */
  data class Equation(val text: String) : Block
}

/** Every page of a chapter, in order, for the reader. */
data class ChapterText(val chapter: Chapter, val pages: List<Page>)
