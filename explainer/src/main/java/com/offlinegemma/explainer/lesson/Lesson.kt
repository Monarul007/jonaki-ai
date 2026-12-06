package com.offlinegemma.explainer.lesson

/**
 * A lesson: a few short scenes that explain one passage or one question.
 *
 * The model never writes code and never draws. It writes plain tagged lines (see [LessonText]), and
 * the app turns each tag into one of a fixed set of native visuals. A line the app does not know is
 * shown as plain text, so a slightly wrong answer still reads well instead of failing.
 */
data class Lesson(val title: String, val scenes: List<Scene>)

data class Scene(val title: String, val parts: List<Part>)

/** One ring of a [Part.Rings] picture: its name (may be blank) and how many dots sit on it. */
data class Ring(val name: String, val count: Int)

data class PickOption(val label: String, val rings: List<Ring>, val note: String)

sealed interface Part {
  /** A sentence or two in everyday words. */
  data class Say(val text: String) : Part
  /** Key points, shown as a numbered card list. */
  data class Points(val items: List<String>) : Part
  /** A small table; the first row is the header. */
  data class Table(val rows: List<List<String>>) : Part
  /** A worked example, one step per line. */
  data class Steps(val items: List<String>) : Part
  /** Things in order, joined by arrows: a process, or cause and effect. */
  data class Flow(val items: List<String>) : Part
  /** A centre with dots on rings around it. */
  data class Rings(val label: String, val rings: List<Ring>) : Part
  /** Choices the student taps; each shows its own rings and note. */
  data class Pick(val options: List<PickOption>) : Part
  /** A common mistake or a thing to keep in mind. */
  data class Remember(val text: String) : Part
  /** A question with one right option. */
  data class Quiz(val question: String, val options: List<String>, val answer: Int) : Part
  /** A picture from the book itself (added by the app, never by the model). */
  data class Picture(val path: String, val caption: String) : Part
}

/** What to explain. [source] is the book's own text the lesson must stay true to (may be empty). */
data class LessonRequest(
  /** The student's question, or the heading of the passage they tapped. */
  val topic: String,
  /** The passage (book text without markup). Empty when nothing in the books matched. */
  val source: String,
  /** Where the passage is, shown above the lesson ("রসায়ন · পৃষ্ঠা ৪৬"). */
  val where: String = "",
  /** A picture from the same book page, "bookId/fig/p046_1.webp", shown in the first scene. */
  val picture: String? = null,
  val pictureCaption: String = "",
  /**
   * A whole topic, cut into pieces: when set, the lesson has one scene per piece (in order) and ends
   * with a self-check, instead of a plan the model makes for one passage.
   */
  val parts: List<TopicPart> = emptyList(),
) {
  /** Bengali when the topic or passage is written in Bengali letters. */
  val bengali: Boolean get() = (topic + source + parts.firstOrNull()?.text.orEmpty()).any { it in 'ঀ'..'৿' }
}

/** One piece of a topic: its sub-heading, its book text, and a picture from it ("bookId/fig/…"). */
data class TopicPart(val title: String, val text: String, val picture: String? = null, val pictureCaption: String = "")

/** The lesson's outline, from the planning call. */
data class Plan(val title: String, val scenes: List<PlannedScene>)

/** [look]: the picture type the plan chose for the scene (a tag such as TABLE), "" when it chose none. */
data class PlannedScene(val title: String, val idea: String, val look: String = "")
