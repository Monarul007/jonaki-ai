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

  // ---- interactive parts: the student does something, for any subject ----

  /**
   * A formula the student plays with: one slider per value, the answer, and a graph of the answer
   * against the first value. [formula] is plain arithmetic the app parsed itself (see [Formula]).
   */
  data class Try(val label: String, val result: String, val formulaText: String, val formula: Formula, val values: List<TryValue>, val unit: String) : Part
  /** Moving particles in a box, in 1 to 4 states the student switches between, with a speed control. */
  data class Particles(val states: List<ParticleState>) : Part
  /** Steps the student puts in the right order (shown shuffled). */
  data class Order(val items: List<String>) : Part
  /** Pairs the student matches: each left item with its right item. */
  data class Match(val pairs: List<Pair<String, String>>) : Part
  /** Things the student sorts into groups. */
  data class Sort(val groups: List<Pair<String, List<String>>>) : Part
  /** Real numbers compared as bars. */
  data class Bars(val bars: List<Bar>) : Part
}

/** One value of a [Part.Try]: its name in the formula, a label, where it starts, its range and unit. */
data class TryValue(val name: String, val label: String, val start: Double, val min: Double, val max: Double, val unit: String)

/** How particles sit: fixed in place and shaking, close but sliding, far apart and flying, or two kinds mixing. */
enum class Arrangement { PACKED, LOOSE, FREE, MIX }

/** One state of a [Part.Particles]: its label, arrangement and speed (0 = still, 1 = normal, 3 = very fast). */
data class ParticleState(val label: String, val arrangement: Arrangement, val speed: Double)

data class Bar(val label: String, val value: Double, val unit: String)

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
  /** Interactive scenes (bundled scene ids) to show in the lesson; they work without the AI model. */
  val demos: List<String> = emptyList(),
  /** The lesson blueprint chosen for it (see assets/visual/blueprints.json), or null. */
  val blueprint: String? = null,
  /** Starting values for the demos' simulations, "sim_id.param" -> value, already checked. */
  val demoSettings: Map<String, Double> = emptyMap(),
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
