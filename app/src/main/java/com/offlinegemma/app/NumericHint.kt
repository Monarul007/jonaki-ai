package com.offlinegemma.app

/**
 * The "this looks like arithmetic" hint, corrected by the planner.
 *
 * `Tutor.looksNumeric` is a word test: a number plus a how-many word. In Bengali, "কত সালে"
 * ("in which year") is a how-many word, so a history question with four year options reads as a sum.
 * Measured on the phone: that turned a lookup into a 13.5 s `workedSteps` call which wrote
 * JavaScript before rejecting it, and put a "calculated" chip on a history answer.
 *
 * The planner actually read the question. When it says "option question" and produced no
 * expression, the local hint is wrong and the turn is a lookup. Where the planner never ran
 * (an option question already complete), the model's own arithmetic verdict is kept.
 */
internal object NumericHint {
  fun numeric(local: Boolean, plannerRan: Boolean, choices: Boolean, expression: String?): Boolean {
    if (!local) return false
    if (plannerRan && choices && expression == null) return false
    return true
  }
}
