package com.offlinegemma.explainer.lesson

import com.offlinegemma.explainer.visual.simulation.ParticleBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The interactive line types, fed the kind of lines a model writes for many different subjects. */
class InteractivesTest {

  private fun env(vararg p: Pair<String, Double>) = mapOf(*p)

  // ---------------- formulas ----------------

  @Test fun formulasAreArithmeticOnly() {
    assertEquals(5.0, Formula.parse("F / m")!!.eval(env("F" to 10.0, "m" to 2.0)), 1e-9)
    assertEquals(25.0, Formula.parse("0.5 × m × v^2")!!.eval(env("m" to 2.0, "v" to 5.0)), 1e-9)
    assertEquals(0.5, Formula.parse("sin(30)")!!.eval(emptyMap()), 1e-9)
    assertEquals(Math.PI * 9, Formula.parse("π r^2")!!.eval(env("r" to 3.0)), 1e-9)
    assertEquals(6.02e23, Formula.parse("6.02e23")!!.eval(emptyMap()), 1e9)
    assertEquals(14.0, Formula.parse("২(ক + খ)")!!.eval(env("ক" to 3.0, "খ" to 4.0)), 1e-9)
    assertEquals(setOf("u", "a", "t"), Formula.parse("u*t + 0.5*a*t^2")!!.names)
    // Not arithmetic: refused, never run
    listOf("System.exit(0)", "Runtime.getRuntime()", "a = b", "1 +", "(2", "", "x; y").forEach {
      assertNull(it, Formula.parse(it))
    }
    // Words are only names to multiply; with no slider for them, a TRY using them is refused
    assertEquals(setOf("import", "os"), Formula.parse("import os")!!.names)
    assertNull(Interactives.tryOf("y = import os | x = 1 (0 to 2)"))
    assertTrue(Formula.parse("1 / x")!!.eval(env("x" to 0.0)).isNaN())
  }

  // ---------------- TRY, across subjects ----------------

  @Test fun tryReadsFormulasFromAnySubject() {
    // physics, Bengali, with a Bengali range word
    val force = Interactives.tryOf("ত্বরণ a = F / m | বল F = 10 (0 থেকে 50) N | ভর m = 2 (১ থেকে ১০) kg | m/s^2")!!
    assertEquals("a", force.result); assertEquals("ত্বরণ", force.label); assertEquals("m/s^2", force.unit)
    assertEquals(listOf("F", "m"), force.values.map { it.name })
    assertEquals("বল", force.values[0].label); assertEquals("N", force.values[0].unit)
    assertEquals(1.0, force.values[1].min, 0.0); assertEquals(10.0, force.values[1].max, 0.0)
    assertEquals(5.0, force.formula.eval(force.values.associate { it.name to it.start }), 1e-9)

    // maths
    val circle = Interactives.tryOf("area A = pi * r^2 | r = 3 (1 to 10) cm | cm^2")!!
    assertEquals(28.27, circle.formula.eval(mapOf("r" to 3.0)), 0.01)

    // chemistry: amount of substance
    val mol = Interactives.tryOf("n = m / M | m = 18 (1 to 100) g | M = 18 (2 to 200) g/mol | mol")!!
    assertEquals(1.0, mol.formula.eval(mol.values.associate { it.name to it.start }), 1e-9)

    // money: simple interest, start given after the range, "..", Bengali units
    val interest = Interactives.tryOf("সুদ I = P * r * t / 100 | আসল P = 100..10000, 1000 টাকা | হার r = 5 (1-15) % | সময় t = 2 (1 to 10) বছর | টাকা")!!
    assertEquals(100.0, interest.formula.eval(interest.values.associate { it.name to it.start }), 1e-9)
    assertEquals("বছর", interest.values[2].unit)

    // a value with no start begins in the middle of its range
    val mid = Interactives.tryOf("y = 2 * x | x = (0 to 10)")!!
    assertEquals(5.0, mid.values.single().start, 0.0)
  }

  @Test fun tryThatCannotWorkIsRefused() {
    assertNull(Interactives.tryOf("v = u + a * t | u = 0 (0 to 10) m/s"))           // a and t never given
    assertNull(Interactives.tryOf("y = 1 / x | x = 0 (0 to 0)"))                    // no range
    assertNull(Interactives.tryOf("y = sqrt(x) | x = -5 (-10 to -1)"))              // never a real number
    assertNull(Interactives.tryOf("speed is distance over time"))                     // no formula
    assertNull(Interactives.tryOf("p = a*b*c*d | a = 1 (0 to 2) | b = 1 (0 to 2) | c = 1 (0 to 2) | d = 1 (0 to 2)")) // too many sliders
    // In a scene, a broken TRY still shows its formula as text
    val s = LessonText.scene("t", "TRY: v = u + a * t | u = 0 (0 to 10)")
    assertEquals(Part.Say("v = u + a * t"), s.parts.single())
  }

  // ---------------- PARTICLES ----------------

  @Test fun particlesReadStatesInEitherLanguage() {
    val p = Interactives.particles("কঠিন = packed slow | তরল = loose medium | গ্যাস = free fast")!!
    assertEquals(listOf(Arrangement.PACKED, Arrangement.LOOSE, Arrangement.FREE), p.states.map { it.arrangement })
    assertTrue(p.states[0].speed < p.states[1].speed && p.states[1].speed < p.states[2].speed)
    assertEquals("কঠিন", p.states[0].label)
    val bn = Interactives.particles("ঠান্ডা পানি = মিশে যায়, ধীর | গরম পানি = মিশে যায়, দ্রুত")!!
    assertEquals(Arrangement.MIX, bn.states[0].arrangement)
    assertTrue(bn.states[1].speed > bn.states[0].speed)
    assertNull(Interactives.particles("something | nothing here"))
  }

  // ---------------- ORDER / MATCH / SORT / BARS ----------------

  @Test fun orderMatchSortAndBarsAcrossSubjects() {
    // biology: a life cycle
    assertEquals(4, Interactives.order("ডিম -> শূককীট -> মূককীট -> পূর্ণাঙ্গ প্রজাপতি")!!.items.size)
    // history, with bars instead of arrows
    assertEquals("1947", Interactives.order("1947 | 1952 | 1971")!!.items.first())
    assertNull(Interactives.order("a -> b"))               // too few to order
    assertNull(Interactives.order("a -> b -> a"))          // the same step twice

    // language
    val m = Interactives.match("Noun = নাম বোঝায় | Verb = কাজ বোঝায় | Adjective = গুণ বোঝায়")!!
    assertEquals("Verb" to "কাজ বোঝায়", m.pairs[1])
    assertNull(Interactives.match("a = x | b = x"))        // two lefts with the same pair

    // chemistry: sorting
    val s = Interactives.sort("ধাতু: লোহা, তামা, সোনা | অধাতু: অক্সিজেন, সালফার")!!
    assertEquals(listOf("ধাতু", "অধাতু"), s.groups.map { it.first })
    assertNull(Interactives.sort("A: x, y | B: y, z"))       // y in two groups

    // geography: real numbers, Bengali digits and thousands commas
    val b = Interactives.bars("পদ্মা = ২,২০০ km | যমুনা = 205 km | মেঘনা = 156 km")!!
    assertEquals(2200.0, b.bars[0].value, 0.0); assertEquals("km", b.bars[0].unit)
    assertNull(Interactives.bars("a = x | b = y"))
  }

  @Test fun itemsOnTheLinesUnderABareTagAreGathered() {
    val s = LessonText.scene("t", "SAY: Put these in order.\nORDER:\n1. Evaporation\n2. Condensation\n3. Precipitation\n4. Collection\nREMEMBER: It repeats.")
    assertEquals(listOf("Evaporation", "Condensation", "Precipitation", "Collection"), (s.parts[1] as Part.Order).items)
    assertTrue(s.parts[2] is Part.Remember)
    val sort = LessonText.scene("t", "SORT\nLiving: cat, tree\nNon-living: rock, water")
    assertEquals(2, (sort.parts.single() as Part.Sort).groups.size)
  }

  @Test fun aSceneAskedForATryKeepsIt() {
    val raw = "SAY: Force makes things speed up.\nTRY: a = F / m | F = 10 (0 to 50) N | m = 2 (1 to 10) kg | m/s^2\nPOINT: stray point\nREMEMBER: More mass, less acceleration."
    val s = LessonText.scene("t", raw, setOf("SAY", "TRY", "REMEMBER"))
    assertEquals(listOf(Part.Say::class, Part.Try::class, Part.Remember::class), s.parts.map { it::class })
    // and a saved lesson reads back the same way
    val back = LessonText.load(LessonText.save("L", listOf("t" to raw), listOf(setOf("SAY", "TRY", "REMEMBER"))))!!
    assertTrue(back.scenes.single().parts[1] is Part.Try)
  }

  @Test fun shuffleIsStableAndNeverTheAnswer() {
    val items = listOf("a", "b", "c", "d")
    val one = Interactives.shuffled(items, 42)
    assertEquals(one, Interactives.shuffled(items, 42))
    assertNotEquals(items, one)
    assertEquals(items.toSet(), one.toSet())
    assertNotEquals(listOf("x", "y"), Interactives.shuffled(listOf("x", "y"), 1))
  }

  @Test fun numbersReadWell() {
    assertEquals("5", Interactives.show(5.0, false))
    assertEquals("২৮.২৭", Interactives.show(28.274, true))
    assertEquals("6.02×10^{23}", Interactives.show(6.02e23, false))
    assertEquals("0.25", Interactives.show(0.25, false))
  }

  // ---------------- the model's choice of looks ----------------

  @Test fun topicLooksAreChosenByTheModelAndChecked() {
    val r = LessonRequest("Topic", "", parts = listOf(TopicPart("One", "text one"), TopicPart("Two", "text two"), TopicPart("Three", "x = 2")))
    val plan = LessonPrompts.topicPlan(r)
    val prompt = LessonPrompts.topicLooks(r)
    assertTrue("One" in prompt && "TRY" in prompt && "LOOK: 1 | ORDER" in prompt)
    val chosen = LessonPrompts.applyLooks(plan, "LOOK: 1 | ORDER\n**LOOK: ২ | match**\nLOOK: 3 | DANCE\nLOOK: 9 | TRY")
    assertEquals("ORDER", chosen.scenes[0].look)
    assertEquals("MATCH", chosen.scenes[1].look)
    assertEquals(plan.scenes[2].look, chosen.scenes[2].look)   // unknown type: the app's guess stays
    assertEquals(plan, LessonPrompts.applyLooks(plan, "no idea"))
    // and the scene for an ORDER part is asked for ORDER lines
    assertTrue("ORDER: first -> second" in LessonPrompts.scene(r, chosen, 0))
  }

  // ---------------- the particle box ----------------

  @Test fun particlesStayInTheBoxInEveryArrangement() {
    Arrangement.values().forEach { a ->
      val b = ParticleBox(40).apply { reset(a); speed = 3.0 }
      repeat(400) { b.update(0.05) }
      for (i in 0 until b.count) {
        assertTrue("$a x", b.xs[i] in ParticleBox.R..1 - ParticleBox.R)
        assertTrue("$a y", b.ys[i] in ParticleBox.R..1 - ParticleBox.R)
      }
    }
  }

  @Test fun packedParticlesStayHomeAndMixingParticlesMix() {
    val packed = ParticleBox(30).apply { reset(Arrangement.PACKED); speed = 1.0 }
    val x0 = packed.xs.copyOf()
    repeat(200) { packed.update(0.05) }
    assertTrue(packed.xs.indices.all { kotlin.math.abs(packed.xs[it] - x0[it]) < 0.06f })

    val slow = ParticleBox(40).apply { reset(Arrangement.MIX); speed = 0.5 }
    val fast = ParticleBox(40).apply { reset(Arrangement.MIX); speed = 3.0 }
    assertTrue(slow.mixing() < 0.2)
    repeat(100) { slow.update(0.05); fast.update(0.05) }
    assertTrue("fast ${fast.mixing()} slow ${slow.mixing()}", fast.mixing() > slow.mixing())
    // the same seed gives the same run
    val again = ParticleBox(40).apply { reset(Arrangement.MIX); speed = 3.0 }
    repeat(100) { again.update(0.05) }
    assertTrue(again.xs.contentEquals(fast.xs))
  }
}
