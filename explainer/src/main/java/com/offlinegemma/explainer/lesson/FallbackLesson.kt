package com.offlinegemma.explainer.lesson

/**
 * A lesson made with no AI at all: the book's own sentences, one scene per piece of the topic (the
 * first sentences as the plain idea, the next ones as key points). Nothing is invented, so it is safe to
 * show whenever the model is missing, not ready, or fails. The topic's interactive scenes are shown with
 * it as usual, because they never needed the model.
 */
object FallbackLesson {
  private const val SAY_CHARS = 260
  private const val POINTS = 3

  fun build(r: LessonRequest): Lesson? {
    val pieces = when {
      r.parts.isNotEmpty() -> r.parts.map { it.title to it.text }
      r.source.isNotBlank() -> listOf(r.topic to r.source)
      else -> return null
    }
    val scenes = pieces.mapNotNull { (title, text) ->
      val sentences = sentences(text)
      if (sentences.isEmpty()) return@mapNotNull null
      val say = StringBuilder()
      var k = 0
      while (k < sentences.size && (say.isEmpty() || say.length + sentences[k].length <= SAY_CHARS)) { say.append(sentences[k]).append(' '); k++ }
      val points = sentences.drop(k).take(POINTS)
      Scene(title, buildList {
        add(Part.Say(say.toString().trim()))
        if (points.isNotEmpty()) add(Part.Points(points))
      })
    }
    return if (scenes.isEmpty()) null else Lesson(r.topic, scenes)
  }

  /** Sentences of book text, ends kept ("।", "?", "!", or ". " in English). List lines are sentences too. */
  internal fun sentences(text: String): List<String> =
    text.lines().map { it.trim().removePrefix("• ").trim() }.filter { it.isNotEmpty() }
      .flatMap { line -> Regex("""[^।?!]+[।?!]+|[^।?!]+$""").findAll(line).map { it.value.trim() }.toList() }
      .filter { it.length > 3 }
}
