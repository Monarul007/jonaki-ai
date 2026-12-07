package com.offlinegemma.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NumericHintTest {

  @Test fun aPlainHowManyQuestionStaysNumeric() {
    assertTrue(NumericHint.numeric(local = true, plannerRan = true, choices = false, expression = null))
  }

  @Test fun aYearQuestionWithOptionsIsALookup() {
    // "কত সালে" (which year) + four year options: the measured 13.5 s workedSteps misfire.
    assertFalse(NumericHint.numeric(local = true, plannerRan = true, choices = true, expression = null))
  }

  @Test fun aRealMathsChoiceKeepsItsExpression() {
    assertTrue(NumericHint.numeric(local = true, plannerRan = true, choices = true, expression = "((20 * 12) + (15 * 11)) / 35"))
  }

  @Test fun withoutThePlannerTheModelsOwnVerdictIsKept() {
    assertTrue(NumericHint.numeric(local = true, plannerRan = false, choices = true, expression = null))
  }

  @Test fun noLocalHintIsNeverNumeric() {
    assertFalse(NumericHint.numeric(local = false, plannerRan = true, choices = false, expression = null))
  }
}
