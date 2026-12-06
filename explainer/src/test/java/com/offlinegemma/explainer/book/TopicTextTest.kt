package com.offlinegemma.explainer.book

import com.offlinegemma.explainer.lesson.LessonPrompts
import com.offlinegemma.explainer.lesson.LessonRequest
import com.offlinegemma.explainer.lesson.TopicPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TopicTextTest {

  private fun at(page: Int, vararg blocks: Block) = blocks.mapIndexed { i, b -> TopicText.At(page, i, b) }

  @Test fun aTapAnywhereInASectionGivesTheWholeSectionCutAtSubSections() {
    val flat = at(1,
      Block.Heading(1, "অধ্যায়"),
      Block.Para("ভূমিকা"),
      Block.Heading(2, "৪.৩ বিষয়"),
      Block.Para("ছোট শুরু।"),
      Block.Heading(3, "৪.৩.১ প্রথম"),
      Block.Para("প্রথম অংশের কথা।"),
      Block.Figure("fig/p001_1.webp", "চিত্র", 0.6f),
      Block.Heading(3, "৪.৩.২ দ্বিতীয়"),
      Block.Para("দ্বিতীয় অংশের কথা।"),
      Block.Heading(2, "৪.৪ পরের বিষয়"),
      Block.Para("অন্য কথা।"),
    )
    val t = assertNotNullT(TopicText.around(flat, 8, "অধ্যায়"))
    assertEquals("৪.৩ বিষয়", t.title)
    assertEquals(2, t.from)
    assertEquals(9, t.to)
    // The short lead-in joins the first sub-section instead of being a scene of its own.
    assertEquals(listOf("৪.৩.১ প্রথম", "৪.৩.২ দ্বিতীয়"), t.pieces.map { it.title })
    assertTrue(t.pieces[0].text.startsWith("ছোট শুরু।"))
    assertEquals("fig/p001_1.webp", t.pieces[0].figure?.src)
    // Tapping the heading itself picks the same topic; before the first section is the chapter's opening.
    assertEquals(t, TopicText.around(flat, 2, "অধ্যায়"))
    assertEquals("অধ্যায়", TopicText.around(flat, 1, "অধ্যায়")!!.title)
    assertEquals(2, TopicText.around(flat, 1, "অধ্যায়")!!.to)
  }

  @Test fun aLongSectionIsSlicedAndManyPiecesAreMerged() {
    val long = (1..60).map { Block.Para("এটি একটি লম্বা অনুচ্ছেদের লাইন, সংখ্যা $it।") }.toTypedArray()
    val t = TopicText.around(at(1, Block.Heading(2, "১.১ লম্বা"), *long), 3, "x")!!
    assertTrue(t.pieces.size in 2..3)
    assertTrue(t.pieces.all { it.text.length <= TopicText.PIECE_CHARS + 200 })
    val many = (1..9).flatMap { listOf(Block.Heading(3, "১.১.$it"), Block.Para("অংশ $it এর লেখা যথেষ্ট লম্বা।")) }.toTypedArray()
    val m = TopicText.around(at(1, Block.Heading(2, "১.১ অনেক"), *many), 0, "x")!!
    assertEquals(TopicText.MAX_PIECES, m.pieces.size)
    assertTrue(m.pieces.joinToString { it.text }.contains("অংশ ৯") || m.pieces.joinToString { it.text }.contains("অংশ 9"))
  }

  @Test fun sceneTitlesDropTheEnglishNameInBrackets() {
    assertEquals("১১.২.১ ও'মের সূত্র", TopicText.short("১১.২.১ ও'মের সূত্র (Ohm’s Law)"))
    assertEquals("চিত্র (ক)", TopicText.short("চিত্র (ক)"))
    assertEquals("(Force)", TopicText.short("(Force)"))
  }

  @Test fun topicPlanHasOneScenePerPieceAndEndsWithAQuiz() {
    val r = LessonRequest("৪.৩ বিষয়", "", parts = listOf(TopicPart("ক", "লেখা"), TopicPart("খ", "a | b\nc | d\ne | f")))
    val plan = LessonPrompts.topicPlan(r)
    assertEquals(listOf("ক", "খ", "নিজে যাচাই করো"), plan.scenes.map { it.title })
    assertEquals("TABLE", plan.scenes[1].look)
    assertEquals(setOf("SAY", "QUIZ"), LessonPrompts.kinds(plan, 2))
    assertTrue(LessonPrompts.scene(r, plan, 1).contains("a | b"))
    assertTrue(LessonPrompts.scene(r, plan, 2).contains("ক: লেখা"))
  }

  /** Every section of the bundled books gives a lesson of a sensible size. */
  @Test fun bundledSectionsMakeSensibleTopics() {
    val root = File("src/main/assets/books")
    for (info in BookParser.library(File(root, "library.json").readText())) {
      val book = BookParser.book(File(root, "${info.id}/book.json").readText(), info)
      for (ch in book.chapters.filter { it.ready }) {
        val pages = ch.pages.map { n -> File(root, "${info.id}/pages/p%03d.json".format(n)).let { BookParser.page(it.readText(), it.path) } }
        val flat = TopicText.flat(ChapterText(ch, pages))
        var k = 0
        while (k < flat.size) {
          val t = TopicText.around(flat, k, ch.title)
          if (t == null) { k++; continue }
          assertTrue("${info.id} ch${ch.n} '${t.title}': ${t.pieces.size} pieces", t.pieces.size in 1..TopicText.MAX_PIECES)
          assertTrue("${info.id} ch${ch.n} '${t.title}' does not hold row $k", k in t.from until t.to)
          k = t.to
        }
      }
    }
  }

  private fun <T> assertNotNullT(v: T?): T { assertNotNull(v); return v!! }
}
