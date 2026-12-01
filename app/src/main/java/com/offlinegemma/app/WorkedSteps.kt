package com.offlinegemma.app

/**
 * Multi-step arithmetic for word problems, done by the calculator instead of the model's head.
 *
 * The planner only hands the calculator a sum the question spells out ("17% of 2350"); for a word
 * problem the model sets the sum up AND does the arithmetic itself. On the phone the compound-interest
 * question was set up correctly and then the arithmetic was garbled ("61.0.051", "1.0.0.1",
 * "11.055 টাকা"). So the model now writes its set-up as named steps — the part it is good at — the
 * phone's JavaScript runner computes every step exactly, and the answer is written from those
 * numbers. If the steps do not parse or do not run, the turn goes on exactly as before.
 */
object WorkedSteps {
  private const val MAX_STEPS = 32

  data class Step(val name: String, val note: String)

  fun prompt(question: String) =
    "Solve this problem as a short JavaScript calculation, one step per line, in this exact form:\n" +
      "const name = expression; // what this step is\n" +
      "Use only numbers from the problem and names you defined above. Use + - * / ( ) ** and Math " +
      "functions; write a binary number as 0b…, a hex number as 0x…, and turn a character code into " +
      "its letter with String.fromCharCode(code). No strings in quotes, no loops, no functions of your " +
      "own, no other code, no explanation, no final answer in words. For example, two bytes to letters:\n" +
      "const b1 = 0b01001000; // first byte\nconst b2 = 0b01101001; // second byte\n" +
      "const text = String.fromCharCode(b1, b2); // the letters\n\nProblem: $question"

  // Matched on the code part only (the "// comment" is split off first): a pattern that stopped at
  // "/" to find the comment also stopped at every division.
  private val STEP = Regex("""^\s*(?:const|let|var)\s+([A-Za-z_]\w*)\s*=\s*(.+?)\s*;?\s*$""")
  private val ALLOWED = Regex("""^[\sA-Za-z_0-9.+\-*/()%,]*$""")

  /** The steps of a reply, or empty when it is not a clean list of named calculations. */
  fun parse(reply: String): List<Step> {
    val lines = codeLines(reply)
    // 8 bytes of binary and their letters already take 17 steps; 12 threw that set-up away.
    if (lines.isEmpty() || lines.size > MAX_STEPS) return emptyList()
    val steps = mutableListOf<Step>()
    for (l in lines) {
      val m = STEP.find(l.substringBefore("//")) ?: return emptyList()
      val expr = m.groupValues[2]
      // Only arithmetic: no strings, no calls other than Math.*, nothing that could loop or reach out.
      if (!ALLOWED.matches(expr)) return emptyList()
      val calls = Regex("""([A-Za-z_][\w.]*)\s*\(""").findAll(expr).map { it.groupValues[1] }
      // String.fromCharCode only turns a number into a letter (binary/ASCII questions); it reads
      // nothing and reaches nothing.
      if (calls.any { !it.startsWith("Math.") && it != "String.fromCharCode" }) return emptyList()
      steps += Step(m.groupValues[1], l.substringAfter("//", "").trim())
    }
    return steps
  }

  /**
   * The reply's code lines, without fences, comments-only lines and the model's own print lines: the
   * app prints every step itself. Measured: a perfect 9-step binary set-up was thrown away for one
   * trailing `console.log(char1);`.
   */
  private fun codeLines(reply: String): List<String> =
    reply.lines().map { it.trim() }.filter {
      it.isNotEmpty() && !it.startsWith("```") && !it.startsWith("//") && !it.startsWith("console.log(")
    }

  /** The program to run: the model's lines plus one printed "name = value" per step. */
  fun program(reply: String, steps: List<Step>): String {
    val code = codeLines(reply).joinToString("\n") { it.substringBefore("//").trim() }
    return code + "\n" + steps.joinToString("\n") { "console.log('${it.name} = ' + ${it.name});" }
  }

  /** "name = value" lines from the runner, matched back to the steps, with tidy numbers. */
  fun results(output: String, steps: List<Step>): List<Triple<Step, String, String>> {
    val values = output.lines().mapNotNull { l ->
      val i = l.indexOf(" = ")
      if (i <= 0) null else l.substring(0, i).trim() to l.substring(i + 3).trim()
    }.toMap()
    return steps.mapNotNull { s ->
      val v = values[s.name] ?: return@mapNotNull null
      if (v == "NaN" || v == "undefined" || v.contains("Infinity")) return@mapNotNull null
      Triple(s, s.name, Tools.tidyNumber(v))
    }
  }

  /** How the computed steps are handed to the model for the written answer. */
  fun note(results: List<Triple<Step, String, String>>): String =
    "[The phone's calculator worked out each step of the set-up exactly:\n" +
      results.joinToString("\n") { (s, name, v) -> "- ${s.note.ifBlank { name }}: $v" } +
      "\nWrite the working with these steps and copy these numbers exactly — do not redo the arithmetic " +
      "yourself and do not change a digit. If a step does not fit the question, say so and work that " +
      "step out carefully.]"
}
