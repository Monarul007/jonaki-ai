package com.offlinegemma.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Real failures from the app's recorded answers (`evals/results`): trailing source lines the prompt
 * forbade, and answers that stop mid-sentence at the output ceiling.
 */
class AnswerTidyTest {

  @Test fun removesALabelledBengaliSourceLine() {
    val text = "ইলেকট্রোপ্লেটিং হলো এক ধাতুর ওপর অন্য ধাতুর প্রলেপ।\n\n" +
      "**সূত্র:** Salt bridge - Wikipedia — https://en.wikipedia.org/wiki/Salt_bridge"
    assertEquals("ইলেকট্রোপ্লেটিং হলো এক ধাতুর ওপর অন্য ধাতুর প্রলেপ।", AnswerTidy.stripTrailingSources(text, "answer only question (ক)"))
  }

  @Test fun removesAnUnlabelledUrlListAtTheEnd() {
    val text = "ফলাফল ১৫ : ২১ : ৯১।\n\n" +
      "*   USD to BDT Exchange Rate in 2026 — Monthly Averages | FxRates — https://fxrates.com/history/usd-to-bdt-rate/2026\n" +
      "*   Dollar to Taka — https://example.com/usd"
    assertEquals("ফলাফল ১৫ : ২১ : ৯১।", AnswerTidy.stripTrailingSources(text, "ratio share"))
  }

  @Test fun keepsAUrlThatIsPartOfTheAnswer() {
    val text = "The table is at https://example.com/table and the value in it is 5."
    assertEquals(text, AnswerTidy.stripTrailingSources(text, "what is the value"))
  }

  @Test fun keepsTheAddressWhenTheQuestionAskedForIt() {
    val text = "এটি দেখুন: https://example.com/book"
    assertEquals(text, AnswerTidy.stripTrailingSources(text, "বইয়ের লিংক দাও"))
  }

  @Test fun leavesACodeBlockAlone() {
    val text = "Try this:\n```html\n<a href=\"https://example.com\">x</a>\n```"
    assertEquals(text, AnswerTidy.stripTrailingSources(text, "make a demo"))
  }

  @Test fun neverRemovesEverything() {
    val text = "Source: https://example.com"
    assertEquals(text, AnswerTidy.stripTrailingSources(text, "question"))
  }

  @Test fun cutShortOnAMidSentenceEnding() {
    val text = "The user is asking me to answer a specific multiple-choice question. Let me look at " +
      "the passage carefully. The passage contains the question and its answer, and so the answer " +
      "is \"question\" (ক) - meaning \"question\" is"
    assertTrue(AnswerTidy.looksCutShort(text))
  }

  @Test fun notCutShortWhenTheBengaliSentenceClosed() {
    val text = "আলোর প্রতিফলন হলো আলো কোনো পৃষ্ঠে পড়ে ফিরে আসা। ".repeat(4).trim()
    assertFalse(AnswerTidy.looksCutShort(text))
  }

  @Test fun notCutShortForAShortAnswer() {
    assertFalse(AnswerTidy.looksCutShort("২৫"))
    assertFalse(AnswerTidy.looksCutShort("হ্যাঁ"))
  }

  @Test fun notCutShortWhenTheAppAlreadySaidItStopped() {
    val text = "উত্তর শুরু হলো এবং অনেক অংশ লেখা হয়েছে। ".repeat(6) + "\n\n" + ChatController.STOPPED_BN
    assertFalse(AnswerTidy.looksCutShort(text))
  }

  @Test fun notCutShortForTheTutorsNextLine() {
    val text = "Explanation follows here and it is long enough to look like prose without a stop\n\n" +
      "NEXT: What is the next question about this topic? | Why does it happen this way?"
    assertFalse(AnswerTidy.looksCutShort(text))
  }

  @Test fun notCutShortForADisplayedFormula() {
    val text = "সমাধান: সাধারণ অনুপাত ১/৩, তাই দশম পদটি হবে নিচের সূত্রে\n\n\$\$a_{10} = \\frac{1}{243}\$\$"
    assertFalse(AnswerTidy.looksCutShort(text))
  }

  @Test fun cutShortWhenItStopsOnAComma() {
    val text = "The process has three stages in the factory and the first stage is heating the crushed " +
      "ore in a furnace, then the second stage is,"
    assertTrue(AnswerTidy.looksCutShort(text))
  }

  @Test fun notCutShortForAnAnswerThatEndsWithARequestedLink() {
    val text = "বইটির বিস্তারিত তথ্য এখানে পাবেন, অধ্যায়ভিত্তিক সব লেখা এক জায়গায় গোছানো আছে: https://example.com/books"
    assertFalse(AnswerTidy.looksCutShort(text))
  }

  @Test fun continuationDropsTheEchoedTail() {
    val base = "Water is purified in three stages: filtration, boiling and then distilled water conducts electricity only weakly"
    val more = "conducts electricity only weakly, because pure water has almost no ions."
    assertEquals(
      "Water is purified in three stages: filtration, boiling and then distilled water conducts electricity only weakly, because pure water has almost no ions.",
      AnswerTidy.joinContinuation(base, more),
    )
  }

  @Test fun continuationJoinsCleanlyWithoutAnOverlap() {
    assertEquals("The answer is 5. It also applies to gases.", AnswerTidy.joinContinuation("The answer is 5.", "It also applies to gases."))
  }
}
