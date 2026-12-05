package com.offlinegemma.explainer.lesson

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LessonTextTest {

  @Test fun readsAPlanThroughMarkdownNoise() {
    val plan = LessonText.plan(
      """
      Sure! Here is the plan:
      **LESSON:** ইলেকট্রন বিন্যাস
      1. SCENE: সহজ কথায় | শেল কী
      - scene: 2n² নিয়ম | প্রতিটি শেলে কত
      SCENE：উদাহরণ
      """.trimIndent(),
    )!!
    assertEquals("ইলেকট্রন বিন্যাস", plan.title)
    assertEquals(listOf("সহজ কথায়", "2n² নিয়ম", "উদাহরণ"), plan.scenes.map { it.title })
    assertEquals("শেল কী", plan.scenes[0].idea)
    assertNull(LessonText.plan("I cannot help with that."))
  }

  @Test fun groupsLinesIntoParts() {
    val s = LessonText.scene(
      "শেল",
      """
      ```
      SAY: ইলেকট্রন নিউক্লিয়াসের চারপাশে স্তরে থাকে।
      POINT: K শেলে সর্বোচ্চ 2টি
      POINT: L শেলে সর্বোচ্চ 8টি
      TABLE: শেল | n | 2n^{2}
      ROW: K | 1 | 2
      ROW: L | 2 | 8
      STEP: Na এর 11টি ইলেকট্রন
      STEP: 2 + 8 + 1 = 11
      FLOW: কঠিন -> তরল → গ্যাস
      REMEMBER: শেলের ধারণক্ষমতা আর ভরাটের ক্রম এক নয়।
      এটা একটা সাধারণ লাইন।
      ```
      """.trimIndent(),
    )
    val kinds = s.parts.map { it::class.simpleName }
    assertEquals(listOf("Say", "Points", "Table", "Steps", "Flow", "Remember", "Say"), kinds)
    assertEquals(2, (s.parts[1] as Part.Points).items.size)
    assertEquals(listOf(listOf("শেল", "n", "2n^{2}"), listOf("K", "1", "2"), listOf("L", "2", "8")), (s.parts[2] as Part.Table).rows)
    assertEquals(listOf("কঠিন", "তরল", "গ্যাস"), (s.parts[4] as Part.Flow).items)
  }

  /** Seen on the phone: a tag alone on its line, with its rows under it. */
  @Test fun aTagAloneAppliesToTheLinesUnderIt() {
    val s = LessonText.scene(
      "x",
      """
      SAY: শুরু
      TABLE
      শেল | ধারণ ক্ষমতা
      n=1 | 2
      ROW
      n=2 | 8
      এটা সাধারণ লাইন।
      POINT:
      প্রথম কথা
      দ্বিতীয় কথা
      FLOW
      কঠিন
      তরল
      REMEMBER: শেষ
      """.trimIndent(),
    )
    assertEquals(listOf("Say", "Table", "Say", "Points", "Flow", "Remember"), s.parts.map { it::class.simpleName })
    assertEquals(listOf(listOf("শেল", "ধারণ ক্ষমতা"), listOf("n=1", "2"), listOf("n=2", "8")), (s.parts[1] as Part.Table).rows)
    assertEquals(listOf("প্রথম কথা", "দ্বিতীয় কথা"), (s.parts[3] as Part.Points).items)
    assertEquals(listOf("কঠিন", "তরল"), (s.parts[4] as Part.Flow).items)
  }

  @Test fun latexBecomesTheBooksOwnForm() {
    assertEquals("যখন n=2, তখন 2 × 2^{2} = 8 টি", LessonText.math("যখন \$n=2\$, তখন \$2 \\times 2^2 = 8\$ টি"))
    assertEquals("H_{2}O", LessonText.math("\$H_2O\$"))
    assertEquals("1/2 mv^{2}", LessonText.math("\\frac{1}{2} mv^2"))
    assertEquals("দাম 5 টাকা", LessonText.math("দাম 5 টাকা"))
    assertEquals("2 × 1^{2} = 2", LessonText.math("2*1^2 = 2"))
    assertEquals("18*", LessonText.math("18*"))
    assertEquals("ΔH ≈ 10", LessonText.math("\\(\\Delta H \\approx 10\\)"))
    val s = LessonText.scene("x", "SAY: \$n\$ হলো শেলের ক্রম")
    assertEquals(Part.Say("n হলো শেলের ক্রম"), s.parts.single())
  }

  @Test fun ringsInEveryWayAModelWritesThem() {
    assertEquals(listOf(Ring("K", 2), Ring("L", 8), Ring("M", 1)), LessonText.rings("K=2, L=8, M=1"))
    assertEquals(listOf(Ring("", 2), Ring("", 8), Ring("", 1)), LessonText.rings("2, 8, 1"))
    assertEquals(listOf(Ring("", 2), Ring("", 8), Ring("", 1)), LessonText.rings("২-৮-১"))
    assertNull(LessonText.rings("many"))
    assertNull(LessonText.rings("0, 0"))
    assertNull(LessonText.rings("99"))
    val s = LessonText.scene("x", "RINGS: Na | K=2, L=8, M=1")
    assertEquals(Part.Rings("Na", listOf(Ring("K", 2), Ring("L", 8), Ring("M", 1))), s.parts.single())
  }

  @Test fun picksNeedAtLeastTwoChoices() {
    val s = LessonText.scene(
      "x",
      """
      PICK: C | K=2, L=4 | কার্বন
      PICK: O | 2, 6 | অক্সিজেন
      PICK: Na | এখানে রিং নেই
      """.trimIndent(),
    )
    val pick = s.parts.single() as Part.Pick
    assertEquals(3, pick.options.size)
    assertEquals(listOf(Ring("K", 2), Ring("L", 4)), pick.options[0].rings)
    assertEquals("কার্বন", pick.options[0].note)
    assertEquals(emptyList<Ring>(), pick.options[2].rings)
    assertEquals("এখানে রিং নেই", pick.options[2].note)
    assertTrue(LessonText.scene("x", "PICK: only one | 2").parts.isEmpty())
  }

  @Test fun aQuizNeedsExactlyOneRightOption() {
    val q = LessonText.scene("x", "QUIZ: L শেলে কয়টি? | 2 | 8* | 18").parts.single() as Part.Quiz
    assertEquals(listOf("2", "8", "18"), q.options)
    assertEquals(1, q.answer)
    assertTrue(LessonText.scene("x", "QUIZ: ? | a* | b*").parts.isEmpty())
    assertTrue(LessonText.scene("x", "QUIZ: ? | a | b").parts.isEmpty())
  }

  /** Seen on the phone: the question on the QUIZ line, then labelled options one per line. */
  @Test fun aQuizOverSeveralLines() {
    val s = LessonText.scene(
      "x",
      """
      QUIZ: ${'$'}n=3${'$'} হলে, সর্বোচ্চ ইলেকট্রন সংখ্যা কত হবে?
      A) ${'$'}2 \times 3${'$'}
      B) ${'$'}2 \times 3^2${'$'} *
      C) ${'$'}3^2${'$'}
      """.trimIndent(),
    )
    val q = s.parts.single() as Part.Quiz
    assertEquals("n=3 হলে, সর্বোচ্চ ইলেকট্রন সংখ্যা কত হবে?", q.question)
    assertEquals(listOf("2 × 3", "2 × 3^{2}", "3^{2}"), q.options)
    assertEquals(1, q.answer)
  }

  /** Seen on the phone: "option 3: 18* (সঠিক উত্তর)" and a "প্রশ্ন:" label. */
  @Test fun quizLabelsAndNotesAreTidied() {
    val q = LessonText.scene(
      "x",
      "QUIZ: প্রশ্ন: n = 3 হলে কত?\noption 1: 6\noption 2: 9\noption 3: 18* (সঠিক উত্তর)\noption 4: 12",
    ).parts.single() as Part.Quiz
    assertEquals("n = 3 হলে কত?", q.question)
    assertEquals(listOf("6", "9", "18", "12"), q.options)
    assertEquals(2, q.answer)
  }

  @Test fun theScenesOwnTypesOnly() {
    val text = """
      Scene 3: উদাহরণ
      SAY: n=2 হলে ৮টি।
      POINT:
      * বাড়তি কথা
      STEP:
      ১. n = 2
      ২. 2 × 4 = 8
      FLOW: প্রথম -> দ্বিতীয়
    """.trimIndent()
    val s = LessonText.scene("উদাহরণ", text, setOf("SAY", "STEP", "REMEMBER"))
    assertEquals(listOf("Say", "Steps"), s.parts.map { it::class.simpleName })
    assertEquals(listOf("n = 2", "2 × 4 = 8"), (s.parts[1] as Part.Steps).items)
    // Nothing allowed came back: the scene is read in full rather than lost.
    assertEquals(2, LessonText.scene("x", "POINT: a\nPOINT: b\nFLOW: c -> d", setOf("SAY", "TABLE")).parts.size)
    // Saved with its types, read back the same way.
    val l = LessonText.load(LessonText.save("t", listOf("উদাহরণ" to text), listOf(setOf("SAY", "STEP"))))!!
    assertEquals(listOf("Say", "Steps"), l.scenes.single().parts.map { it::class.simpleName })
  }

  @Test fun thePlanPicksEachScenesPicture() {
    val plan = LessonText.plan("LESSON: t\nSCENE: এক | ধারণা | POINT\nSCENE: দুই | তুলনা | table\nSCENE: তিন | উদাহরণ\nSCENE: চার | যাচাই")!!
    assertEquals(listOf("POINT", "TABLE", "", ""), plan.scenes.map { it.look })
    assertEquals("তুলনা", plan.scenes[1].idea)
    assertEquals(setOf("SAY", "TABLE", "REMEMBER"), LessonPrompts.kinds(plan, 1))
    assertEquals(setOf("SAY", "STEP", "REMEMBER"), LessonPrompts.kinds(plan, 2))
    assertEquals(setOf("SAY", "QUIZ"), LessonPrompts.kinds(plan, 3))
    val prompt = LessonPrompts.scene(LessonRequest("t", "s"), plan, 1)
    assertTrue("TABLE:" in prompt && "ROW:" in prompt && "STEP:" !in prompt && "QUIZ:" !in prompt)
  }

  /** Seen on the phone: a two-scene plan left no worked example. */
  @Test fun aShortPlanIsToppedUp() {
    val short = Plan("t", listOf(PlannedScene("এক", "a"), PlannedScene("দুই", "b")))
    val r = LessonRequest("বিষয়", "উৎস")
    val full = LessonPrompts.atLeast(short, r)
    assertEquals(listOf("এক", "দুই", "উদাহরণ", "নিজে যাচাই করো"), full.scenes.map { it.title })
    assertEquals(setOf("SAY", "STEP", "REMEMBER"), LessonPrompts.kinds(full, 2))
    assertEquals(setOf("SAY", "QUIZ"), LessonPrompts.kinds(full, 3))
  }

  @Test fun savedLessonsReadBack() {
    val text = LessonText.save("পাঠ", listOf("এক" to "SAY: হ্যালো", "দুই" to "POINT: a\nPOINT: b"))
    val l = LessonText.load(text)!!
    assertEquals("পাঠ", l.title)
    assertEquals(listOf("এক", "দুই"), l.scenes.map { it.title })
    assertNull(LessonText.load("garbage"))
  }

  // ---------------- writer ----------------

  private class FakeModel(val replies: MutableList<String>) : LessonModel {
    val prompts = mutableListOf<String>()
    var released = 0
    override val isReady = true
    override suspend fun write(prompt: String, role: String, maxOutput: Int): String {
      prompts += prompt
      return if (replies.isEmpty()) "" else replies.removeAt(0)
    }
    override fun release() { released++ }
  }

  @get:Rule val tmp = TemporaryFolder()

  private val req = LessonRequest("৩.৭ ইলেকট্রন বিন্যাস", "প্রতিটি প্রধান শক্তিস্তরের সর্বোচ্চ ইলেকট্রন ধারণ ক্ষমতা 2n2")

  @Test fun writesScenesInOrderAndKeepsTheLesson() = runBlocking {
    val model = FakeModel(mutableListOf(
      "LESSON: শেল\nSCENE: এক | a\nSCENE: দুই | b\nSCENE: তিন | c",
      "SAY: প্রথম দৃশ্য",
      "SAY: দ্বিতীয়",
      "QUIZ: ? | x* | y",
    ))
    val store = LessonStore(tmp.root)
    val seen = mutableListOf<Int>()
    val lesson = LessonWriter(model, store).write(req) { seen += it.lesson.scenes.size }
    assertEquals(listOf("এক", "দুই", "তিন"), lesson.scenes.map { it.title })
    assertEquals(listOf(0, 0, 1, 2, 3), seen)
    assertEquals(1, model.released)
    assertTrue("the passage is in every prompt", model.prompts.all { "2n2" in it })
    assertTrue("only the last scene asks for a quiz", "last scene" in model.prompts[3] && "last scene" !in model.prompts[2])
    // Asked again: from the phone, without the model.
    val again = FakeModel(mutableListOf())
    assertEquals(lesson, LessonWriter(again, store).write(req) {})
    assertTrue(again.prompts.isEmpty())
  }

  @Test fun anUnreadablePlanFallsBackAndAnEmptyLessonIsAnError() = runBlocking {
    val model = FakeModel(mutableListOf("no plan here", "SAY: a", "", "", ""))
    val lesson = LessonWriter(model).write(req) {}
    assertEquals(listOf("সহজ কথায়"), lesson.scenes.map { it.title })
    val empty = FakeModel(mutableListOf())
    val failed = runCatching { LessonWriter(empty).write(req) {} }.exceptionOrNull()
    assertTrue(failed is LessonWriter.NoLessonException)
    assertEquals(1, empty.released)
  }
}
