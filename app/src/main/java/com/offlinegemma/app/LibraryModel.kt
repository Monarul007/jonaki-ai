package com.offlinegemma.app

import com.offlinegemma.explainer.lesson.LessonModel

/**
 * Lends the app's Gemma model to the library's "Explain this" lessons. Each lesson call is a
 * one-shot side call (it closes the open chat), so [release] rebuilds the chat afterwards.
 */
class LibraryModel(private val app: App) : LessonModel {
  override val isReady: Boolean get() = app.chat.ready

  override suspend fun write(prompt: String, role: String, maxOutput: Int): String =
    app.gemma.oneShot(prompt, maxOutput = maxOutput, role = role, timeoutMs = LESSON_TIMEOUT_MS)

  override fun release() = app.chat.resumeModel()

  private companion object {
    /** A scene in Bengali can take a while on a slow phone; a stuck call still ends. */
    const val LESSON_TIMEOUT_MS = 180_000L
  }
}
