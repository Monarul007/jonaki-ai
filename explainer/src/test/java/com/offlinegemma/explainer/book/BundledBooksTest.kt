package com.offlinegemma.explainer.book

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every book shipped in the app opens: the library, each book.json, every page of every ready chapter,
 * every topic lands on a real block, and every picture a page names is in the book. A broken asset
 * fails here, not on a student's phone.
 */
class BundledBooksTest {

  private val root = File("src/main/assets/books")

  @Test fun everyBundledBookOpens() {
    assertTrue("assets not found at ${root.absolutePath}", root.isDirectory)
    val books = BookParser.library(File(root, "library.json").readText())
    assertTrue(books.isNotEmpty())
    for (info in books) {
      val dir = File(root, info.id)
      info.cover?.let { assertTrue("${info.id}: cover $it is missing", File(root, it).isFile) }
      val book = BookParser.book(File(dir, "book.json").readText(), info)
      val ready = book.chapters.filter { it.ready }
      assertTrue("${info.id}: no chapter is ready", ready.isNotEmpty())
      for (ch in ready) {
        val pages = ch.pages.associateWith { n ->
          val f = File(dir, "pages/p%03d.json".format(n))
          assertTrue("${info.id}: ready chapter ${ch.n} is missing page $n", f.isFile)
          BookParser.page(f.readText(), f.path).also {
            assertEquals("${f.path}: page number", n, it.number)
            assertEquals("${f.path}: chapter", ch.n, it.chapter)
          }
        }
        for (t in ch.topics) {
          val page = pages.getValue(t.page)
          assertTrue("${info.id}: topic '${t.title}' points past page ${t.page}", t.block < page.blocks.size)
          assertTrue("${info.id}: topic '${t.title}' is not a heading", page.blocks[t.block] is Block.Heading)
        }
        for ((n, page) in pages) figures(page.blocks).forEach {
          assertTrue("${info.id} p$n: picture ${it.src} is missing", File(dir, it.src).isFile)
        }
      }
    }
  }

  private fun figures(blocks: List<Block>): List<Block.Figure> = blocks.flatMap {
    when (it) {
      is Block.Figure -> listOf(it)
      is Block.Box -> figures(it.blocks)
      else -> emptyList()
    }
  }
}
