package com.offlinegemma.app

/**
 * Exam mode's "Why this answer?" — the pure parts of a small agent that explains a keyed answer.
 *
 * The first version asked the model to justify the key using "only what the question and the options
 * themselves contain". That forbids the one thing an explanation needs — the fact that makes the answer
 * right — so most replies restated the answer ("X is correct because it is X"), and the rest were
 * declined. It also wrote in the app's language setting, so a Bengali question got an English reason.
 *
 * The flow now (run by [ExamController.explain]):
 *  1. GATHER — the paper's own note, the closest study-file passages, and, when the phone is online
 *     and web search is on, a few web results. Each becomes a numbered reference.
 *  2. WRITE — the model writes a teacher's explanation from those references, in the QUESTION's
 *     language, citing [n] for every fact it takes from one.
 *  3. CHECK — a second, separate call reads the draft against the key: does it support that answer,
 *     and not another option? A NO gets one rewrite with the objection attached, then a refusal.
 *  4. LANGUAGE — a Bengali question whose explanation came back mostly in another alphabet is rewritten
 *     once in Bengali.
 *
 * Nothing here knows any subject: no word lists about chemistry, grammar or history. The model owns
 * meaning; this file only builds prompts and reads one-word verdicts.
 */
object ExamExplain {

  /** One numbered reference the explanation may cite. [url] is null for study files and the paper. */
  data class Reference(val label: String, val text: String, val url: String? = null)

  /** The background role for every step. The default one-shot role ("summarise conversations") is wrong here. */
  const val ROLE = "You are a patient teacher who explains answers to Bangladeshi job-exam " +
    "questions (BCS, NTRCA, primary, bank) to students."

  const val DECLINE = "CANNOT_EXPLAIN"

  /** The question's own language decides, not the app setting: an English-grammar item in a
   *  Bengali paper is explained in English, a Bengali item always in Bengali. */
  fun bengaliFor(q: ExamQuestion): Boolean = ExamScoring.isBengali(q.text)

  fun labels(q: ExamQuestion): List<String> =
    if (bengaliFor(q)) listOf("ক", "খ", "গ", "ঘ") else listOf("A", "B", "C", "D")

  /** What to look the question up with: its stem plus the keyed option's words. */
  fun searchQuery(q: ExamQuestion): String {
    val key = q.options.getOrNull(q.answer).orEmpty()
    return (stripTex(q.text).take(160) + " " + stripTex(key).take(80)).trim()
  }

  /** [shown] are the option letters printed on screen (the paper's), so the text names the same letter. */
  private fun questionBlock(q: ExamQuestion, shown: List<String>?): String = buildString {
    val l = shown?.takeIf { it.size >= 4 } ?: labels(q)
    append("Question: ").append(q.text.take(600)).append("\n")
    q.options.take(4).forEachIndexed { i, o -> append("(").append(l[i]).append(") ").append(o).append("\n") }
    if (q.answer in q.options.indices) {
      append("Correct answer, from the official key: (").append(l[q.answer]).append(") ")
        .append(q.options[q.answer]).append("\n")
    }
  }

  /** Step 2: the writing prompt. [objection] is the checker's reason when this is a rewrite. */
  fun writePrompt(
    q: ExamQuestion,
    refs: List<Reference>,
    objection: String? = null,
    shown: List<String>? = null,
  ): String = buildString {
    val bn = bengaliFor(q)
    append(questionBlock(q, shown))
    if (refs.isNotEmpty()) {
      append("\nReference material (it may be partly off-topic; use only what is relevant):\n")
      refs.forEachIndexed { i, r ->
        append("[").append(i + 1).append("] ").append(r.label).append(": ").append(r.text.trim()).append("\n")
      }
    }
    append("\nWrite the explanation a student would want after this question:\n")
    append("- Start directly with the correct option and its answer. No greeting, no praise, no ")
    append("\"good question\", no headings.\n")
    append("- Then 2 to 4 short sentences on WHY it is correct: the fact, rule or meaning that makes it ")
    append("right. If the question needs a calculation or a formula, show the working instead as ")
    append("numbered steps (1., 2., 3.), one operation per line with the real numbers or symbols, ")
    append("ending at the keyed answer. Say each rule correctly.\n")
    // No "why the other options are wrong": on the emulator that paragraph carried most of the errors
    // (wrong letters, invented rules) and the checker did not catch them.
    append("- Explain only the correct answer. Do not discuss the other options.\n")
    if (refs.isNotEmpty()) append("- After a fact taken from a reference, write its number in square brackets, like [1].\n")
    append("- The official key is correct. Never say a different option is right.\n")
    append("- Use facts from the references, or facts you are certain of. Do not add extra details ")
    append("to make it sound complete. If you cannot give a correct reason for the key, reply with only: ")
    append(DECLINE).append("\n")
    if (objection != null) {
      append("\nA reviewer rejected your previous draft for this reason: ").append(objection.take(300))
      append("\nWrite a corrected explanation.\n")
    }
    if (bn) {
      append("\nপুরো ব্যাখ্যাটি সহজ বাংলায় লেখো। নাম, সূত্র বা ইংরেজি শব্দ ছাড়া ইংরেজি লিখবে না।")
    } else {
      append("\nWrite in simple English.")
    }
  }

  /** Step 3: the checking prompt. The reply starts with YES or NO, then (for NO) a short reason. */
  fun checkPrompt(q: ExamQuestion, draft: String, shown: List<String>? = null): String = buildString {
    append(questionBlock(q, shown))
    append("\nA student was given this explanation:\n\"\"\"\n").append(draft.take(1500)).append("\n\"\"\"\n")
    append("\nCheck it sentence by sentence. Answer YES only if all are true: it says the official key ")
    append("is the answer; its reason really explains why that option is correct for THIS question; every ")
    append("statement in it is true (a wrong rule, formula or fact anywhere is a NO, even if the final ")
    append("answer is right); it never claims another option is correct; it does not contradict itself.\n")
    append("Reply with YES, or with NO followed by one short sentence saying what is wrong.")
  }

  /** Step 4: rewrite an explanation into Bengali without changing its meaning. */
  fun bengaliRewritePrompt(draft: String): String =
    "নিচের ব্যাখ্যাটি অর্থ না বদলে সহজ বাংলায় লেখো। [1] এর মতো উৎস-নম্বর যেমন আছে তেমন রাখো। " +
      "শুধু বাংলা ব্যাখ্যাটি লেখো।\n\n" + draft.take(1500)

  /** The checker's verdict: null = could not read it (treated as a pass: the draft is not rejected on noise). */
  data class Verdict(val ok: Boolean, val reason: String)

  fun parseVerdict(reply: String): Verdict? {
    val t = reply.trim().trimStart('*', '#', ' ', '"', '\'')
    return when {
      t.startsWith("YES", ignoreCase = true) || t.startsWith("হ্যাঁ") -> Verdict(true, "")
      t.startsWith("NO", ignoreCase = true) || t.startsWith("না") ->
        Verdict(false, t.drop(2).trim().trimStart(':', ',', '.', '-', '—', ' ').take(300))
      else -> null
    }
  }

  fun declined(text: String): Boolean = text.isBlank() || text.contains(DECLINE, ignoreCase = true)

  /**
   * Share of letters that are Bengali, ignoring maths and citations. Used only to notice that a
   * Bengali question got an answer in another alphabet — a property of the script, not of any topic.
   */
  fun bengaliShare(text: String): Double {
    val plain = stripTex(text).replace(Regex("""\[\d+]"""), "")
    val letters = plain.filter { it.isLetter() }
    if (letters.isEmpty()) return 1.0
    return letters.count { it in 'ঀ'..'৿' }.toDouble() / letters.length
  }

  /** A Bengali question's explanation should be mostly Bengali; names and formulas may stay Latin. */
  fun wrongLanguage(q: ExamQuestion, text: String): Boolean = bengaliFor(q) && bengaliShare(text) < 0.5

  /**
   * The text stored and shown: [n] citations become links where the reference has a URL, and a short
   * numbered list of what was used is appended so the student can see where the reason came from.
   */
  fun finish(text: String, refs: List<Reference>, bengali: Boolean): String {
    val cited = Regex("""\[(\d{1,2})]""").findAll(text).mapNotNull { it.groupValues[1].toIntOrNull() }.toSet()
    val sources = refs.mapIndexed { i, r -> Source(r.label, r.url ?: "") }
    val linked = Tools.linkCitations(text.trim(), sources)
    val used = refs.withIndex().filter { (i, _) -> (i + 1) in cited }
    if (used.isEmpty()) return linked
    return buildString {
      append(linked)
      append("\n\n").append(if (bengali) "উৎস: " else "Sources: ")
      append(used.joinToString("; ") { (i, r) ->
        if (r.url != null) "[${i + 1}] [${r.label.take(60)}](${r.url})" else "[${i + 1}] ${r.label.take(60)}"
      })
    }
  }

  private fun stripTex(s: String): String = s
    .replace(Regex("""\\\(|\\\)|\\\[|\\]|\$"""), " ")
    .replace(Regex("""\\[a-zA-Z]+"""), " ")
    .replace(Regex("""[{}^_]"""), " ")
    .replace(Regex("""\s+"""), " ")
    .trim()
}
