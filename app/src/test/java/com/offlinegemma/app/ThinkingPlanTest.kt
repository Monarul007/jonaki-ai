package com.offlinegemma.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThinkingPlanTest {

  private fun wanted(
    numeric: Boolean = true,
    enabled: Boolean = true,
    voice: Boolean = false,
    computed: Boolean = false,
    calcNote: String = "",
    sourcesInHand: Boolean = false,
    choices: Boolean = false,
  ) = ThinkingPlan.wanted(numeric, enabled, voice, computed, calcNote, sourcesInHand, choices)

  @Test fun aWordProblemWithNothingInHandThinks() {
    assertTrue(wanted())
  }

  @Test fun aSourcedQuestionDoesNotThink() {
    // The measured failure: a BCS/NTRCA option question with web sources, think on, ~296 s, 89-char stub.
    assertFalse(wanted(sourcesInHand = true))
  }

  @Test fun aMultipleChoiceQuestionDoesNotThink() {
    assertFalse(wanted(choices = true))
  }

  @Test fun nothingToThinkAboutOnceTheCalculatorRan() {
    assertFalse(wanted(computed = true))
    assertFalse(wanted(calcNote = "ধাপ ১: ..."))
  }

  @Test fun theSwitchAndTheModalityStillWin() {
    assertFalse(wanted(enabled = false))
    assertFalse(wanted(voice = true))
    assertFalse(wanted(numeric = false))
  }
}
