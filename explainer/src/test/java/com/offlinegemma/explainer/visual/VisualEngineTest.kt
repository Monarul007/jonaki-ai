package com.offlinegemma.explainer.visual

import com.offlinegemma.explainer.lesson.FallbackLesson
import com.offlinegemma.explainer.lesson.LessonModel
import com.offlinegemma.explainer.lesson.LessonRequest
import com.offlinegemma.explainer.lesson.Part
import com.offlinegemma.explainer.lesson.TopicPart
import com.offlinegemma.explainer.lesson.VisualPlan
import com.offlinegemma.explainer.lesson.VisualTeachingPlanner
import com.offlinegemma.explainer.visual.device.PerformanceProfile
import com.offlinegemma.explainer.visual.device.ProfilePolicy
import com.offlinegemma.explainer.visual.dsl.CompileResult
import com.offlinegemma.explainer.visual.dsl.Issue
import com.offlinegemma.explainer.visual.dsl.ParseResult
import com.offlinegemma.explainer.visual.dsl.SceneCompiler
import com.offlinegemma.explainer.visual.dsl.SceneParser
import com.offlinegemma.explainer.visual.dsl.SceneValidator
import com.offlinegemma.explainer.visual.registry.VisualComponentRegistry
import com.offlinegemma.explainer.visual.runtime.BlueprintLibrary
import com.offlinegemma.explainer.visual.runtime.LearningProgress
import com.offlinegemma.explainer.visual.runtime.ResourceCoordinator
import com.offlinegemma.explainer.visual.runtime.SceneEvent
import com.offlinegemma.explainer.visual.runtime.SceneLibrary
import com.offlinegemma.explainer.visual.runtime.SceneSession
import com.offlinegemma.explainer.visual.simulation.DiffusionSimulation
import com.offlinegemma.explainer.visual.simulation.DiffusionState
import com.offlinegemma.explainer.visual.simulation.ElectronArrangement
import com.offlinegemma.explainer.visual.simulation.ElectronShellSimulation
import com.offlinegemma.explainer.visual.simulation.ElectronShellState
import com.offlinegemma.explainer.visual.simulation.SimulationConfig
import com.offlinegemma.explainer.visual.simulation.SimulationEvent
import com.offlinegemma.explainer.visual.simulation.SimulationException
import com.offlinegemma.explainer.visual.simulation.SimulationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class VisualEngineTest {

  private val assets = File("src/main/assets/visual")
  private val sceneFiles = File(assets, "scenes").listFiles()!!.filter { it.name.endsWith(".json") }.associate { it.name to it.readText() }
  private val diffusionJson = File(assets, "scenes/diffusion_hot_cold.json").readText()

  private fun ok(json: String, profile: PerformanceProfile = PerformanceProfile.STANDARD) =
    (SceneCompiler().compile(json, profile) as? CompileResult.Ok ?: fail("did not compile: ${SceneCompiler().compile(json, profile)}") as Nothing).scene

  private fun issues(json: String): List<Issue> = when (val r = SceneCompiler().compile(json, PerformanceProfile.STANDARD)) {
    is CompileResult.Failed -> r.issues
    is CompileResult.Ok -> emptyList()
  }

  private fun minimal(components: String, sims: String = "[]", extra: String = "") =
    """{"schema_version":"1.0","scene_id":"test.scene","title":"t","domain":"chemistry","components":$components,"simulations":$sims$extra}"""

  // ------------------------------------------------ parsing and validation

  @Test fun everyBundledSceneParsesValidatesAndCompiles() {
    assertTrue(sceneFiles.isNotEmpty())
    sceneFiles.forEach { (name, json) ->
      PerformanceProfile.entries.forEach { p ->
        val r = SceneCompiler().compile(json, p)
        assertTrue("$name on $p: $r", r is CompileResult.Ok)
      }
    }
  }

  @Test fun parseReadsTheExampleShape() {
    val p = SceneParser.parse(diffusionJson) as ParseResult.Ok
    assertEquals("chemistry.diffusion.hot_cold", p.spec.sceneId)
    assertEquals(2, p.spec.simulations.size)
    assertEquals(0.8, p.spec.components.first().properties["liquid_level"])
    // the single "simulation" form of the brief is accepted too
    val single = SceneParser.parse(minimal("""[{"id":"b","type":"beaker"}]""").replace(""","simulations":[]""", ""","simulation":{"type":"diffusion","preset":"diffusion.kmno4.water"}""")) as ParseResult.Ok
    assertEquals("diffusion", single.spec.simulations.single().type)
  }

  @Test fun malformedJsonIsRejectedNotThrown() {
    listOf("", "not json", "[1,2]", "{", """{"schema_version":1}""", "{\"components\": 5}").forEach { bad ->
      assertTrue(bad, SceneParser.parse(bad) is ParseResult.Failed)
      assertTrue(bad, SceneCompiler().compile(bad, PerformanceProfile.LITE) is CompileResult.Failed)
    }
    assertTrue(SceneParser.parse("{" + "\"a\":1,".repeat(20000) + "}") is ParseResult.Failed)
  }

  @Test fun unknownComponentTypeIsRejected() {
    val i = issues(minimal("""[{"id":"x","type":"rocket_launcher"}]"""))
    assertTrue(i.any { it.code == Issue.Code.UNKNOWN_COMPONENT })
  }

  @Test fun propertyKindsBoundsAndRequiredAreChecked() {
    assertTrue(issues(minimal("""[{"id":"b","type":"beaker","properties":{"liquid_level":3}}]""")).any { it.code == Issue.Code.BOUNDS })
    assertTrue(issues(minimal("""[{"id":"b","type":"beaker","properties":{"liquid_level":"full"}}]""")).any { it.code == Issue.Code.TYPE })
    assertTrue(issues(minimal("""[{"id":"t","type":"text_label"}]""")).any { it.code == Issue.Code.REQUIRED })
    assertTrue(issues(minimal("""[{"id":"b","type":"beaker","properties":{"colour":"red"}}]""")).any { it.code == Issue.Code.UNKNOWN_PROPERTY })
  }

  @Test fun referencesMustResolveToTheRightKind() {
    assertTrue(issues(minimal("""[{"id":"p","type":"solute_particles","properties":{"container":"nowhere"}}]""")).any { it.code == Issue.Code.BAD_REFERENCE })
    // pointing particles at a text label, not a beaker
    assertTrue(issues(minimal("""[{"id":"t","type":"text_label","properties":{"text":"x"}},{"id":"p","type":"solute_particles","properties":{"container":"t"}}]""")).any { it.code == Issue.Code.BAD_REFERENCE })
    assertTrue(issues(minimal("""[{"id":"b","type":"beaker"},{"id":"b","type":"beaker"}]""")).any { it.code == Issue.Code.DUPLICATE_ID })
  }

  @Test fun scientificParametersAreRefusedNotClamped() {
    val hot = minimal("""[{"id":"b","type":"beaker"}]""", """[{"id":"s","type":"diffusion","params":{"temperature_k":500}}]""")
    assertTrue(issues(hot).any { it.code == Issue.Code.BAD_PARAMETER })
    val badPreset = minimal("""[{"id":"b","type":"beaker"}]""", """[{"id":"s","type":"diffusion","preset":"atom.bohr"}]""")
    assertTrue(issues(badPreset).any { it.code == Issue.Code.UNKNOWN_PRESET })
    val badSlider = minimal("""[{"id":"b","type":"beaker"},{"id":"k","type":"slider","properties":{"target":"s","param":"temperature_k","label":"T","min":200,"max":300}}]""",
      """[{"id":"s","type":"diffusion"}]""")
    assertTrue(issues(badSlider).any { it.code == Issue.Code.BOUNDS })
    assertTrue(issues(minimal("""[{"id":"b","type":"beaker"}]""", """[{"id":"s","type":"teleport"}]""")).any { it.code == Issue.Code.UNKNOWN_SIMULATION })
  }

  @Test fun complexityAndVersionLimits() {
    val many = (1..20).joinToString(",", "[", "]") { """{"id":"b$it","type":"beaker"}""" }
    assertTrue(issues(minimal(many)).any { it.code == Issue.Code.TOO_COMPLEX })
    assertTrue(issues(minimal("""[{"id":"b","type":"beaker"}]""").replace("\"1.0\"", "\"2.0\"")).any { it.code == Issue.Code.SCHEMA_VERSION })
    // a newer minor version may add optional properties: a warning, and the scene still compiles
    val newer = minimal("""[{"id":"b","type":"beaker","properties":{"sparkle":true}}]""").replace("\"1.0\"", "\"1.3\"")
    val r = SceneCompiler().compile(newer, PerformanceProfile.LITE) as CompileResult.Ok
    assertTrue(r.warnings.any { it.code == Issue.Code.UNKNOWN_PROPERTY })
    assertFalse("sparkle" in r.scene.stage.single().props)
  }

  @Test fun interactionsMustBeOnesTheComponentRaises() {
    val bad = minimal("""[{"id":"b","type":"beaker"}]""", extra = ""","interactions":[{"component":"b","event":"play"}]""")
    assertTrue(issues(bad).any { it.code == Issue.Code.BAD_INTERACTION })
  }

  // ------------------------------------------------ registry and compiler

  @Test fun registryResolvesComponentsAndRefusesDuplicates() {
    val reg = VisualComponentRegistry.default()
    assertNotNull(reg["beaker"]); assertNotNull(reg["atom"]); assertNull(reg["script"])
    assertTrue(reg.catalogue().contains("beaker (chemistry)"))
    try { reg.register(reg["beaker"]!!); fail("registered twice") } catch (_: IllegalArgumentException) {}
  }

  @Test fun compiledSceneUsesTheProfileAndFillsDefaults() {
    PerformanceProfile.entries.forEach { p ->
      val s = ok(diffusionJson, p)
      assertTrue(s.simulations.all { it.config.maxParticles == p.particles })
    }
    val s = ok(diffusionJson)
    assertEquals(listOf("beaker_cold", "beaker_hot"), s.stage.filter { it.type == "beaker" }.map { it.id })
    assertEquals("water", s.node("beaker_cold")!!.text("liquid"))   // default filled
    assertEquals(listOf("sim_cold"), s.simulationsFor("beaker_cold").map { it.id })
  }

  // ------------------------------------------------ simulations

  private fun diffusion(temp: Double = 298.15, seed: Long = 3, n: Int = 100) =
    SimulationRegistry.default().create(SimulationConfig("diffusion", params = mapOf("temperature_k" to temp), seed = seed, maxParticles = n)) as DiffusionSimulation

  @Test fun particlesStayInsideTheContainer() {
    val sim = diffusion(373.15, n = 250).apply { resume() }
    repeat(2000) {
      sim.update(0.05)
      val s = sim.snapshot()
      assertTrue(s.xs.all { it in 0f..1f } && s.ys.all { it in 0f..1f })
    }
  }

  @Test fun sameSeedSameRunAndResetRestoresTheSeededStart() {
    val a = diffusion(); val b = diffusion()
    val start = a.snapshot()
    a.resume(); b.resume()
    repeat(50) { a.update(0.05); b.update(0.05) }
    assertArrayEquals(a.snapshot().xs, b.snapshot().xs, 0f)
    a.reset()
    assertArrayEquals(start.xs, a.snapshot().xs, 0f)
    assertArrayEquals(start.ys, a.snapshot().ys, 0f)
    assertTrue(a.paused)
  }

  @Test fun hotWaterSpreadsFasterThanCold() {
    // Stokes–Einstein with water's viscosity: 80 °C is about 3× faster than 25 °C, 10 °C about 0.7×
    assertEquals(1.0, DiffusionSimulation.relativeRate(298.15), 1e-9)
    assertTrue(DiffusionSimulation.relativeRate(353.15) in 2.6..3.4)
    assertTrue(DiffusionSimulation.relativeRate(283.15) in 0.6..0.75)
    val cold = diffusion(283.15).apply { resume() }; val hot = diffusion(353.15).apply { resume() }
    repeat(100) { cold.update(0.05); hot.update(0.05) }
    assertTrue("hot ${hot.snapshot().mixing} vs cold ${cold.snapshot().mixing}", hot.snapshot().mixing > cold.snapshot().mixing)
  }

  @Test fun temperatureControlIsCheckedAndChangesTheRate() {
    val sim = diffusion()
    val d0 = sim.diffusivity
    sim.dispatch(SimulationEvent.SetParam("temperature_k", 353.15))
    assertTrue(sim.diffusivity > 2.5 * d0)
    assertEquals(353.15, sim.param("temperature_k")!!, 1e-9)
    try { sim.dispatch(SimulationEvent.SetParam("temperature_k", 400.0)); fail("accepted 400 K") } catch (_: SimulationException) {}
    try { SimulationRegistry.default().create(SimulationConfig("diffusion", params = mapOf("temperature_k" to 100.0))); fail() } catch (_: SimulationException) {}
  }

  @Test fun mixingGoesFromConcentratedToEven() {
    val sim = diffusion(n = 200)
    assertTrue(sim.snapshot().mixing < 0.3)
    sim.resume(); repeat(1500) { sim.update(0.1) }
    assertTrue(sim.snapshot().mixing > 0.8)
  }

  @Test fun fewDotsStillReadAsMixedAndTheNumberIsSteady() {
    // LITE phones draw 30 dots; chance unevenness must not keep "mixed" from being reached
    val sim = diffusion(n = 30)
    sim.resume(); repeat(3000) { sim.update(0.1) }
    val seen = (1..100).map { sim.update(0.05); sim.snapshot().mixing }
    assertTrue("min ${seen.min()}", seen.min() > 0.8)
    assertTrue("wobble ${seen.max() - seen.min()}", seen.max() - seen.min() < 0.15)
  }

  @Test fun electronArrangementsMatchTheTextbookAndFillingOrder() {
    ElectronArrangement.VERIFIED.forEach { (z, shells) -> assertEquals("Z=$z", shells, ElectronArrangement.shells(z)) }
    assertEquals(listOf(2, 8, 8, 1), ElectronArrangement.shells(19))   // 4s before 3d: not 2,8,9
    assertEquals(listOf(1), ElectronArrangement.shells(1))
    (1..20).forEach { z -> assertEquals(z, ElectronArrangement.shells(z).sum()) }
    try { ElectronArrangement.shells(26); fail("iron accepted") } catch (_: IllegalArgumentException) {}
  }

  @Test fun electronShellSimulationPicksElementsAndResets() {
    val sim = SimulationRegistry.default().create(SimulationConfig("electron_shells", "atom.bohr")) as ElectronShellSimulation
    assertEquals(listOf(2, 8, 1), (sim.snapshot() as ElectronShellState).shells)
    sim.dispatch(SimulationEvent.SetParam("atomic_number", 20.0))
    assertEquals("Ca", sim.snapshot().element.symbol)
    assertEquals(listOf(2, 8, 8, 2), sim.snapshot().shells)
    sim.reset()
    assertEquals("Na", sim.snapshot().element.symbol)
  }

  // ------------------------------------------------ events, session, blueprints, library

  @Test fun studentActionsBecomeEventsAndDriveTheSession() {
    val events = mutableListOf<SceneEvent>()
    ResourceCoordinator.inForeground = true; ResourceCoordinator.modelBusy = false
    val s = SceneSession(ok(diffusionJson), SimulationRegistry.default()) { events += it }
    s.dispatch(SceneEvent.Play)
    assertTrue(s.playing && s.sims.values.none { it.paused })
    s.dispatch(SceneEvent.PropertyChanged("temp_cold", "temperature_k", 330.0))
    assertEquals(330.0, s.sims.getValue("sim_cold").param("temperature_k")!!, 1e-9)
    s.dispatch(SceneEvent.StudentInterrupted("কেন?"))
    assertTrue(s.sims.values.all { it.paused })
    s.dispatch(SceneEvent.Play)   // resumes after the follow-up
    repeat(4000) { s.tick(0.05) }
    assertTrue(events.any { it is SceneEvent.SceneCompleted })
    assertEquals(listOf(SceneEvent.Play::class, SceneEvent.PropertyChanged::class, SceneEvent.StudentInterrupted::class, SceneEvent.Play::class),
      events.filter { it !is SceneEvent.SceneCompleted }.map { it::class })
    val progress = LearningProgress().apply { events.forEach { record("x", it) } }
    assertEquals(1, progress.interruptions)
    assertTrue("chemistry.diffusion.hot_cold" in progress.completedScenes)
  }

  @Test fun liteProfileRunsOneSimulationAndWaitsForTheModel() {
    ResourceCoordinator.inForeground = true
    val s = SceneSession(ok(diffusionJson, PerformanceProfile.LITE), SimulationRegistry.default())
    s.dispatch(SceneEvent.Play)
    s.tick(0.1)
    assertEquals(1, s.waiting)
    assertTrue(s.snapshot("sim_cold")!!.time > 0 && s.snapshot("sim_hot")!!.time == 0.0)
    ResourceCoordinator.baseProfile = PerformanceProfile.LITE; ResourceCoordinator.modelBusy = true
    assertFalse(ResourceCoordinator.mayRun)
    ResourceCoordinator.modelBusy = false; ResourceCoordinator.baseProfile = PerformanceProfile.STANDARD
  }

  @Test fun blueprintsLoadAndResolve() {
    val lib = BlueprintLibrary.parse(File(assets, "blueprints.json").readText())
    assertEquals(setOf("concept_intro", "experiment", "comparison", "problem_solving", "exploration"), lib.ids)
    assertEquals(listOf("setup", "initial", "run", "observe", "explain"), lib["experiment"]!!.steps.map { it.id })
    sceneFiles.values.forEach { json -> (SceneParser.parse(json) as ParseResult.Ok).spec.blueprint?.let { assertNotNull(it, lib[it]) } }
    try { BlueprintLibrary.parse("""{"version":9,"blueprints":[]}"""); fail() } catch (_: IllegalArgumentException) {}
  }

  @Test fun scenesAreFoundForTheirBookTopics() {
    val lib = SceneLibrary.load(sceneFiles)
    assertEquals(listOf("chemistry.diffusion.hot_cold"), lib.forTopic("nctb-chemistry-9-10", "২.৩ ব্যাপন (Diffusion)"))
    assertEquals(listOf("chemistry.atom.bohr_shells"), lib.forTopic("nctb-chemistry-9-10", "৩.৭ পরমাণুর শক্তিস্তরে ইলেকট্রন বিন্যাস"))
    assertEquals(listOf("chemistry.atom.bohr_shells"), lib.forTopic("nctb-chemistry-9-10", "৩.৬.২ বোর পরমাণু মডেল"))
    assertTrue(lib.forTopic("nctb-chemistry-9-10", "২.৪ নিঃসরণ").isEmpty())
    assertTrue(lib.forTopic("nctb-physics-9-10", "২.৩ ব্যাপন").isEmpty())
    val problems = mutableListOf<String>()
    SceneLibrary.load(mapOf("bad.json" to "{oops"), problems)
    assertEquals(1, problems.size)
  }

  @Test fun deviceProfileSelection() {
    val gb = 1L shl 30
    assertEquals(PerformanceProfile.ENHANCED, ProfilePolicy.select(12 * gb, 5 * gb, false, 8, 32, 0))
    assertEquals(PerformanceProfile.STANDARD, ProfilePolicy.select(6 * gb, 2 * gb, false, 8, 32, 0))
    assertEquals(PerformanceProfile.LITE, ProfilePolicy.select(3 * gb, gb, false, 4, 31, 0))
    assertEquals(PerformanceProfile.LITE, ProfilePolicy.select(12 * gb, 5 * gb, false, 8, 32, 4))   // too hot
    assertEquals(PerformanceProfile.LITE, ProfilePolicy.select(12 * gb, gb / 4, true, 8, 32, 0))    // memory pressure
    assertEquals(PerformanceProfile.STANDARD, ProfilePolicy.select(12 * gb, 5 * gb, false, 8, 32, 2)) // warm
  }

  // ------------------------------------------------ planner and fallback

  private class FakeModel(val replies: MutableList<String>) : LessonModel {
    var calls = 0
    override val isReady = true
    override suspend fun write(prompt: String, role: String, maxOutput: Int): String { calls++; return replies.removeFirstOrNull() ?: "" }
    override fun release() = Unit
  }

  private val lib = SceneLibrary.load(sceneFiles)
  private val bps = BlueprintLibrary.parse(File(assets, "blueprints.json").readText())
  private val fallback = VisualPlan("concept_intro", "chemistry.diffusion.hot_cold")

  @Test fun plannerAcceptsAValidPlan() = runBlocking {
    val m = FakeModel(mutableListOf("""Sure! {"blueprint":"comparison","scene":"chemistry.diffusion.hot_cold","settings":{"sim_hot.temperature_k":363.15}}"""))
    val p = VisualTeachingPlanner(m, lib, bps).plan("গরম পানিতে ব্যাপন কেন দ্রুত?", "", fallback)
    assertTrue(p.fromModel)
    assertEquals("comparison", p.blueprint)
    assertEquals(363.15, p.settings["sim_hot.temperature_k"]!!, 1e-9)
    assertTrue(VisualTeachingPlanner(m, lib, bps).prompt("q", "").contains("chemistry.atom.bohr_shells"))
  }

  @Test fun malformedOrInventedPlansFallBackAfterBoundedRetries() = runBlocking {
    val bad = listOf(
      "I think diffusion is nice",
      """{"blueprint":"comparison","scene":"physics.rocket"}""",
      """{"blueprint":"dance","scene":"none"}""",
      """{"blueprint":"experiment","scene":"chemistry.diffusion.hot_cold","settings":{"sim_hot.temperature_k":900}}""",
      """{"blueprint":"experiment","scene":"chemistry.diffusion.hot_cold","settings":{"sim_hot.colour":1}}""",
    )
    bad.forEach { reply ->
      val m = FakeModel(mutableListOf(reply, reply, reply))
      val p = VisualTeachingPlanner(m, lib, bps, maxTries = 2).plan("q", "", fallback)
      assertFalse(reply, p.fromModel)
      assertEquals(reply, fallback.sceneId, p.sceneId)
      assertEquals(reply, 2, m.calls)
      assertEquals(2, p.issues.size)
    }
    // a bad first reply and a good second one: the second is used
    val m = FakeModel(mutableListOf("nope", """{"blueprint":"exploration","scene":"chemistry.atom.bohr_shells","settings":{"sim_atom.atomic_number":17}}"""))
    val p = VisualTeachingPlanner(m, lib, bps).plan("q", "", fallback)
    assertTrue(p.fromModel); assertEquals(2, p.tries); assertEquals(17.0, p.settings["sim_atom.atomic_number"]!!, 0.0)
  }

  @Test fun fallbackLessonUsesOnlyTheBooksWords() {
    val r = LessonRequest("২.৩ ব্যাপন", "", parts = listOf(TopicPart("২.৩ ব্যাপন",
      "কঠিন, তরল ও বায়বীয় মাধ্যমে কণার ছড়িয়ে পড়াকে ব্যাপন বলে। গরম পানিতে ব্যাপন দ্রুত হয়। ঠান্ডা পানিতে ধীরে হয়। গ্যাসে আরও দ্রুত।")))
    val l = FallbackLesson.build(r)!!
    val words = l.scenes.flatMap { s -> s.parts.flatMap { p -> when (p) { is Part.Say -> listOf(p.text); is Part.Points -> p.items; else -> emptyList() } } }
    assertTrue(words.isNotEmpty())
    words.forEach { w -> assertTrue(w, r.parts[0].text.contains(w.trim())) }
    assertNull(FallbackLesson.build(LessonRequest("x", "")))
  }
}
