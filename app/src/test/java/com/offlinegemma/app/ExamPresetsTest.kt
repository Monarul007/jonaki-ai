package com.offlinegemma.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ExamPresetsTest {

  private val presets: List<ExamPresets.Preset> by lazy {
    val f = listOf("src/main/assets/exam_presets.json", "app/src/main/assets/exam_presets.json")
      .map { File(it) }.first { it.isFile }
    ExamPresets.parse(f.readText())
  }

  private fun byId(id: String) = presets.first { it.id == id }

  @Test
  fun theShippedPresetsMatchTheResearchedTotals() {
    assertEquals(200, byId("bcs50").total)
    assertEquals(120, byId("bcs50").minutes)
    assertEquals(0.5, byId("bcs50").negative, 0.0)
    assertEquals(100, byId("ntrca").total)
    assertEquals(0.25, byId("ntrca").negative, 0.0)
    assertEquals(40, byId("ntrca").passPercent)
    assertEquals(80, byId("primary").total)
    assertEquals(100, byId("bank").total)
  }

  @Test
  fun the50thBcsSplitIsTheNewOne() {
    val s = byId("bcs50").sections.associate { it.en to it.count }
    assertEquals(30, s["Bangla language and literature"])
    assertEquals(30, s["English language and literature"])
    assertEquals(25, s["Bangladesh affairs"])
    assertEquals(25, s["International affairs"])
    assertEquals(20, s["Mathematical reasoning"])
    assertEquals(15, s["Ethics, values and good governance"])
  }

  @Test
  fun theLongestLabelWinsSoBangladeshAffairsIsNotBangla() {
    val sections = byId("bcs50").sections
    val bangla = sections.indexOfFirst { it.en.startsWith("Bangla language") }
    val bd = sections.indexOfFirst { it.en == "Bangladesh affairs" }
    assertEquals(bangla, ExamPresets.sectionOf("বাংলা ভাষা ও সাহিত্য", sections))
    assertEquals(bd, ExamPresets.sectionOf("বাংলাদেশ বিষয়াবলি", sections))
    assertEquals(bd, ExamPresets.sectionOf("Bangladesh Affairs", sections))
    assertEquals(-1, ExamPresets.sectionOf("সাধারণ", sections))
  }

  private fun q(n: Int, subject: String) = ExamQuestion(n, subject, "প্রশ্ন $n $subject?", listOf("ক১", "খ১", "গ১", "ঘ১"), n % 4)

  private fun paper(category: String, qs: List<ExamQuestion>) =
    ExamPaper("p-$category", "P", "P", category, 60, 0.0, emptyList(), qs)

  @Test
  fun aBuiltTestFollowsTheSectionCountsAndThePresetsRules() {
    val qs = (1..60).map { q(it, "বাংলা") } + (61..120).map { q(it, "English") } +
      (121..180).map { q(it, "গণিত") } + (181..240).map { q(it, "সাধারণ জ্ঞান") }
    val built = ExamPresets.build(byId("ntrca"), listOf(paper("ntrca", qs)), seed = 7)
    assertNotNull(built)
    built!!
    assertFalse(built.mixed)
    assertEquals(0, built.short)
    assertEquals(100, built.paper.questions.size)
    assertEquals(60, built.paper.durationMinutes)
    assertEquals(0.25, built.paper.negative, 0.0)
    assertEquals(listOf(25, 25, 25, 25), built.paper.subjects.map { it.count })
    assertEquals((1..100).toList(), built.paper.questions.map { it.n })
    // Keys move with shuffled options.
    val original = qs.associateBy { it.text }
    for (x in built.paper.questions) {
      val o = original.getValue(x.text)
      assertEquals(o.options[o.answer], x.options[x.answer])
    }
  }

  @Test
  fun unlabelledQuestionsAreMixedButTheTestStillHasTheRightSize() {
    val qs = (1..300).map { q(it, "সাধারণ") }
    val built = ExamPresets.build(byId("bcs50"), listOf(paper("bcs", qs)), seed = 3)!!
    assertTrue(built.mixed)
    assertEquals(200, built.paper.questions.size)
    assertEquals(120, built.paper.durationMinutes)
    assertEquals(200, built.paper.questions.map { it.text }.toSet().size)
    // Mixed questions keep their own label instead of pretending to be a section's.
    assertTrue(built.paper.questions.all { it.subject == "সাধারণ" })
  }

  @Test
  fun aShortSubjectIsReported() {
    val qs = (1..10).map { q(it, "বাংলা") } + (11..200).map { q(it, "English") }
    val built = ExamPresets.build(byId("primary"), listOf(paper("ntrca", qs)), seed = 1)!!
    assertEquals(10 + 0 + 20 + 20, built.short)
    assertEquals(30, built.paper.questions.size)
  }

  @Test
  fun editsSurviveAJsonRoundTrip() {
    val edited = byId("bank").copy(minutes = 75, negative = 0.5)
    val back = ExamPresets.fromJson(ExamPresets.toJson(edited))
    assertEquals(edited, back)
  }
}
