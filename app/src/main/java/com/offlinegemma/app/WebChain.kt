package com.offlinegemma.app

/**
 * The order the web is tried in, kept apart from the network code so it is unit-tested:
 *
 * - **Search:** DuckDuckGo first; when it fails or finds nothing, Jina search (only with the user's key).
 * - **Read a page:** the page itself first; when it fails, is blocked or comes back empty (a JavaScript
 *   page), Jina's reader.
 *
 * Each step's failure is remembered, so when every step fails the caller sees the FIRST error (the
 * one about the main provider), not a confusing one from the last fallback.
 */
object WebChain {
  /** Runs [steps] in order and returns the first answer [good] accepts, else the last answer, else throws. */
  suspend fun <T> first(steps: List<Pair<String, suspend () -> T?>>, good: (T) -> Boolean, trace: (String) -> Unit = {}): T {
    var firstError: Throwable? = null
    var lastAnswer: T? = null
    for ((name, step) in steps) {
      val r = runCatching { step() }
      val v = r.getOrNull()
      when {
        r.isFailure -> {
          val e = r.exceptionOrNull()!!
          if (e is kotlin.coroutines.cancellation.CancellationException) throw e
          trace("$name failed: ${e.message ?: e::class.simpleName}")
          if (firstError == null) firstError = e
        }
        v == null -> trace("$name: nothing")
        good(v) -> { trace("$name: ok"); return v }
        else -> { trace("$name: unusable"); if (lastAnswer == null) lastAnswer = v }
      }
    }
    return lastAnswer ?: throw (firstError ?: java.io.IOException("no web provider answered"))
  }
}
