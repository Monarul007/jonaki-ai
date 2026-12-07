package com.offlinegemma.app

/**
 * When a hidden reasoning pass is worth its time on a phone.
 *
 * Measured on the app's own recorded turns: a sourced multiple-choice question with thinking on ran
 * ~296 s and ended as an 89-character stub, while the same kind of turn without thinking finishes in
 * tens of seconds. Reasoning is for setting up a word problem the phone could not compute — not for
 * reading sources (already in hand), not for picking an option, and not when the calculator has
 * already worked the answer out.
 */
internal object ThinkingPlan {

  fun wanted(
    /** The turn needs arithmetic by meaning (model or local hint), not merely because it has digits. */
    numeric: Boolean,
    /** The per-chat Think switch. */
    enabled: Boolean,
    voice: Boolean,
    /** The planner produced an expression that was checked and computed. */
    computed: Boolean,
    /** The phone's own steps are already in the prompt (`workedSteps`). */
    calcNote: String,
    /** Study or web passages are already in the prompt. */
    sourcesInHand: Boolean,
    /** A multiple-choice question: the answer is a pick, and the 512-token choice cap is shared with
     *  the reasoning tokens, so thinking can leave no room for the answer itself. */
    choices: Boolean,
  ): Boolean =
    numeric && enabled && !voice && !computed && calcNote.isBlank() && !sourcesInHand && !choices
}
