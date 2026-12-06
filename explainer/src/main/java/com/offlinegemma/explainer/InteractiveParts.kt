package com.offlinegemma.explainer

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.offlinegemma.explainer.lesson.Arrangement as Arr
import com.offlinegemma.explainer.lesson.Interactives
import com.offlinegemma.explainer.lesson.Part
import com.offlinegemma.explainer.visual.runtime.ResourceCoordinator
import com.offlinegemma.explainer.visual.runtime.SceneEvent
import com.offlinegemma.explainer.visual.simulation.ParticleBox
import kotlinx.coroutines.isActive

/*
 * The interactive lesson parts: things the student does, not only reads. Each works for any subject;
 * the words and numbers come from the lesson, the behaviour from here. Every one reports what the
 * student did to the lesson's progress record ([LocalLessonEvents]).
 */

private val LINE = 1.55.em
private val GOOD = Color(0xFF1B7F3B)

@Composable
private fun Frame(title: String, hint: String, tag: String, content: @Composable () -> Unit) {
  Column(
    Modifier.fillMaxWidth()
      .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(18.dp))
      .padding(14.dp)
      .animateContentSize()
      .testTag(tag),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
      Spacer(Modifier.width(8.dp))
      Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
    if (hint.isNotBlank()) Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    content()
  }
}

@Composable
private fun Done(text: String, onAgain: () -> Unit, bn: Boolean) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Text("✓ $text", color = GOOD, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
    TextButton(onClick = onAgain) { Text(if (bn) "আবার করো" else "Again") }
  }
}

// ---------------- TRY: a formula with sliders ----------------

@Composable
internal fun TryView(p: Part.Try, bn: Boolean) {
  val emit = LocalLessonEvents.current
  val values = remember(p) { mutableStateMapOf<String, Double>().apply { p.values.forEach { put(it.name, it.start) } } }
  val answer = p.formula.eval(values)
  Frame(if (bn) "নিজে বদলে দেখো" else "Try it yourself", if (bn) "মান বদলাও, উত্তর আর লেখচিত্র সাথে সাথে বদলাবে।" else "Change the values; the answer and the graph change with them.", "try_${p.result}") {
    Text(styled("${p.label} ${p.result} = ${p.formulaText}".trim()), style = MaterialTheme.typography.titleMedium)
    p.values.forEach { v ->
      Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(styled(listOf(v.label, v.name).filter { it.isNotBlank() }.joinToString(" ")), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
          Text(styled("${Interactives.show(values[v.name] ?: v.start, bn)} ${v.unit}".trim()), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
          value = (values[v.name] ?: v.start).toFloat(),
          onValueChange = { values[v.name] = it.toDouble() },
          onValueChangeFinished = { emit(SceneEvent.PropertyChanged(p.result, v.name, values[v.name] ?: v.start)) },
          valueRange = v.min.toFloat()..v.max.toFloat(),
          modifier = Modifier.testTag("try_slider_${v.name}"),
        )
      }
    }
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
      Text(
        styled("${p.result} = ${Interactives.show(answer, bn)} ${p.unit}".trim()),
        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp).testTag("try_answer"),
      )
    }
    TryGraph(p, values)
  }
}

/** The answer against the first value, the others held where the student set them; a dot marks now. */
@Composable
private fun TryGraph(p: Part.Try, values: Map<String, Double>) {
  val x = p.values.first()
  val line = MaterialTheme.colorScheme.primary
  val axis = MaterialTheme.colorScheme.outline
  val dot = MaterialTheme.colorScheme.tertiary
  val pts = (0..60).map { k ->
    val xv = x.min + (x.max - x.min) * k / 60.0
    xv to p.formula.eval(values + (x.name to xv))
  }
  val ys = pts.map { it.second }.filter { it.isFinite() }
  if (ys.size < 10) return
  val lo = minOf(ys.min(), 0.0); val hi = ys.max().let { if (it - lo < 1e-12) lo + 1 else it }
  val now = values[x.name] ?: x.start
  val nowY = p.formula.eval(values)
  Column {
    Canvas(Modifier.fillMaxWidth().aspectRatio(2.2f).semantics { contentDescription = "${p.result} vs ${x.name}" }) {
      val padL = 8.dp.toPx(); val padB = 8.dp.toPx()
      val w = size.width - padL; val h = size.height - padB
      fun px(v: Double) = padL + ((v - x.min) / (x.max - x.min) * w).toFloat()
      fun py(v: Double) = (h - (v - lo) / (hi - lo) * h).toFloat()
      drawLine(axis, Offset(padL, 0f), Offset(padL, h), 2f)
      drawLine(axis, Offset(padL, py(0.0).coerceIn(0f, h)), Offset(size.width, py(0.0).coerceIn(0f, h)), 2f)
      val path = Path()
      var open = false
      pts.forEach { (xv, yv) ->
        if (!yv.isFinite()) { open = false; return@forEach }
        if (!open) path.moveTo(px(xv), py(yv)) else path.lineTo(px(xv), py(yv))
        open = true
      }
      drawPath(path, line, style = Stroke(width = 3.dp.toPx()))
      if (nowY.isFinite()) {
        drawLine(dot.copy(alpha = 0.4f), Offset(px(now), h), Offset(px(now), py(nowY)), 2f)
        drawCircle(dot, 6.dp.toPx(), Offset(px(now), py(nowY)))
      }
    }
    Row {
      Text(styled("↑ ${p.result}"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
      Text(styled("${x.name} →"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

// ---------------- PARTICLES ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ParticlesView(p: Part.Particles, bn: Boolean) {
  val emit = LocalLessonEvents.current
  val n = minOf(ResourceCoordinator.profile.particles, 48).coerceAtLeast(12)
  val box = remember(p, n) { ParticleBox(n).also { b -> b.reset(p.states.first().arrangement); b.speed = p.states.first().speed } }
  var chosen by remember(p) { mutableIntStateOf(0) }
  var playing by remember(p) { mutableStateOf(true) }
  var speed by remember(p) { mutableFloatStateOf(p.states.first().speed.toFloat()) }
  val frame = remember(p) { mutableLongStateOf(0L) }
  LaunchedEffect(box, playing) {
    var last = 0L
    while (isActive && playing) {
      withFrameNanos { t ->
        if (last != 0L && ResourceCoordinator.mayRun) { box.update((t - last) / 1e9); frame.longValue++ }
        last = t
      }
    }
  }
  val a = MaterialTheme.colorScheme.primary
  val b = Color(0xFFD81B60)
  val wall = MaterialTheme.colorScheme.outline
  Frame(if (bn) "কণাগুলো দেখো" else "Watch the particles", if (bn) "একেকটি অবস্থা বেছে নাও, গতি বদলাও।" else "Pick a state and change the speed.", "particles") {
    if (p.states.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      p.states.forEachIndexed { i, s ->
        FilterChip(selected = i == chosen, onClick = {
          chosen = i; box.switchTo(s.arrangement); speed = s.speed.toFloat(); box.speed = s.speed
          emit(SceneEvent.PropertyChanged("particles", "state", i.toDouble()))
        }, label = { Text(styled(s.label)) }, modifier = Modifier.testTag("state_$i"))
      }
    }
    Canvas(Modifier.fillMaxWidth().aspectRatio(1.6f).semantics { contentDescription = p.states[chosen].label }) {
      frame.longValue // redraw on every step
      val r = ParticleBox.R * size.height
      drawRect(wall.copy(alpha = 0.06f))
      drawRect(wall, style = Stroke(2.dp.toPx()))
      for (i in 0 until box.count) {
        drawCircle(if (box.kind(i) == 0) a else b, r, Offset(box.xs[i] * size.width, box.ys[i] * size.height))
      }
    }
    if (box.arrangement == Arr.MIX) {
      frame.longValue
      Text((if (bn) "মিশেছে " else "Mixed ") + Interactives.show((box.mixing() * 100).let { kotlin.math.round(it) }, bn) + "%", style = MaterialTheme.typography.labelLarge)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      Button(onClick = { playing = !playing }) {
        Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null)
        Spacer(Modifier.width(6.dp))
        Text(if (playing) (if (bn) "থামাও" else "Pause") else (if (bn) "চালু করো" else "Play"))
      }
      OutlinedButton(onClick = { box.reset(p.states[chosen].arrangement); box.speed = speed.toDouble(); frame.longValue++; emit(SceneEvent.Reset) }) {
        Icon(Icons.Rounded.Refresh, null)
        Spacer(Modifier.width(6.dp))
        Text(if (bn) "আবার শুরু" else "Reset")
      }
    }
    Column {
      Text(if (bn) "কণার গতি" else "Particle speed", style = MaterialTheme.typography.bodyMedium)
      Slider(value = speed, onValueChange = { speed = it; box.speed = it.toDouble() }, valueRange = 0f..3f, modifier = Modifier.testTag("particle_speed"))
    }
  }
}

// ---------------- ORDER ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OrderView(p: Part.Order, bn: Boolean) {
  val emit = LocalLessonEvents.current
  val shuffled = remember(p) { Interactives.shuffled(p.items, p.items.hashCode()) }
  val placed = remember(p) { mutableStateListOf<String>() }
  var wrong by remember(p) { mutableStateOf<String?>(null) }
  var mistakes by remember(p) { mutableIntStateOf(0) }
  Frame(if (bn) "সঠিক ক্রমে সাজাও" else "Put them in order", if (bn) "যেটি প্রথমে আসে সেটি আগে চাপো।" else "Tap what comes first, then what comes next.", "order") {
    placed.forEachIndexed { i, s ->
      Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).background(GOOD, CircleShape), contentAlignment = Alignment.Center) {
          Text(Interactives.show((i + 1).toDouble(), bn), color = Color.White, style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.width(10.dp))
        Text(styled(s), style = MaterialTheme.typography.bodyLarge.copy(lineHeight = LINE))
      }
    }
    if (placed.size == p.items.size) {
      Done(if (mistakes == 0) (if (bn) "একদম ঠিক ক্রম!" else "Exactly right!") else (if (bn) "ঠিক ক্রম হয়েছে।" else "That is the right order."), {
        placed.clear(); mistakes = 0; wrong = null
      }, bn)
    } else {
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shuffled.filter { it !in placed }.forEach { s ->
          val isWrong = s == wrong
          Surface(
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(if (isWrong) 2.dp else 1.dp, if (isWrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline),
            modifier = Modifier.clickable {
              if (s == p.items[placed.size]) {
                placed += s; wrong = null
                if (placed.size == p.items.size) emit(SceneEvent.AnswerSubmitted("order", p.items.joinToString(" → "), mistakes == 0))
              } else { wrong = s; mistakes++ }
            },
          ) { Text(styled(s), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) }
        }
      }
      if (wrong != null) Text(if (bn) "এটি পরে আসে — আরেকটি ভাবো।" else "That one comes later — think again.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
    }
  }
}

// ---------------- MATCH ----------------

@Composable
internal fun MatchView(p: Part.Match, bn: Boolean) {
  val emit = LocalLessonEvents.current
  val rights = remember(p) { Interactives.shuffled(p.pairs.map { it.second }, p.pairs.hashCode()) }
  val done = remember(p) { mutableStateListOf<Int>() }
  var picked by remember(p) { mutableIntStateOf(-1) }
  var wrong by remember(p) { mutableStateOf<String?>(null) }
  var mistakes by remember(p) { mutableIntStateOf(0) }
  Frame(if (bn) "জোড়া মেলাও" else "Match the pairs", if (bn) "বাম দিকের একটি চাপো, তারপর ডান দিকে তার জোড়া।" else "Tap one on the left, then its pair on the right.", "match") {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        p.pairs.forEachIndexed { i, (left, _) ->
          val ok = i in done
          Chip(left, selected = i == picked, good = ok, bad = false, enabled = !ok) { picked = i; wrong = null }
        }
      }
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rights.forEach { right ->
          val owner = p.pairs.indexOfFirst { it.second == right }
          val ok = owner in done
          Chip(right, selected = false, good = ok, bad = right == wrong, enabled = !ok && picked >= 0) {
            if (owner == picked) {
              done += picked; picked = -1; wrong = null
              if (done.size == p.pairs.size) emit(SceneEvent.AnswerSubmitted("match", p.pairs.joinToString { "${it.first}=${it.second}" }, mistakes == 0))
            } else { wrong = right; mistakes++ }
          }
        }
      }
    }
    if (done.size == p.pairs.size) Done(if (bn) "সব জোড়া মিলেছে!" else "All matched!", { done.clear(); mistakes = 0; picked = -1 }, bn)
    else if (wrong != null) Text(if (bn) "এটি জোড়া নয় — আবার চেষ্টা করো।" else "Not a pair — try again.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
  }
}

@Composable
private fun Chip(text: String, selected: Boolean, good: Boolean, bad: Boolean, enabled: Boolean, onClick: () -> Unit) {
  val c = MaterialTheme.colorScheme
  val border = when { good -> GOOD; bad -> c.error; selected -> c.primary; else -> c.outline }
  Surface(
    shape = RoundedCornerShape(12.dp),
    border = BorderStroke(if (good || bad || selected) 2.dp else 1.dp, border),
    color = when { good -> GOOD.copy(alpha = 0.08f); selected -> c.primaryContainer; else -> c.surface },
    modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick),
  ) { Text(styled(text), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(10.dp)) }
}

// ---------------- SORT ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SortView(p: Part.Sort, bn: Boolean) {
  val emit = LocalLessonEvents.current
  val items = remember(p) { Interactives.shuffled(p.groups.flatMap { (g, xs) -> xs.map { it to g } }, p.groups.hashCode()) }
  var at by remember(p) { mutableIntStateOf(0) }
  var wrong by remember(p) { mutableStateOf<String?>(null) }
  var mistakes by remember(p) { mutableIntStateOf(0) }
  Frame(if (bn) "দলে ভাগ করো" else "Sort into groups", if (bn) "প্রতিটি জিনিস কোন দলে যাবে, সেই দলটি চাপো।" else "Tap the group each one belongs to.", "sort") {
    if (at < items.size) {
      Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Text(styled(items[at].first), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(12.dp))
      }
    }
    p.groups.forEach { (g, _) ->
      val inside = items.take(at).filter { it.second == g }.map { it.first }
      Surface(
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (wrong == g) 2.dp else 1.dp, if (wrong == g) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth().clickable(enabled = at < items.size) {
          if (items[at].second == g) {
            at++; wrong = null
            if (at == items.size) emit(SceneEvent.AnswerSubmitted("sort", p.groups.joinToString { it.first }, mistakes == 0))
          } else { wrong = g; mistakes++ }
        },
      ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(styled(g), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
          if (inside.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            inside.forEach { Text(styled(it), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.background(GOOD.copy(alpha = 0.1f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp)) }
          }
        }
      }
    }
    if (at == items.size) Done(if (mistakes == 0) (if (bn) "সবগুলো ঠিক দলে!" else "All in the right groups!") else (if (bn) "ভাগ করা শেষ।" else "All sorted."), { at = 0; mistakes = 0; wrong = null }, bn)
    else if (wrong != null) Text(if (bn) "এটি এই দলে নয় — আবার ভাবো।" else "Not this group — think again.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
  }
}

// ---------------- BARS ----------------

@Composable
internal fun BarsView(p: Part.Bars, bn: Boolean) {
  var shown by remember(p) { mutableStateOf(false) }
  var picked by remember(p) { mutableIntStateOf(-1) }
  LaunchedEffect(p) { shown = true }
  val max = p.bars.maxOf { it.value }.takeIf { it > 0 } ?: 1.0
  Frame(if (bn) "তুলনা করো" else "Compare", if (bn) "একটি দণ্ড চাপলে সবচেয়ে বড়টির সাথে তুলনা দেখাবে।" else "Tap a bar to compare it with the biggest.", "bars") {
    p.bars.forEachIndexed { i, bar ->
      val f by animateFloatAsState(if (shown) (bar.value / max).toFloat() else 0f, tween(700 + i * 120), label = "bar")
      Column(Modifier.fillMaxWidth().clickable { picked = i }) {
        Row {
          Text(styled(bar.label), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
          Text(styled("${Interactives.show(bar.value, bn)} ${bar.unit}".trim()), style = MaterialTheme.typography.titleSmall)
        }
        Box(Modifier.fillMaxWidth().height(14.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(7.dp))) {
          Box(Modifier.fillMaxWidth(f.coerceIn(0.01f, 1f)).height(14.dp).background(if (i == picked) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary, RoundedCornerShape(7.dp)))
        }
      }
    }
    if (picked >= 0) {
      val top = p.bars.maxBy { it.value }
      val bar = p.bars[picked]
      val ratio = if (top.value > 0) bar.value / top.value else 0.0
      Text(
        if (bar === top) (if (bn) "${bar.label} সবচেয়ে বড়।" else "${bar.label} is the biggest.")
        else if (bn) "${bar.label} হলো ${top.label}-এর ${Interactives.show(ratio * 100, true)}%।"
        else "${bar.label} is ${Interactives.show(ratio * 100, false)}% of ${top.label}.",
        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.tertiary,
      )
    }
  }
}
