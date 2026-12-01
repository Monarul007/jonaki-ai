package com.offlinegemma.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Each question on a photo matched to its own answer key, with passages copied from the study pack. */
class PageKeysTest {
  private fun key(text: String) = Adjudicator.answerKey(Knowledge.Passage("uttoron", "47th BCS", text))!!

  private val emergency = key(
    "প্রশ্ন: বাংলাদেশে মোট কতবার জরুরি অবস্থা জারী করা হয়েছে? ক) ৫ বার খ) ৩ বার গ) ৪ বার ঘ) ৭ বার উত্তর: ৫ বার ব্যাখ্যা: বাংলাদেশের ইতিহাসে মোট ০৫ বার জরুরি অবস্থা জারি করা হয়।",
  )
  private val honorary = key("প্রশ্ন: The antonym of ‘Honorary’ is– ক) official খ) honorable গ) salaried ঘ) literary উত্তর: salaried")
  private val chandidas = key(
    "প্রশ্ন: ‘এমন পিরিতি কভু নাহি দেখি শুনি।/পরানে পরান বান্ধা আপনা আপনি।’ কার লেখা? ক) বিদ্যাপতি খ) চণ্ডীদাস গ) জ্ঞানদাস ঘ) গোবিন্দদাস উত্তর: চণ্ডীদাস",
  )
  private val greenhouseOther = key(
    "প্রশ্ন: গ্রিনহাউস ইফেক্টের ফলে বাংলাদেশ সবচেয়ে ক্ষতিগ্রস্ত হবে- ক) বৃষ্টিপাত খ) নিচুভূমি গ) গতিপথ ঘ) তাপমাত্রা উত্তর: নিচুভূমি",
  )

  private val qEmergency = "৩. বাংলাদেশে এ পর্যন্ত কতবার জরুরি অবস্থা ঘোষণা করা হয়েছে? (ক) ৫ (খ) ৩ (গ) ৪ (ঘ) ৭"
  private val qHonorary = "2. What is the antonym of 'honorary'? (a) salaried (b) voluntary (c) respected (d) official"
  private val qChandidas = "৫. 'এমন পিরিতি কভু নাহি দেখি শুনি' — পদটির রচয়িতা কে? (ক) বিদ্যাপতি (খ) চণ্ডীদাস (গ) জ্ঞানদাস (ঘ) গোবিন্দদাস"
  private val qGreenhouse = "৪. কোন গ্যাসটি গ্রিনহাউস প্রভাবের জন্য দায়ী? (ক) হাইড্রোজেন (খ) নাইট্রোজেন (গ) অক্সিজেন (ঘ) মিথেন"

  @Test fun theSameQuestionInOtherWordsMatchesByItsOptions() {
    assertTrue(Adjudicator.matches(emergency, qEmergency))
    assertTrue(Adjudicator.matches(chandidas, qChandidas))
    assertTrue(Adjudicator.matches(honorary, qHonorary))
  }

  @Test fun aKeyForAnotherQuestionOnTheSameTopicDoesNotMatch() {
    assertFalse(Adjudicator.matches(greenhouseOther, qGreenhouse))
    assertFalse(Adjudicator.matches(emergency, qGreenhouse))
  }

  @Test fun garbledOptionsFallBackToTheWordTest() {
    // The camera copy read "(গ) ৪ (ঘ) ৭" as "(9) 8 () 4": the options cannot vouch for the question.
    assertFalse(Adjudicator.matches(emergency, "৩. বাংলাদেশে এ পর্যন্ত কতবার জরুরি অবস্থা ঘোষণা করা হয়েছে? (9) 8 () 4"))
  }

  @Test fun aGarbledKeyOptionIsStillTheKeysWhenTheOthersLineUp() {
    // The camera copy read "(খ) চণ্ডীদাস" as "(খ) sÔ"; the other three options are the pack's, in place.
    val q = "৫. 'এমন পিরিতি কভু নাহি দেখি শুনি' - পদটির রচয়িতা কে? (ক) বিদ্যাপতি (খ) sÔ (গ) জ্ঞানদাস (ঘ) গোবিন্দদাস"
    assertTrue(Adjudicator.matches(chandidas, q))
    assertEquals("খ" to "চণ্ডীদাস", Adjudicator.keyChoice(chandidas, q))
    val fixed = Adjudicator.enforceEach("৫ নং প্রশ্নের উত্তর\n\n৫. পদটির রচয়িতা কে?\n(ঘ) গোবিন্দদাস", listOf(q to chandidas), bengali = true)!!
    assertTrue(fixed, fixed.contains("(খ) চণ্ডীদাস") && !fixed.contains("গোবিন্দদাস"))
    // Asked on its own, the same question binds one key: the phone's answer "(ঘ) গোবিন্দদাস" is replaced.
    val one = Adjudicator.enforce("৫ নং প্রশ্নের উত্তর হলো (ঘ) গোবিন্দদাস।", chandidas, q, bengali = true)!!
    assertTrue(one, one.startsWith("(খ) চণ্ডীদাস"))
  }

  @Test fun aMissingKeyOptionIsStillTheKeys() {
    // Second camera run: the reader dropped the words of (খ) altogether.
    val q = "৫. 'এমন পিরিতি কভু নাহি দেখি শুনি' - পদটির রচয়িতা কে? (ক) বিদ্যাপতি (খ) (গ) জ্ঞানদাস (ঘ) গোবিন্দদাস"
    assertTrue(Adjudicator.matches(chandidas, q))
    assertEquals("খ" to "চণ্ডীদাস", Adjudicator.keyChoice(chandidas, q))
  }

  @Test fun optionsAreReadFromThePhotoAndFromThePack() {
    assertEquals(listOf("ক" to "৫", "খ" to "৩", "গ" to "৪", "ঘ" to "৭"), Adjudicator.options(qEmergency))
    assertEquals(4, Adjudicator.options(emergency.question).size)
    assertEquals("a" to "salaried", Adjudicator.keyOption(honorary, Adjudicator.options(qHonorary)))
    assertEquals("ক" to "৫", Adjudicator.keyOption(emergency, Adjudicator.options(qEmergency)))
  }

  @Test fun aWrongPartIsReplacedAndTheRightPartsAreLeftAlone() {
    val answer = """
      **1. Fill in the blank: If he ____ a human being, he would not have done this.**
      The correct answer is (c) had been. This is the third conditional.

      **2. What is the antonym of 'honorary'?**
      The antonym of 'honorary' is (d) official. 'Honorary' means given as an honor.

      **3. Which country is a party to the Golan Heights dispute?**
      (c) Syria.
    """.trimIndent()
    val hadBeen = key("প্রশ্ন: If he ––– a human being, he would not have done this. ক) is খ) was গ) had been ঘ) were উত্তর: had been")
    val q1 = "1. Fill in the blank: If he ___ a human being, he would not have done this. (a) was (b) were (c) had been (d) has been"
    val fixed = Adjudicator.enforceEach(answer, listOf(q1 to hadBeen, qHonorary to honorary), bengali = false)
    assertNotNull(fixed)
    fixed!!
    assertTrue(fixed, fixed.contains("The correct answer is (c) had been."))
    assertTrue(fixed, fixed.contains("**2. What is the antonym of 'honorary'?**\n(a) salaried"))
    assertFalse(fixed, fixed.contains("(d) official"))
    assertTrue(fixed, fixed.contains("**3. Which country is a party to the Golan Heights dispute?**\n(c) Syria."))
  }

  @Test fun bengaliNumberedPartsAreFoundToo() {
    val answer = "৩. বাংলাদেশে এ পর্যন্ত কতবার জরুরি অবস্থা ঘোষণা করা হয়েছে?\n(খ) ৩ বার\n\n৫. পদটির রচয়িতা কে?\n(খ) চণ্ডীদাস"
    val fixed = Adjudicator.enforceEach(answer, listOf(qEmergency to emergency, qChandidas to chandidas), bengali = true)!!
    assertTrue(fixed, fixed.contains("(ক) ৫"))
    assertFalse(fixed, fixed.contains("(খ) ৩ বার"))
    assertTrue(fixed, fixed.endsWith("(খ) চণ্ডীদাস"))
  }

  @Test fun anAnswerThatAgreesIsNotTouched() {
    assertNull(Adjudicator.enforceEach("৫. পদটির রচয়িতা কে?\nসঠিক উত্তর (খ) চণ্ডীদাস।", listOf(qChandidas to chandidas), bengali = true))
  }

  @Test fun theNoteNamesEachKeysOption() {
    val note = Adjudicator.keyNote(listOf(qHonorary to honorary), bengali = false)
    assertTrue(note, note.contains("What is the antonym of 'honorary'? → (a) salaried"))
  }

  @Test fun anOptionNamedWithTheWrongLetterGetsItsOwn() {
    val q5 = "5. Which metal catches fire when dropped in water? (a) Sodium (b) Magnesium (c) Radium (d) Uranium"
    val answer = "**5. Which metal catches fire when dropped in water?**\n(c) Sodium Sodium catches fire when dropped in water.\nAnswer: (c) Sodium"
    val fixed = Adjudicator.fixLetters(answer, listOf(qHonorary, q5))
    assertEquals(answer.replace("(c) Sodium", "(a) Sodium"), fixed)
  }

  @Test fun aBareNumberInBracketsBecomesItsOption() {
    assertEquals("উত্তর: (ক) ৫ বার।", Adjudicator.fixLetters("উত্তর: (৫) বার।", listOf(qEmergency, qGreenhouse)))
  }

  @Test fun rightLettersAndUnclearCasesAreLeftAlone() {
    val q5 = "5. Which metal catches fire when dropped in water? (a) Sodium (b) Magnesium (c) Radium (d) Uranium"
    val ok = "(a) Sodium. (c) Radium is radioactive, and (d) official is not the antonym."
    assertEquals(ok, Adjudicator.fixLetters(ok, listOf(qHonorary, q5)))
    // A numbered step is not an answer, even on a page whose options are numbers.
    val steps = "(1) First, add the two numbers together and divide."
    assertEquals(steps, Adjudicator.fixLetters(steps, listOf("1. কত? (ক) 1 (খ) 2 (গ) 3 (ঘ) 4")))
    // "৫" is an option in two questions with different letters: no way to tell which is meant.
    val two = listOf(qEmergency, "৬. কত? (ক) ২ (খ) ৫ (গ) ৬ (ঘ) ৮")
    assertEquals("উত্তর: (৫) বার।", Adjudicator.fixLetters("উত্তর: (৫) বার।", two))
  }

  @Test fun aQuestionsNumberIsPlainDigits() {
    assertEquals("3", PageRead.number(qEmergency))
    assertEquals("2", PageRead.number(qHonorary))
    assertNull(PageRead.number("(খ) প্রশ্ন দুই"))
  }
}
