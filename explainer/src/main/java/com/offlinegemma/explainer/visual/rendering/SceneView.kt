package com.offlinegemma.explainer.visual.rendering

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.offlinegemma.explainer.visual.dsl.CompiledScene
import com.offlinegemma.explainer.visual.dsl.SceneNode
import com.offlinegemma.explainer.visual.runtime.Blueprint
import com.offlinegemma.explainer.visual.runtime.ResourceCoordinator
import com.offlinegemma.explainer.visual.runtime.SceneEvent
import com.offlinegemma.explainer.visual.runtime.SceneSession
import com.offlinegemma.explainer.visual.simulation.DiffusionState
import com.offlinegemma.explainer.visual.simulation.ElectronArrangement
import com.offlinegemma.explainer.visual.simulation.ElectronShellState
import com.offlinegemma.explainer.visual.simulation.SimulationRegistry
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** What every node renderer gets: the scene, its running session, and the frame clock. */
class RenderContext(
  val scene: CompiledScene,
  val session: SceneSession,
  /** Advances every drawn frame; read it ONLY inside draw lambdas, so a frame redraws without recomposing. */
  val frame: MutableLongState,
  /** Advances about four times a second, for text that changes with the simulation. */
  val slowTick: Int,
  val emit: (SceneEvent, List<String>) -> Unit,
)

/**
 * Draws a compiled scene: the blueprint's steps, the stage (beakers, atoms, meters), notes, narration
 * and the controls. Each component type has its own renderer (see [NodeRenderers]); this only lays them out.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VisualSceneView(
  scene: CompiledScene,
  registry: SimulationRegistry,
  blueprint: Blueprint?,
  onEvent: (SceneEvent) -> Unit,
  modifier: Modifier = Modifier,
  /** Bumped when the student interrupts the lesson with a question: the scene pauses where it is. */
  interrupt: Int = 0,
  /**
   * The running scene, kept by the caller so it outlives this view: a scrolling list drops cards that
   * scroll away, and the experiment must carry on from where it was when it comes back. Null: one is
   * made here and lives only as long as this view.
   */
  kept: SceneSession? = null,
) {
  val session = kept ?: remember(scene) { SceneSession(scene, registry, onEvent) }
  LaunchedEffect(session, interrupt) {
    // Each interruption pauses once; coming back into view must not pause the scene again.
    if (interrupt > session.handledInterrupts) { session.handledInterrupts = interrupt; session.dispatch(SceneEvent.StudentInterrupted("")) }
  }
  val frame = remember(scene) { mutableLongStateOf(0L) }
  var slowTick by remember(scene) { mutableIntStateOf(0) }

  // Pause when the app goes to the background; resume drawing when it comes back.
  val owner = LocalLifecycleOwner.current
  DisposableEffect(owner, session) {
    val obs = LifecycleEventObserver { _, ev ->
      when (ev) {
        Lifecycle.Event.ON_PAUSE -> ResourceCoordinator.inForeground = false
        Lifecycle.Event.ON_RESUME -> ResourceCoordinator.inForeground = true
        else -> Unit
      }
    }
    owner.lifecycle.addObserver(obs)
    // Off screen the frame loop stops, so the scene simply waits; its play/pause state is kept.
    onDispose { owner.lifecycle.removeObserver(obs) }
  }

  // The frame loop: simulations advance in lesson time, capped at the profile's frame rate.
  LaunchedEffect(session) {
    var last = 0L
    var acc = 0.0
    var slowAcc = 0.0
    val minFrame = 1.0 / scene.profile.fps
    while (isActive) {
      if (!session.playing) { delay(120); last = 0L; slowTick++; continue }
      withFrameNanos { t ->
        if (last != 0L) {
          val dt = (t - last) / 1e9
          acc += dt; slowAcc += dt
          if (acc >= minFrame) { session.tick(acc.coerceAtMost(0.1)); acc = 0.0; frame.longValue++ }
          if (slowAcc >= 0.25) { slowAcc = 0.0; slowTick++ }
        }
        last = t
      }
    }
  }

  val ctx = RenderContext(scene, session, frame, slowTick) { e, targets -> session.dispatch(e, targets); slowTick++ }
  Surface(
    shape = RoundedCornerShape(20.dp),
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
    modifier = modifier.fillMaxWidth().testTag("visual_scene"),
  ) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Text("হাতে-কলমে দেখো", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
      Text(scene.spec.title, style = MaterialTheme.typography.titleMedium)
      if (blueprint != null) Stepper(blueprint, session.step, slowTick)

      // stage: the drawn items, side by side
      val primary = scene.stage.filter { it.type in NodeRenderers.stage }
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        primary.forEach { n -> Box(Modifier.weight(1f)) { NodeRenderers.stage.getValue(n.type)(n, ctx) } }
      }
      if (session.waiting > 0) Text(
        "এই ফোনে একসাথে একটি পরীক্ষা চলে; বাকিগুলো থেমে আছে।",
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      // narration: the line for the step reached is emphasised
      val narr = scene.spec.narration
      if (narr.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val now = (session.step).coerceIn(0, narr.lastIndex).let { if (slowTick >= 0) it else it }
        narr.forEachIndexed { i, line ->
          Text(
            line,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (i == now) FontWeight.SemiBold else FontWeight.Normal),
            color = if (i == now) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      // controls
      val buttons = scene.controls.filter { it.type == "play_pause" || it.type == "reset" }
      if (buttons.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        buttons.forEach { NodeRenderers.controls.getValue(it.type)(it, ctx) }
      }
      scene.controls.filter { it.type != "play_pause" && it.type != "reset" }.forEach { n ->
        NodeRenderers.controls[n.type]?.invoke(n, ctx)
      }
      scene.notes.forEach { n -> NodeRenderers.notes[n.type]?.invoke(n, ctx) }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Stepper(b: Blueprint, step: Int, tick: Int) {
  val at = step.coerceIn(0, b.steps.lastIndex)
  FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    b.steps.forEachIndexed { i, s ->
      val done = i <= at
      Surface(
        shape = RoundedCornerShape(50),
        color = if (done) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
      ) {
        Text(
          "${bn(i + 1)}. ${s.title}",
          style = MaterialTheme.typography.labelMedium,
          color = if (done) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp).semantics { contentDescription = "ধাপ ${bn(i + 1)}: ${s.title}" + if (done) ", হয়েছে" else "" },
        )
      }
    }
  }
}

typealias NodeRenderer = @Composable (SceneNode, RenderContext) -> Unit

/** One renderer per component type. A new component adds an entry here; nothing else changes. */
object NodeRenderers {
  val stage: Map<String, NodeRenderer> = mapOf(
    "beaker" to { n, c -> Beaker(n, c) },
    "atom" to { n, c -> Atom(n, c) },
    "concentration_meter" to { n, c -> Meter(n, c) },
  )
  val controls: Map<String, NodeRenderer> = mapOf(
    "play_pause" to { n, c -> PlayPause(n, c) },
    "reset" to { n, c -> ResetButton(n, c) },
    "slider" to { n, c -> ParamSlider(n, c) },
    "element_picker" to { n, c -> ElementPicker(n, c) },
  )
  val notes: Map<String, NodeRenderer> = mapOf(
    "text_label" to { n, _ -> Label(n) },
    "annotation" to { n, c -> Annotation(n, c) },
  )
}

// ---------------------------------------------------------------- stage

private fun colorOf(name: String?) = when (name) {
  "blue" -> Color(0xFF1E88E5); "red" -> Color(0xFFE53935); "green" -> Color(0xFF43A047)
  "orange" -> Color(0xFFFB8C00); "pink" -> Color(0xFFD81B60); else -> Color(0xFF8E24AA)
}

@Composable
private fun Beaker(n: SceneNode, c: RenderContext) {
  val level = (n.num("liquid_level") ?: 0.75).toFloat()
  val dots = c.scene.stage.filter { it.type == "solute_particles" && it.text("container") == n.id }
  val sims = c.scene.simulationsFor(n.id)
  val highlight = c.scene.notes.firstOrNull { it.type == "highlight" && it.text("target") == n.id }
  val glass = MaterialTheme.colorScheme.onSurfaceVariant
  val water = Color(0xFF4FC3F7).copy(alpha = 0.18f)
  val effects = c.scene.profile.effects
  val st = sims.firstOrNull()?.let { c.session.snapshot(it.id) } as? DiffusionState
  val mixPct = ((st?.mixing ?: 0.0) * 100).roundToInt()
  val celsius = st?.let { (it.temperatureK - 273.15).roundToInt() }
  val desc = "${n.text("label") ?: "বিকার"}: ${dots.firstOrNull()?.text("substance") ?: "কণা"} ${bn(mixPct)}% ছড়িয়েছে" +
    (celsius?.let { ", তাপমাত্রা ${bn(it)} ডিগ্রি সেলসিয়াস" } ?: "") + if (c.slowTick < 0) "" else ""
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Canvas(Modifier.fillMaxWidth().aspectRatio(0.78f).semantics { contentDescription = desc }.testTag("beaker_${n.id}")) {
      c.frame.longValue // draw-phase read: each frame redraws only this canvas
      val w = size.width; val h = size.height
      val left = w * 0.12f; val right = w * 0.88f; val top = h * 0.06f; val bottom = h * 0.96f
      val liquidTop = bottom - (bottom - top) * level
      // liquid
      drawRoundRect(water, Offset(left, liquidTop), Size(right - left, bottom - liquidTop), CornerRadius(14f, 14f))
      // particles of each solution in this beaker
      dots.forEach { d ->
        val col = colorOf(d.text("color"))
        val sim = c.scene.simulations.firstOrNull { it.view == d.id } ?: return@forEach
        val s = c.session.snapshot(sim.id) as? DiffusionState ?: return@forEach
        val pad = 6f
        val r = if (s.xs.size > 150) 3.2f else 4.5f
        for (i in s.xs.indices) {
          val x = left + pad + s.xs[i] * (right - left - 2 * pad)
          val y = liquidTop + pad + s.ys[i] * (bottom - liquidTop - 2 * pad)
          if (effects) drawCircle(col.copy(alpha = 0.18f), r * 2.4f, Offset(x, y))
          drawCircle(col.copy(alpha = 0.85f), r, Offset(x, y))
        }
        // layer concentration strip on the right wall
        val bandH = (bottom - liquidTop) / s.bands.size
        val n0 = s.xs.size.coerceAtLeast(1)
        s.bands.forEachIndexed { b, count ->
          drawRect(col.copy(alpha = (count.toFloat() / n0 * 2.2f).coerceIn(0.04f, 0.9f)),
            Offset(right - 10f, liquidTop + b * bandH + 1f), Size(7f, bandH - 2f))
        }
      }
      // glass: open U with a lip
      val p = Path().apply { moveTo(left - 8f, top); lineTo(left, top + 8f); lineTo(left, bottom - 14f)
        quadraticTo(left, bottom, left + 14f, bottom); lineTo(right - 14f, bottom); quadraticTo(right, bottom, right, bottom - 14f)
        lineTo(right, top + 8f); lineTo(right + 8f, top) }
      drawPath(p, if (highlight != null) colorOf(highlight.text("color")) else glass, style = Stroke(width = if (highlight != null) 6f else 4f))
    }
    n.text("label")?.let { Text(it, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
    if (st != null) Text(
      "${celsius?.let { bn(it) + " °C · " } ?: ""}ছড়িয়েছে ${bn(mixPct)}%",
      style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
    )
  }
}

@Composable
private fun Atom(n: SceneNode, c: RenderContext) {
  val simId = n.text("source") ?: return
  val measurer = rememberTextMeasurer()
  val s = c.session.snapshot(simId) as? ElectronShellState ?: return
  val ink = MaterialTheme.colorScheme.onSurface
  val ring = MaterialTheme.colorScheme.outline
  val eCol = Color(0xFF1E88E5)
  val showLabels = n.bool("show_labels") != false
  val arrangement = s.shells.joinToString(", ") { bn(it) }
  val desc = "${s.element.bn} (${s.element.symbol}) পরমাণু: প্রোটন ${bn(s.element.z)}, নিউট্রন ${bn(s.element.neutrons)}, ইলেকট্রন বিন্যাস $arrangement"
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Canvas(Modifier.fillMaxWidth().aspectRatio(1f).semantics { contentDescription = desc }.testTag("atom_${n.id}")) {
      c.frame.longValue
      val snap = c.session.snapshot(simId) as? ElectronShellState ?: return@Canvas
      val cx = size.width / 2; val cy = size.height / 2
      val maxR = size.minDimension / 2 * 0.94f
      val shells = snap.shells.size
      val nucleusR = maxR * 0.16f
      val gap = (maxR - nucleusR) / shells.coerceAtLeast(1)
      if (n.bool("show_nucleus") != false) {
        drawCircle(Color(0xFFEF5350), nucleusR, Offset(cx, cy))
        val t = measurer.measure("${snap.element.z}p\n${snap.element.neutrons}n", TextStyle(color = Color.White, fontSize = 10.sp, textAlign = TextAlign.Center))
        drawText(t, topLeft = Offset(cx - t.size.width / 2f, cy - t.size.height / 2f))
      }
      snap.shells.forEachIndexed { i, count ->
        val r = nucleusR + gap * (i + 1)
        drawCircle(ring, r, Offset(cx, cy), style = Stroke(width = 2f))
        if (showLabels) {
          val t = measurer.measure(ElectronArrangement.SHELL_NAMES[i], TextStyle(color = ink, fontSize = 11.sp, fontWeight = FontWeight.Bold))
          drawText(t, topLeft = Offset(cx + r * 0.71f + 4f, cy - r * 0.71f - t.size.height))
        }
        val phase = snap.phases.getOrElse(i) { 0.0 }
        for (k in 0 until count) {
          val a = phase + 2 * Math.PI * k / count
          drawCircle(eCol, 7f, Offset(cx + (r * cos(a)).toFloat(), cy + (r * sin(a)).toFloat()))
        }
      }
    }
    Text("${s.element.bn} (${s.element.symbol})", style = MaterialTheme.typography.titleSmall)
    Text(
      s.shells.mapIndexed { i, k -> "${ElectronArrangement.SHELL_NAMES[i]}=${bn(k)}" }.joinToString("  ") + "   (মোট ${bn(s.element.z)})",
      style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
    )
  }
}

@Composable
private fun Meter(n: SceneNode, c: RenderContext) {
  val simId = n.text("source") ?: return
  val bar = MaterialTheme.colorScheme.primary
  Column {
    n.text("label")?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
    Canvas(Modifier.fillMaxWidth().aspectRatio(1.4f).semantics { contentDescription = n.text("label") ?: "ঘনমাত্রা" }) {
      c.frame.longValue
      val s = c.session.snapshot(simId) as? DiffusionState ?: return@Canvas
      val total = s.xs.size.coerceAtLeast(1)
      val bh = size.height / s.bands.size
      s.bands.forEachIndexed { i, k ->
        drawRect(bar.copy(alpha = 0.75f), Offset(0f, i * bh + 2f), Size(size.width * k / total, bh - 4f))
      }
    }
  }
}

// ---------------------------------------------------------------- controls

@Composable
private fun PlayPause(n: SceneNode, c: RenderContext) {
  val targets = n.list("targets").ifEmpty { c.session.sims.keys.toList() }
  val playing = c.session.playing && c.slowTick >= 0
  Button(
    onClick = { c.emit(if (playing) SceneEvent.Pause else SceneEvent.Play, targets) },
    modifier = Modifier.testTag("play_${n.id}"),
  ) {
    Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
    Spacer(Modifier.width(6.dp))
    Text(if (playing) "থামাও" else "চালু করো")
  }
}

@Composable
private fun ResetButton(n: SceneNode, c: RenderContext) {
  val targets = n.list("targets").ifEmpty { c.session.sims.keys.toList() }
  OutlinedButton(onClick = { c.emit(SceneEvent.Reset, targets) }, modifier = Modifier.testTag("reset_${n.id}")) {
    Icon(Icons.Rounded.Replay, null, Modifier.size(18.dp))
    Spacer(Modifier.width(6.dp))
    Text("আবার শুরু")
  }
}

@Composable
private fun ParamSlider(n: SceneNode, c: RenderContext) {
  val simId = n.text("target") ?: return
  val param = n.text("param") ?: return
  val sim = c.session.sims[simId] ?: return
  val spec = c.scene.simulations.firstOrNull { it.id == simId }?.config?.type?.let { t ->
    com.offlinegemma.explainer.visual.simulation.SimulationRegistry.default().params(t).firstOrNull { it.name == param }
  } ?: return
  val lo = (n.num("min") ?: spec.min).toFloat()
  val hi = (n.num("max") ?: spec.max).toFloat()
  var value by remember(c.scene, c.session) { mutableFloatStateOf((sim.param(param) ?: spec.default).toFloat()) }
  // a Reset puts the simulation's own value back; follow it
  val actual = (sim.param(param) ?: value.toDouble()).toFloat().takeIf { c.slowTick >= 0 } ?: value
  if (actual != value) value = actual
  val shown = if (n.text("display") == "celsius") "${bn((value - 273.15f).roundToInt())} °C" else String.format("%.1f", value)
  Column {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(n.text("label") ?: param, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
      Text(shown, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
    Slider(
      value = value,
      onValueChange = { v -> value = v; c.emit(SceneEvent.PropertyChanged(n.id, param, v.toDouble()), listOf(simId)) },
      valueRange = lo..hi,
      modifier = Modifier.testTag("slider_${n.id}").semantics { contentDescription = "${n.text("label") ?: param}: $shown" },
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ElementPicker(n: SceneNode, c: RenderContext) {
  val simId = n.text("target") ?: return
  val sim = c.session.sims[simId] ?: return
  val current = (sim.param("atomic_number") ?: 0.0).toInt().takeIf { c.slowTick >= 0 }
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text("একটি মৌল বেছে নাও", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      n.list("elements").mapNotNull { ElectronArrangement.bySymbol(it) }.forEach { e ->
        FilterChip(
          selected = e.z == current,
          onClick = { c.emit(SceneEvent.PropertyChanged(n.id, "atomic_number", e.z.toDouble()), listOf(simId)) },
          label = { Text("${e.symbol} · ${e.bn}") },
          modifier = Modifier.testTag("element_${e.symbol}"),
        )
      }
    }
  }
}

// ---------------------------------------------------------------- notes

@Composable
private fun Label(n: SceneNode) {
  val style = when (n.text("style")) {
    "title" -> MaterialTheme.typography.titleSmall
    "note" -> MaterialTheme.typography.labelMedium
    else -> MaterialTheme.typography.bodyMedium
  }
  Text(n.text("text") ?: "", style = style, color = if (n.text("style") == "note") MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
}

@Composable
private fun Annotation(n: SceneNode, c: RenderContext) {
  val target = c.scene.node(n.text("target") ?: "")
  Row(
    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f), RoundedCornerShape(10.dp)).padding(10.dp),
    verticalAlignment = Alignment.Top,
  ) {
    Text("➜ ", color = MaterialTheme.colorScheme.tertiary)
    Text(
      (target?.text("label")?.let { "$it: " } ?: "") + (n.text("text") ?: ""),
      style = MaterialTheme.typography.bodyMedium,
    )
  }
}

private const val BN = "০১২৩৪৫৬৭৮৯"
internal fun bn(n: Int): String = n.toString().map { if (it in '0'..'9') BN[it - '0'] else it }.joinToString("")
