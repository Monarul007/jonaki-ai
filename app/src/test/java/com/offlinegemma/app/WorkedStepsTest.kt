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

  /** The binary screenshot: the phone, not the model, turns the bytes into letters. */
  @Test fun binaryBecomesLettersOnThePhone() {
    val steps = WorkedSteps.parse("const a = 0b01001110; // first byte\nconst c = String.fromCharCode(a, 0b01101111); // letters")
    assertEquals(listOf("a", "c"), steps.map { it.name })
    assertTrue(WorkedSteps.parse("const x = String.raw(1);").isEmpty())
  }

  /** The phone's real reply: nine right steps and the model's own print line at the end. */
  @Test fun theModelsOwnPrintLineIsIgnored() {
    val reply = (1..8).joinToString("\n") { "const byte$it = 0b0100111$it; // byte $it".replace("0b0100111$it", "0b01001110") } +
      "\nconst char1 = String.fromCharCode(byte1, byte2); // Convert bytes to character\nconsole.log(char1);"
    val steps = WorkedSteps.parse(reply)
    assertEquals(9, steps.size)
    assertTrue(!WorkedSteps.program(reply, steps).contains("console.log(char1);"))
    val res = WorkedSteps.results("char1 = Notsunya", steps)
    assertEquals("Notsunya", res.single().third)
  }

  @Test fun aStepThatDoesNotComputeIsLeftOut() {
    val steps = WorkedSteps.parse("const a = 1 / 0; // bad\nconst b = 2; // fine")
    val res = WorkedSteps.results("a = Infinity\nb = 2", steps)
    assertEquals(listOf("b"), res.map { it.second })
  }
}
