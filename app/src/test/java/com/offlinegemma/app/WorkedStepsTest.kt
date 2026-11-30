package com.offlinegemma.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkedStepsTest {
  /** The compound-interest question as the model sets it up. */
  private val reply = """
    ```javascript
    const P = 100; // principal
    const r = 10 / 100; // rate per year
    const n = 5; // years
    const simple = P * r * n; // simple interest
    const amount = P * Math.pow(1 + r, n); // compound amount
    const compound = amount - P; // compound interest
    const difference = compound - simple; // difference
    ```
  """.trimIndent()

  @Test fun aSetUpBecomesNamedSteps() {
    val steps = WorkedSteps.parse(reply)
    assertEquals(listOf("P", "r", "n", "simple", "amount", "compound", "difference"), steps.map { it.name })
    assertEquals("compound interest", steps[5].note)
  }

  @Test fun theProgramPrintsEveryStep() {
    val steps = WorkedSteps.parse(reply)
    val program = WorkedSteps.program(reply, steps)
    assertTrue(program, program.contains("const amount = P * Math.pow(1 + r, n);"))
    assertTrue(program, program.endsWith("console.log('difference = ' + difference);"))
    assertTrue(program, !program.contains("//"))
  }

  @Test fun runnerOutputBecomesANoteWithTidyNumbers() {
    val steps = WorkedSteps.parse(reply)
    val out = "P = 100\nr = 0.1\nn = 5\nsimple = 50\namount = 161.05100000000004\ncompound = 61.051000000000045\ndifference = 11.051000000000045"
    val res = WorkedSteps.results(out, steps)
    assertEquals("11.051", res.last().third)
    val note = WorkedSteps.note(res)
    assertTrue(note, note.contains("- difference: 11.051"))
    assertTrue(note, note.contains("- compound amount: 161.051"))
  }

  @Test fun anythingButPlainArithmeticIsRefused() {
    assertTrue(WorkedSteps.parse("const x = fetch('http://a');").isEmpty())
    assertTrue(WorkedSteps.parse("const x = 1; while(true){}").isEmpty())
    assertTrue(WorkedSteps.parse("The answer is 11.05 taka.").isEmpty())
    assertTrue(WorkedSteps.parse("const s = 'text';").isEmpty())
    assertTrue(WorkedSteps.parse("").isEmpty())
  }

  @Test fun aStepThatDoesNotComputeIsLeftOut() {
    val steps = WorkedSteps.parse("const a = 1 / 0; // bad\nconst b = 2; // fine")
    val res = WorkedSteps.results("a = Infinity\nb = 2", steps)
    assertEquals(listOf("b"), res.map { it.second })
  }
}
