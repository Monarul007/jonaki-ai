package com.offlinegemma.app

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** The model stopped making progress: nothing written or thought for longer than allowed. */
class StallException(message: String) : Exception(message)

/**
 * Collects an answer stream and stops it only when it STALLS, not when it is merely long.
 *
 * The old guard was a fixed 5 minutes for the whole answer. On a slow phone a maths answer that was
 * writing steadily — the compound-interest working — was cut at minute 5 every time, while a stuck
 * engine would have been caught just as well by "nothing new for a minute".
 *
 * [progress] reports other activity that is not on screen (the model's hidden reasoning while it
 * thinks): any change counts as progress, so a thinking turn is not mistaken for a stuck one.
 */
object StallGuard {
  suspend fun <T> collect(
    flow: Flow<T>,
    firstMs: Long,
    gapMs: Long,
    progress: () -> Int = { 0 },
    pollMs: Long = 1_000,
    onEach: suspend (T) -> Unit,
  ) = coroutineScope {
    var last = System.currentTimeMillis()
    var started = false
    var seen = progress()
    val dog = launch {
      while (isActive) {
        delay(pollMs)
        val p = progress()
        if (p != seen) { seen = p; started = true; last = System.currentTimeMillis() }
        val idle = System.currentTimeMillis() - last
        val limit = if (started) gapMs else firstMs
        if (idle > limit) throw StallException("no progress for ${idle / 1000} s")
      }
    }
    flow.collect { v ->
      started = true
      last = System.currentTimeMillis()
      onEach(v)
    }
    dog.cancel()
  }
}

/**
 * A reply that has fallen into a loop: the same short piece written over and over. Measured on the
 * phone: asked about a binary screenshot, the model began a string of 0s and 1s and never stopped —
 * thousands of "1" until the time limit. Streaming kept "progressing", so the stall guard could not
 * see it. Structure only: a piece of up to [MAX_PERIOD] characters repeated to fill [WINDOW].
 */
object LoopGuard {
  private const val WINDOW = 240
  private const val MAX_PERIOD = 24

  /** Where the loop in [text] starts, or null when its end is not a loop. */
  fun loopStart(text: String): Int? = exactLoop(text) ?: fuzzyLoop(text)

  private fun exactLoop(text: String): Int? {
    if (text.length < WINDOW) return null
    val tail = text.substring(text.length - WINDOW)
    val period = (1..MAX_PERIOD).firstOrNull { p -> (p until tail.length).all { i -> tail[i] == tail[i - p] } }
      ?: return null
    // Walk back to where the repetition began.
    var start = text.length - WINDOW
    while (start > 0 && text[start - 1] == text[start - 1 + period]) start--
    return start
  }

  // A loop that wobbles: measured on the phone, a maths answer wrote "\frac{১}{৫} × ৯৮০০ =" for a whole
  // screen, sometimes as "\frac{১/৫}", so no exact period existed. Ordinary writing almost never reuses
  // the same 8-character pieces; a loop is made of little else.
  private const val FUZZY_WINDOW = 400
  private const val GRAM = 8
  private const val STEP = 100

  private fun repetitive(s: String): Boolean {
    val n = s.length - GRAM + 1
    if (n <= 0) return false
    val distinct = HashSet<String>(n)
    for (i in 0 until n) distinct += s.substring(i, i + GRAM)
    return distinct.size * 4 < n
  }

  private fun fuzzyLoop(text: String): Int? {
    if (text.length < FUZZY_WINDOW) return null
    var start = text.length - FUZZY_WINDOW
    if (!repetitive(text.substring(start))) return null
    // Walk back while the window before is still the loop, so the student keeps the real text.
    while (start - STEP >= 0 && repetitive(text.substring(start - STEP, start - STEP + FUZZY_WINDOW))) start -= STEP
    return start
  }
}
