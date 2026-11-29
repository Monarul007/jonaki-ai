package com.offlinegemma.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression tests for the bugs fixed before the agent harness (see the harness plan, "fix-now"). */
class FixNowTest {

  @Test
  fun identityAnswersOnlyQuestionsAboutJonaki() {
    // Still identity questions.
    assertNotNull(Tutor.identityAnswer("Who made you?", false))
    assertNotNull(Tutor.identityAnswer("who is your developer", false))
    assertNotNull(Tutor.identityAnswer("তুমি কে?", true))
    assertNotNull(Tutor.identityAnswer("তোমাকে কে তৈরি করেছে?", true))
    assertNotNull(Tutor.identityAnswer("তুমি কোন মডেল ব্যবহার করো?", true))
    // Real questions about other people and things: never hijacked.
    assertNull(Tutor.identityAnswer("Who is the founder of Microsoft?", false))
    assertNull(Tutor.identityAnswer("Who is the creator of Python?", false))
    assertNull(Tutor.identityAnswer("তাজমহল কে তৈরি করেছেন?", true))
    assertNull(Tutor.identityAnswer("পদ্মা সেতু কে বানিয়েছে?", true))
    assertNull(Tutor.identityAnswer("কোন মডেলের গাড়ি সবচেয়ে জনপ্রিয়?", true))
    assertNull(Tutor.identityAnswer("ফেসবুকের ডেভেলপার কে?", true))
  }

  @Test
  fun aPhotographedPageIsNotACodeProblem() {
    assertFalse(Tutor.looksLikeCodeProblem("solve this", hasImage = true))
    assertFalse(Tutor.looksLikeCodeProblem("answer this question", hasImage = true))
    assertTrue(Tutor.looksLikeCodeProblem("solve this leetcode problem", hasImage = true))
    assertTrue(Tutor.looksLikeCodeProblem("write a function to solve this", hasImage = false))
  }
}
