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

  /**
   * The three wrong keys from the 2026-11-30 trust test, verbatim from the pack. Each shared two or
   * more words with the student's question and bound, and each time the web results were dropped.
   */
  @Test fun aKeyAboutADifferentQuotedWordDoesNotBind() {
    val key = Adjudicator.answerKey(p("প্রশ্ন: ব্যাকরণ শব্দটি কোন ভাষা থেকে বাংলা ভাষায় এসেছে? ক) নব্য ভারতীয় আর্যভাষা খ) ফারসি গ) সংস্কৃত ঘ) অসমীয়া উত্তর: সংস্কৃত"))!!
    assertFalse(Adjudicator.answers(key, "'পেয়ারা' শব্দটি কোন ভাষা থেকে এসেছে?"))
  }

  @Test fun aNotQuestionDoesNotAnswerAnIsQuestion() {
    val key = Adjudicator.answerKey(p(
      "প্রশ্ন: ‘অদিতি’ শব্দের সমার্থক শব্দ নয় কোনটি? ক) পৃথ্বী খ) নীর গ) ক্ষিতি ঘ) অবনী উত্তর: নীর ব্যাখ্যা: ‘অদিতি’ শব্দের অর্থ পৃথিবী।",
    ))!!
    assertEquals("নীর", key.answer)
    assertFalse(Adjudicator.answers(key, "'পৃথিবী' শব্দের সমার্থক কোনটি? (ক) অবনী (খ) অম্বর (গ) অনল (ঘ) অর্ণব"))
    // Same word, opposite question: still no.
    assertFalse(Adjudicator.answers(key, "‘অদিতি’ শব্দের সমার্থক শব্দ কোনটি?"))
    assertTrue(Adjudicator.answers(key, "‘অদিতি’ শব্দের সমার্থক শব্দ নয় কোনটি?"))
  }

  @Test fun wordsInTheOptionsDoNotMakeAMatch() {
    val key = Adjudicator.answerKey(p("প্রশ্ন: May Bangladesh prosper ______ ক) day to day খ) day by day গ) day with day ঘ) day on day উত্তর: day by day"))!!
    assertFalse(Adjudicator.answers(key, "Which date is observed as July Martyrs' Day in Bangladesh? (a) 1 July (b) 29 July (c) 5 August (d) 16 July"))
  }

  @Test fun theRightKeysFromTheTrustTestStillBind() {
    val honorary = Adjudicator.answerKey(p("প্রশ্ন: The antonym of ‘Honorary’ is– ক) Literary খ) Honorable গ) Salaried ঘ) Official উত্তর: Salaried"))!!
    assertTrue(Adjudicator.answers(honorary, "What is the antonym of 'honorary'? (a) salaried (b) voluntary (c) respected (d) official"))
    val metal = Adjudicator.answerKey(p("প্রশ্ন: প্রকৃতিতে সবচেয়ে বেশি পাওয়া যায় কোন ধাতু? ক) লোহা খ) দস্তা গ) পটাশিয়াম ঘ) অ্যালুমিনিয়াম উত্তর: অ্যালুমিনিয়াম"))!!
    assertTrue(Adjudicator.answers(metal, "প্রকৃতিতে সবচেয়ে বেশি পাওয়া যায় কোন ধাতু?"))
  }

  /**
   * The two answers from the 2026-11-30 rerun, verbatim: the RIGHT key was bound and the model still
   * picked another option. The key is official, so the app shows it instead of the contradiction.
   */
  @Test fun anAnswerThatPicksAnotherOptionThanTheKeyIsReplaced() {
    val q = "'পৃথিবী' শব্দের সমার্থক কোনটি? (ক) অবনী (খ) অম্বর (গ) অনল (ঘ) অর্ণব"
    val key = Adjudicator.answerKey(p(
      "প্রশ্ন: 'পৃথিবী' শব্দের সমার্থক কোনটি? ক) অবনী খ) অম্বর গ) অনল ঘ) অর্ণব উত্তর: অবনী ব্যাখ্যা: অবনী অর্থ পৃথিবী; অর্ণব অর্থ সমুদ্র।",
    ))!!
    val wrong = "(ঘ) অর্ণব\n\n'পৃথিবী' শব্দের সমার্থক শব্দ হিসেবে 'অর্ণব' সঠিক। অন্যান্য বিকল্পগুলি (অবনী, অম্বর, অনল) সরাসরি পৃথিবী বোঝায় না।"
    val fixed = Adjudicator.enforce(wrong, key, q, bengali = true)!!
    assertTrue(fixed, fixed.startsWith("(ক) অবনী"))
    assertTrue(fixed, fixed.contains("অর্ণব অর্থ সমুদ্র")) // the pack's own explanation
    assertFalse(fixed, fixed.contains("'অর্ণব' সঠিক"))     // the wrong reasoning is gone
    assertNull(Adjudicator.enforce("(ক) অবনী\n\nঅবনী অর্থ পৃথিবী।", key, q, bengali = true))
  }

  /** The 1956 question: the key was bound, the model wrote nothing, and the student got "sorry". */
  @Test fun aBlankAnswerWithABoundKeyShowsTheKey() {
    val q = "পাকিস্তান সরকার কত সালে বাংলাকে অন্যতম রাষ্ট্রভাষা হিসেবে স্বীকৃতি দেয়? (ক) ১৯৫২ (খ) ১৯৫৪ (গ) ১৯৫৬ (ঘ) ১৯৬২"
    val key = Adjudicator.Key("১৯৫৬", "পাকিস্তান সরকার কত সালে বাংলাকে অন্যতম রাষ্ট্রভাষা হিসেবে স্বীকৃতি দেয়?")
    val fixed = Adjudicator.enforce("", key, q, bengali = true)!!
    assertTrue(fixed, fixed.startsWith("(গ) ১৯৫৬"))
  }

  @Test fun optionsMatchTheKeyWhateverTheCapitals() {
    val q = "What is the antonym of 'honorary'? (a) salaried (b) voluntary (c) respected (d) official"
    val key = Adjudicator.answerKey(p("প্রশ্ন: The antonym of ‘Honorary’ is– ক) Literary খ) Honorable গ) Salaried ঘ) Official উত্তর: Salaried"))!!
    val fixed = Adjudicator.enforce("(c) respected. The word 'honorary' means given for honor or respect.", key, q, bengali = false)!!
    assertTrue(fixed, fixed.startsWith("(a) salaried"))
    assertNull(Adjudicator.enforce("(a) salaried. An honorary post is unpaid.", key, q, bengali = false))
  }

  @Test fun anAnswerWithoutOptionsThatNeverStatesTheKeyIsReplaced() {
    val q = "প্রকৃতিতে সবচেয়ে বেশি পাওয়া যায় কোন ধাতু?"
    val key = Adjudicator.answerKey(p("প্রশ্ন: প্রকৃতিতে সবচেয়ে বেশি পাওয়া যায় কোন ধাতু? ক) লোহা খ) দস্তা গ) পটাশিয়াম ঘ) অ্যালুমিনিয়াম উত্তর: অ্যালুমিনিয়াম"))!!
    val fixed = Adjudicator.enforce("প্রকৃতিতে সবচেয়ে বেশি পাওয়া যায় লোহা।", key, q, bengali = true)!!
    assertTrue(fixed, fixed.startsWith("অ্যালুমিনিয়াম"))
    assertNull(Adjudicator.enforce("উত্তর: অ্যালুমিনিয়াম", key, q, bengali = true))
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
