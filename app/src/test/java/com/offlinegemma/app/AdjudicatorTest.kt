package com.offlinegemma.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The adjudicator decides whether a study passage settles a question. These cases are the real ones
 * from the device logs, because that decision is what made a wrong answer possible.
 */
class AdjudicatorTest {
  private fun p(text: String, source: String = "biddabari") = Knowledge.Passage(source, "exam", text)

  private val districtKey = p(
    "প্রশ্ন: বাংলাদেশের মুক্তিযুদ্ধের সময় প্রথম কোন জেলা শত্রুমুক্ত হয়? " +
      "ক) মাগুরা খ) মেহেরপুর গ) যশোর ঘ) ময়মনসিংহ উত্তর: যশোর",
  )

  @Test fun readsTheAnswerFromAnAnswerKey() {
    val key = Adjudicator.answerKey(districtKey)
    assertNotNull(key)
    assertEquals("যশোর", key!!.answer)
    assertTrue(key.question.contains("প্রথম কোন জেলা"))
  }

  @Test fun ordinaryProseIsNotAnAnswerKey() {
    assertNull(Adjudicator.answerKey(p("সালোকসংশ্লেষণ হলো সেই প্রক্রিয়া যেখানে উদ্ভিদ খাদ্য তৈরি করে।")))
  }

  /** The exact question that produced a wrong answer on the device. */
  @Test fun theDistrictQuestionIsRecognisedAsAnswered() {
    val key = Adjudicator.answerKey(districtKey)!!
    assertTrue(Adjudicator.answers(key, "বাংলাদেশের মুক্তিযুদ্ধের সময় প্রথম কোন জেলা শত্রুমুক্ত হয়"))
    // …and also when the ASR mangles a word, as it did: "কুন" for "কোন".
    assertTrue(Adjudicator.answers(key, "বাংলাদেশের মুক্তিযুদ্ধের সময় প্রথম কুন জেলা শত্রুমুক্ত হয়"))
  }

  @Test fun anUnrelatedQuestionIsNotClaimedAsAnswered() {
    val key = Adjudicator.answerKey(districtKey)!!
    assertFalse(Adjudicator.answers(key, "সালোকসংশ্লেষণ কী"))
    assertFalse(Adjudicator.answers(key, "what is the capital of France"))
  }

  /**
   * "Give the first 10 lines of Tagore's Sonar Tori" shared three words with an exam question whose key
   * is "সোনার তরী". The key bound, the web pages holding the poem were dropped, and the answer was
   * "সোনার তরী" ten times. A key whose answer the student already wrote is a different question.
   */
  @Test fun aKeyWhoseAnswerIsAlreadyInTheQuestionDoesNotBind() {
    val poemKey = Adjudicator.answerKey(p(
      "প্রশ্ন: ‘একখানি ছোট ক্ষেত আমি একেলা’– রবীন্দ্রনাথ ঠাকুরের কোন কবিতার চরণ? ক) সোনার তরী খ) চিত্রা " +
        "গ) মানসী ঘ) বলাকা উত্তর: সোনার তরী ব্যাখ্যা: ‘একখানি ছোট ক্ষেত আমি একেলা; চারদিকে বাঁকা জল করিছে খেলা।’",
    ))!!
    assertEquals("সোনার তরী", poemKey.answer) // the explanation is not part of the answer
    assertFalse(Adjudicator.answers(poemKey, "রবীন্দ্রনাথ ঠাকুরের 'সোনার তরী' কবিতার প্রথম ১০ লাইন দাও।"))
    // …while the question the key was written for still binds.
    assertTrue(Adjudicator.answers(poemKey, "‘একখানি ছোট ক্ষেত আমি একেলা’ রবীন্দ্রনাথ ঠাকুরের কোন কবিতার চরণ"))
    val authorKey = Adjudicator.answerKey(p("প্রশ্ন: ‘সোনার তরী’ কবিতাটি কার লেখা? উত্তর: রবীন্দ্রনাথ ঠাকুর ব্যাখ্যা: কবিগুরু"))!!
    assertFalse(Adjudicator.answers(authorKey, "রবীন্দ্রনাথ ঠাকুরের 'সোনার তরী' কবিতার প্রথম ১০ লাইন দাও।"))
  }

  /** Options carry the answer by design; only the question's own words count as "already written". */
  @Test fun aMultipleChoiceQuestionStillBindsThoughItsOptionsNameTheAnswer() {
    val key = Adjudicator.answerKey(p("প্রশ্ন: 'পৃথিবী' শব্দের সমার্থক কোনটি? ক) অবনী খ) অম্বর গ) অনল ঘ) অর্ণব উত্তর: অবনী"))!!
    assertTrue(Adjudicator.answers(key, "'পৃথিবী' শব্দের সমার্থক কোনটি? (ক) অবনী (খ) অম্বর (গ) অনল (ঘ) অর্ণব"))
    val en = Adjudicator.answerKey(p("প্রশ্ন: What is the antonym of honorary? (a) salaried (b) voluntary উত্তর: salaried"))!!
    assertTrue(Adjudicator.answers(en, "What is the antonym of 'honorary'? (a) salaried (b) voluntary (c) respected"))
  }

  /** The failure: the study key said যশোর and the answer said ঝিনাইদহ. */
  @Test fun aWrongAnswerContradictsTheKey() {
    val key = Adjudicator.answerKey(districtKey)!!
    assertTrue(Adjudicator.contradicts("মুক্তিযুদ্ধে প্রথম শত্রুমুক্ত জেলা হিসেবে ঝিনাইদহকে উল্লেখ করা হয়েছে।", key))
  }

  @Test fun theRightAnswerDoesNotContradictTheKey() {
    val key = Adjudicator.answerKey(districtKey)!!
    assertFalse(Adjudicator.contradicts("বাংলাদেশের মুক্তিযুদ্ধের সময় প্রথম শত্রুমুক্ত জেলা হলো যশোর।", key))
    // The option label alone is enough, which is how a short answer usually appears.
    assertFalse(Adjudicator.contradicts("যশোর", key))
  }
}
