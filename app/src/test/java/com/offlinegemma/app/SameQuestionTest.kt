package com.offlinegemma.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The past-paper card and the "exact question first" rule need the asked question to BE the key's. */
class SameQuestionTest {
  private fun key(text: String) = Adjudicator.answerKey(Knowledge.Passage("bdniyog", "t", text))!!

  @Test fun shortQuestionWithOneContentWord() {
    val k = key("প্রশ্ন: ইস্ট কি? ক) একটি ভাইরাস খ) একটি ছত্রাক গ) একটি ব্যাকটেরিয়া ঘ) একটি ফার্ন উত্তর: একটি ছত্রাক")
    assertTrue(Adjudicator.sameQuestion(k, "ইস্ট কি?"))
  }

  @Test fun quotedWordInTheExamQuestion() {
    val k = key("প্রশ্ন: 'সিএফসি' কী ক্ষতি করে? ক) বায়ুর তাপ বৃদ্ধি করে খ) এসিড বৃষ্টিপাত ঘটায় গ) ওজোন স্তর ধ্বংস করে ঘ) রক্তের অক্সিজেন পরিবহন ক্ষমতা হ্রাস করে উত্তর: ওজোন স্তর ধ্বংস করে")
    assertTrue(Adjudicator.sameQuestion(k, "সিএফসি কী ক্ষতি করে?"))
  }

  @Test fun differentQuestionAboutTheSameThing() {
    val k = key("প্রশ্ন: 'সিএফসি' কী ক্ষতি করে? ক) বায়ুর তাপ বৃদ্ধি করে খ) এসিড বৃষ্টিপাত ঘটায় গ) ওজোন স্তর ধ্বংস করে ঘ) রক্তের অক্সিজেন পরিবহন ক্ষমতা হ্রাস করে উত্তর: ওজোন স্তর ধ্বংস করে")
    assertFalse(Adjudicator.sameQuestion(k, "সিএফসি এর পূর্ণরূপ কী?"))
    assertFalse(Adjudicator.sameQuestion(k, "হাই"))
  }
}

/** Against the real bundled pack: the exact past question must be among the candidates searched. */
class ExactQuestionInPackTest {
  private val pack = java.io.File("src/main/assets/knowledge.pack")

  private fun exact(q: String) = Knowledge.searchFile(pack, q, 8)
    .firstOrNull { p -> Adjudicator.answerKey(p)?.let { Adjudicator.sameQuestion(it, q) } == true }

  @Test fun cfc() {
    val all = Knowledge.searchFile(pack, "সিএফসি কী ক্ষতি করে?", 8)
    all.forEach { println("CAND " + it.text.take(70)) }
    assertTrue(exact("সিএফসি কী ক্ষতি করে?") != null)
  }

  @Test fun yeast() { assertTrue(exact("ইস্ট কি?") != null) }
}
