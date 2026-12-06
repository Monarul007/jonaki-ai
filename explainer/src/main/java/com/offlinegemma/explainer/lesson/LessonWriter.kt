package com.offlinegemma.explainer.lesson

import java.io.File
import java.security.MessageDigest

/**
 * What the explainer needs from the app's AI model. The library module never sees the model itself:
 * the app lends it through this, so the explainer stays a module of its own and is tested with a fake.
 */
interface LessonModel {
  /** True once the model is loaded and can answer. */
  val isReady: Boolean

  /** One stand-alone request: [role] is the background instruction, [prompt] the request. "" on failure. */
  suspend fun write(prompt: String, role: String, maxOutput: Int): String

  /** The explainer is done with the model for now (the app gives it back to the chat). */
  fun release()
}

/** Finished lessons, kept on the phone so opening the same passage again is instant. */
class LessonStore(private val dir: File) {
  fun key(r: LessonRequest): String {
    val md = MessageDigest.getInstance("SHA-1").digest(("v3|${r.topic}|${r.source}" + r.parts.joinToString("") { "|" + it.title + "\n" + it.text }).toByteArray())
    return md.joinToString("") { "%02x".format(it) }
  }

  fun get(r: LessonRequest): Lesson? = runCatching {
    File(dir, key(r) + ".txt").takeIf { it.isFile }?.readText()?.let(LessonText::load)
  }.getOrNull()

  fun put(r: LessonRequest, text: String) {
    runCatching {
      dir.mkdirs()
      val f = File(dir, key(r) + ".txt")
      val tmp = File(dir, key(r) + ".tmp")
      tmp.writeText(text)
      if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }
  }

  fun forget(r: LessonRequest) { File(dir, key(r) + ".txt").delete() }
}

/**
 * Writes a lesson: first a short plan (the scenes' titles), then each scene with its own call, so the
 * first scene is on screen while the next is being written and no single answer outgrows the window.
 */
class LessonWriter(private val model: LessonModel, private val store: LessonStore? = null) {

  /** Progress for the screen: the lesson so far and what is happening now. */
  data class Progress(val lesson: Lesson, val status: String, val planned: Int)

  class NoLessonException(message: String) : Exception(message)

  suspend fun write(req: LessonRequest, fresh: Boolean = false, onProgress: suspend (Progress) -> Unit): Lesson {
    if (!fresh) store?.get(req)?.let { return it.also { l -> onProgress(Progress(l, "", l.scenes.size)) } }
    val bn = req.bengali
    try {
      onProgress(Progress(Lesson(req.topic, emptyList()), if (bn) "পাঠের পরিকল্পনা করছে…" else "Planning the lesson…", 0))
      // A whole topic needs no planning call: its pieces are the scenes, in the book's order.
      val plan = (if (req.parts.isNotEmpty()) LessonPrompts.topicPlan(req).let { p ->
        // One short call lets the model choose how each part is best shown; the app's guess stays if it fails.
        if (!model.isReady) p
        else runCatching { LessonPrompts.applyLooks(p, model.write(LessonPrompts.topicLooks(req), LessonPrompts.ROLE, LOOK_TOKENS)) }.getOrDefault(p)
      }
      else LessonText.plan(model.write(LessonPrompts.plan(req), LessonPrompts.ROLE, PLAN_TOKENS))
        ?.let { LessonPrompts.atLeast(it, req) }
        ?: LessonPrompts.fallbackPlan(req)
      ).let(LessonPrompts::lively)
      val title = plan.title.ifBlank { req.topic }
      val scenes = mutableListOf<Scene>()
      val raws = mutableListOf<Pair<String, String>>()
      val kinds = mutableListOf<Set<String>?>()
      for ((i, s) in plan.scenes.withIndex()) {
        val n = plan.scenes.size
        onProgress(Progress(Lesson(title, scenes.toList()), if (bn) "দৃশ্য ${bnNum(i + 1)}/${bnNum(n)} লিখছে…" else "Writing scene ${i + 1} of $n…", n))
        val raw = model.write(LessonPrompts.scene(req, plan, i), LessonPrompts.ROLE, SCENE_TOKENS)
        val allowed = LessonPrompts.kinds(plan, i)
        val scene = LessonText.scene(s.title, raw, allowed)
        if (scene.parts.isEmpty()) continue
        scenes += scene
        raws += scene.title to raw
        kinds += allowed
      }
      if (scenes.isEmpty()) {
        throw NoLessonException(if (bn) "জোনাকি এই অংশের পাঠ লিখতে পারেনি। আবার চেষ্টা করো।" else "Jonaki could not write this lesson. Try again.")
      }
      val lesson = Lesson(title, scenes)
      store?.put(req, LessonText.save(title, raws, kinds))
      onProgress(Progress(lesson, "", scenes.size))
      return lesson
    } finally {
      model.release()
    }
  }

  companion object {
    const val PLAN_TOKENS = 200
    const val LOOK_TOKENS = 90
    const val SCENE_TOKENS = 480

    private const val BN = "০১২৩৪৫৬৭৮৯"
    fun bnNum(n: Int) = n.toString().map { if (it in '0'..'9') BN[it - '0'] else it }.joinToString("")
  }
}

/** The words the model is given. Structure only: nothing here is about any one subject. */
object LessonPrompts {

  const val ROLE =
    "You are a kind, patient teacher. You explain a school topic to a 14-year-old in short, clear scenes, " +
      "using everyday words and small examples. You never invent facts: you only use the textbook passage " +
      "and facts you are sure of."

  private fun lang(r: LessonRequest) =
    if (r.bengali) "Write everything in Bengali (বাংলা). Keep chemical formulas, symbols and numbers as they are."
    else "Write everything in simple English."

  private fun context(r: LessonRequest) = buildString {
    if (r.source.isNotBlank()) {
      append("Textbook passage the student did not understand:\n\"\"\"\n").append(r.source.take(SOURCE_CHARS)).append("\n\"\"\"\n")
      if (r.topic.isNotBlank()) append("It is from the section: ").append(r.topic).append('\n')
    } else {
      append("The student asks: ").append(r.topic).append('\n')
      append("No textbook passage was found, so use only facts you are sure of.\n")
    }
  }

  /** A question the student asks during a lesson, answered only from the lesson's book text. */
  fun followUp(r: LessonRequest, question: String) = buildString {
    append("The student is studying: ").append(r.topic).append('\n')
    val text = if (r.parts.isNotEmpty()) r.parts.joinToString("\n") { it.title + ": " + it.text.take(SOURCE_CHARS / r.parts.size) } else r.source
    if (text.isNotBlank()) append("Textbook text:\n\"\"\"\n").append(text.take(SOURCE_CHARS)).append("\n\"\"\"\n")
    append("The student asks: ").append(question).append('\n')
    append("Answer in 2 to 4 short sentences, using the textbook text and facts you are sure of. ")
    append("If the question is not about this, say so kindly in one sentence. No markdown.\n")
    append(if ((question + text).any { it in 'ঀ'..'৿' }) "Write in Bengali (বাংলা)." else "Write in simple English.")
  }

  /** What scene [i] of a topic lesson is given: its own piece, or for the closing check a bit of every piece. */
  private fun topicContext(r: LessonRequest, i: Int) = buildString {
    append("The student is studying the textbook topic: ").append(r.topic).append('\n')
    val part = r.parts.getOrNull(i)
    if (part != null) {
      append("This scene explains part ").append(i + 1).append(" of ").append(r.parts.size).append(": ").append(part.title).append('\n')
      append("Textbook text of this part:\n\"\"\"\n").append(part.text.take(SOURCE_CHARS)).append("\n\"\"\"\n")
    } else {
      val each = SOURCE_CHARS / r.parts.size.coerceAtLeast(1)
      append("Textbook text of the whole topic (shortened):\n\"\"\"\n")
      r.parts.forEach { append(it.title).append(": ").append(it.text.take(each)).append('\n') }
      append("\"\"\"\n")
    }
  }

  /**
   * The plan of a topic lesson, made by the app: one scene per piece, then a self-check. Each scene's
   * picture type follows the piece's shape: a table stays a TABLE, worked numbers become STEPs.
   */
  fun topicPlan(r: LessonRequest): Plan {
    val scenes = r.parts.mapIndexed { i, p -> PlannedScene(p.title, "", lookOf(p.text, i)) }
    val check = if (r.bengali) PlannedScene("নিজে যাচাই করো", "পুরো বিষয়টি থেকে একটি ছোট প্রশ্ন")
    else PlannedScene("Check yourself", "one short question on the whole topic")
    return Plan(r.topic, scenes + check)
  }

  internal fun lookOf(text: String, i: Int): String = when {
    text.lines().count { " | " in it } >= 2 -> "TABLE"
    // A formula written with letters ("I = V/R", "R = R1 + R2"): something to try with sliders.
    FORMULA.containsMatchIn(text) -> "TRY"
    // A numbered or arrowed sequence: something to put in order.
    text.lines().count { NUMBERED.containsMatchIn(it) } >= 3 || ARROWED.containsMatchIn(text) -> "ORDER"
    '=' in text && text.any { it.isDigit() } -> "STEP"
    // Key words and what they mean suit almost any part of any book.
    i % 2 == 1 -> "MATCH"
    else -> "POINT"
  }

  private val NUMBERED = Regex("""^\s*(?:[0-9০-৯]+[.)]|[ক-ঘ][.)])\s""")
  private val ARROWED = Regex("""(?:->|→).+(?:->|→)""")
  /** name = name (op) name, in Latin letters as books write formulas: I = V/R, F = m × a, R = R1 + R2. */
  private val FORMULA = Regex("""(?<![\p{L}\d])[A-Za-z][A-Za-z0-9_]{0,3}\s*=\s*[A-Za-z][A-Za-z0-9_]{0,3}\s*[+\-*/×÷·]\s*[A-Za-z(]""")

  /**
   * For a whole topic: which way to show each part. The model sees each part's start and the menu, and
   * answers one line per part. Prefers things the student does; the app checks every answer.
   */
  fun topicLooks(r: LessonRequest) = buildString {
    append("The student is studying the textbook topic: ").append(r.topic).append('\n')
    append("It has ").append(r.parts.size).append(" parts:\n")
    r.parts.forEachIndexed { i, p -> append(i + 1).append(". ").append(p.title).append(": ").append(p.text.take(LOOK_PEEK).replace('\n', ' ')).append("…\n") }
    append("\nFor each part choose the ONE best way to show it:\n")
    LOOK_HINT.forEach { (tag, hint) -> append("  ").append(tag).append(" = ").append(hint).append('\n') }
    append("Prefer a way the student can DO something with (TRY, ORDER, MATCH, SORT, PARTICLES, BARS, PICK) when it really fits the part. ")
    append("Use TRY only for a part with a formula, BARS only for real numbers, PARTICLES only for how particles move or sit. Use each way at most twice.\n")
    append("Reply ONLY with ").append(r.parts.size).append(" lines like:\nLOOK: 1 | ORDER\n")
  }

  /** The model's choices ("LOOK: 2 | TRY"), applied to the plan; unknown or missing ones keep the app's guess. */
  fun applyLooks(plan: Plan, reply: String): Plan {
    val chosen = mutableMapOf<Int, String>()
    LOOK_LINE.findAll(LessonText.digits(reply)).forEach { m ->
      val i = m.groupValues[1].toIntOrNull()?.minus(1) ?: return@forEach
      val look = m.groupValues[2].uppercase()
      if (look in LessonText.LOOKS && i in plan.scenes.indices && i !in chosen) chosen[i] = look
    }
    if (chosen.isEmpty()) return plan
    return plan.copy(scenes = plan.scenes.mapIndexed { i, s -> chosen[i]?.let { s.copy(look = it) } ?: s })
  }

  private val LOOK_LINE = Regex("""(\d+)\s*[|:.)\-]\s*\**([A-Za-z]+)""")
  private const val LOOK_PEEK = 220

  fun plan(r: LessonRequest) = buildString {
    append(context(r)).append('\n')
    append("Plan a short visual lesson that makes this easy to understand, in 3 to 5 scenes. ")
    append("Start with the idea in everyday words, then the key facts, then a worked example or a picture-like model, ")
    append("and end with a quick self-check question. Make at least one scene something the student can DO ")
    append("(TRY, ORDER, MATCH, SORT, PARTICLES, BARS or PICK), when it fits.\n")
    append(lang(r)).append('\n')
    append("Reply ONLY with these lines, nothing else:\n")
    append("LESSON: <the lesson's title>\n")
    append("SCENE: <scene title> | <what this scene shows, one short sentence> | <its picture>\n")
    append("<its picture> is ONE word, the best way to show that scene:\n")
    LOOK_HINT.forEach { (tag, hint) -> append("  ").append(tag).append(" = ").append(hint).append('\n') }
  }

  private val LOOK_HINT = listOf(
    "POINT" to "a short list of key facts",
    "TABLE" to "a table comparing things",
    "STEP" to "a worked example, step by step",
    "FLOW" to "a process or cause and effect",
    "RINGS" to "a centre with dots on rings around it (like electrons in shells)",
    "PICK" to "several examples the student taps to compare, each drawn as rings",
    "TRY" to "a formula: the student moves sliders for its values and sees the answer and a graph change",
    "PARTICLES" to "moving particles in a box: how packed they are and how fast they move, in 1 to 4 states",
    "ORDER" to "steps, stages or events the student puts in the right order",
    "MATCH" to "pairs the student matches (a word and its meaning, a thing and its job, a cause and its effect)",
    "SORT" to "things the student sorts into 2 or 3 groups",
    "BARS" to "real numbers compared as bars",
  )

  /**
   * The line types scene [i] may use. A small model given the whole menu uses all of it, so each scene
   * gets one picture type (the plan's choice, else one by position) plus SAY, and REMEMBER or QUIZ.
   */
  fun kinds(plan: Plan, i: Int): Set<String> {
    val last = i == plan.scenes.lastIndex && plan.scenes.size > 1
    if (last) return setOf("SAY", "QUIZ")
    val look = plan.scenes[i].look.takeIf { it in LessonText.LOOKS }
      ?: if (i == 0) "POINT" else BY_POSITION[(i - 1) % BY_POSITION.size]
    return if (i == 0) setOf("SAY", look) else setOf("SAY", look, "REMEMBER")
  }

  private val BY_POSITION = listOf("TABLE", "STEP", "FLOW")

  /**
   * Makes sure the student gets to do something. A small model mostly picks reading-only pictures, so:
   * a sequence it chose (FLOW) becomes the same sequence to put in order (ORDER), and a lesson with
   * nothing to do gets a MATCH (key words and their meanings) in its second scene, which suits any topic.
   * The self-check at the end stays as it is.
   */
  fun lively(plan: Plan): Plan {
    val body = plan.scenes.size - (if (plan.scenes.size > 1) 1 else 0)
    if (body < 1) return plan
    val looks = plan.scenes.mapIndexed { i, s ->
      if (i >= body) s.look
      else (s.look.takeIf { it in LessonText.LOOKS } ?: if (i == 0) "POINT" else BY_POSITION[(i - 1) % BY_POSITION.size])
        .let { if (it == "FLOW") "ORDER" else it }
    }.toMutableList()
    if (looks.take(body).none { it in LessonText.INTERACTIVE }) looks[if (body >= 2) 1 else 0] = "MATCH"
    return plan.copy(scenes = plan.scenes.mapIndexed { i, s -> s.copy(look = looks[i]) })
  }

  fun scene(r: LessonRequest, plan: Plan, i: Int) = buildString {
    val s = plan.scenes[i]
    val kinds = kinds(plan, i)
    append(if (r.parts.isNotEmpty()) topicContext(r, i) else context(r)).append('\n')
    append("Lesson: ").append(plan.title).append('\n')
    append("Scenes:\n")
    plan.scenes.forEachIndexed { k, p -> append(k + 1).append(". ").append(p.title).append('\n') }
    append("\nWrite ONLY scene ").append(i + 1).append(": \"").append(s.title).append("\"")
    if (s.idea.isNotBlank()) append(" — ").append(s.idea)
    append("\n\nUse ONLY these line types:\n")
    FORMAT.filter { (tag, _) -> tag in kinds || (tag == "ROW" && "TABLE" in kinds) }.forEach { (_, line) -> append(line).append('\n') }
    append("\nRules:\n")
    append("- Every line starts with its tag and a colon, like \"SAY: …\". Never put a tag alone on a line.\n")
    append("- Every fact and number must be correct and match the textbook passage. If you are not sure, leave it out.\n")
    if ("QUIZ" in kinds) {
      append("- This is the last scene: end it with ONE QUIZ line, question and all options on that same line.\n")
      append("- Put the * on the option that is right according to this lesson. Check it before you write it.\n")
    }
    append("- Write formulas like H_{2}O and 2n^{2}, without \$ signs. No other text, no markdown, no numbering.\n")
    append(lang(r)).append('\n')
  }

  private val FORMAT = listOf(
    "SAY" to "SAY: one or two short sentences in everyday words",
    "POINT" to "POINT: one key point (write 2 to 4 POINT lines)",
    "TABLE" to "TABLE: heading | heading | heading",
    "ROW" to "ROW: cell | cell | cell   (2 to 6 ROW lines after the TABLE line)",
    "STEP" to "STEP: one step of a worked example, with its numbers (2 to 5 STEP lines)",
    "FLOW" to "FLOW: first -> next -> last   (a process, or cause and effect, on one line)",
    "RINGS" to "RINGS: name | label=number, label=number   (a centre with that many dots on each ring around it)",
    "PICK" to "PICK: name | label=number, label=number | one short note   (3 to 6 PICK lines: choices the student taps to see each one's rings)",
    "REMEMBER" to "REMEMBER: one thing students often get wrong",
    "TRY" to "TRY: answer's name = formula | value = start (min to max) unit | value = start (min to max) unit | answer's unit   (a formula from the text, with + - * / ^ and brackets only; every value it uses gets its own cell, e.g. TRY: area A = l * w | l = 4 (1 to 10) m | w = 3 (1 to 10) m | m^2)",
    "PARTICLES" to "PARTICLES: state = how packed and how fast | state = how packed and how fast   (1 to 4 states; how packed is one of the English words packed, loose, free or mix, and how fast is still, slow, medium or fast, e.g. PARTICLES: A = packed slow | B = loose medium | C = free fast)",
    "ORDER" to "ORDER: first -> second -> third -> fourth   (3 to 6 short steps in the RIGHT order, on one line; the app shuffles them for the student)",
    "MATCH" to "MATCH: thing = its pair | thing = its pair | thing = its pair   (3 to 5 pairs, on one line; every pair must be a TRUE fact: the right side is what the left side means, does or makes, e.g. MATCH: heart = pumps blood | lungs = take in air | stomach = digests food)",
    "SORT" to "SORT: group: item, item, item | group: item, item, item   (2 or 3 groups, 4 to 9 short items in all, each item in exactly one group)",
    "BARS" to "BARS: label = number unit | label = number unit   (2 to 6 real numbers from the text, to compare)",
    "QUIZ" to "QUIZ: question | option | right option* | option   (options split by |, put * right after the one right option, e.g. QUIZ: 2 + 3 = ? | 4 | 5* | 6)",
  )

  /**
   * A plan shorter than three scenes is topped up from the standard shape (a worked example, then a
   * self-check), so a lesson always has an example and ends with a question.
   */
  fun atLeast(plan: Plan, r: LessonRequest): Plan {
    if (plan.scenes.size >= MIN_SCENES) return plan
    val std = fallbackPlan(r).scenes
    return plan.copy(scenes = plan.scenes + std.takeLast(std.size - plan.scenes.size))
  }

  private const val MIN_SCENES = 3

  /** Used when the plan could not be read: the same four-step shape the plan asks for. */
  fun fallbackPlan(r: LessonRequest): Plan = if (r.bengali) Plan(
    r.topic,
    listOf(
      PlannedScene("সহজ কথায়", "বিষয়টি দৈনন্দিন ভাষায় বলা"),
      PlannedScene("মূল কথা", "যে তথ্যগুলো মনে রাখতে হবে"),
      PlannedScene("উদাহরণ", "একটি উদাহরণ ধাপে ধাপে"),
      PlannedScene("নিজে যাচাই করো", "একটি ছোট প্রশ্ন"),
    ),
  ) else Plan(
    r.topic,
    listOf(
      PlannedScene("In simple words", "the idea in everyday words"),
      PlannedScene("Key facts", "what to remember"),
      PlannedScene("An example", "one example, step by step"),
      PlannedScene("Check yourself", "one short question"),
    ),
  )

  /** Enough of the passage to ground the lesson while leaving room in a 4096-token window. */
  const val SOURCE_CHARS = 1400
}
