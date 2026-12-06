package com.offlinegemma.explainer

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.offlinegemma.explainer.book.Shelf
import com.offlinegemma.explainer.lesson.Part
import com.offlinegemma.explainer.lesson.Ring
import com.offlinegemma.explainer.lesson.Scene
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LessonScreen(state: LibraryState) {
  val run = state.lesson
  val bn = run?.request?.bengali ?: true
  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(if (bn) "বুঝিয়ে দিচ্ছি" else "Explain this", style = MaterialTheme.typography.titleMedium)
            Text("Jonaki AI", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        },
        navigationIcon = { IconButton(onClick = { state.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
      )
    },
  ) { pad ->
    if (run == null) { Box(Modifier.padding(pad)); return@Scaffold }
    val lesson = run.lesson
    val scenes = lesson?.scenes.orEmpty()
    val list = rememberLazyListState()
    LazyColumn(
      Modifier.padding(pad).fillMaxSize(),
      state = list,
      contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 48.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      item(key = "head") { LessonHead(lesson?.title ?: run.request.topic, run.request.where, bn) }
      itemsIndexed(scenes, key = { i, _ -> "scene$i" }) { i, s ->
        // A topic lesson shows each piece's own picture on its scene; a passage lesson, one on the first.
        val part = run.request.parts.firstOrNull { it.title == s.title }
        if (run.request.parts.isNotEmpty()) SceneCard(state, i, s, picture = part?.picture, caption = part?.pictureCaption.orEmpty(), bn = bn)
        else SceneCard(state, i, s, picture = if (i == 0) run.request.picture else null, caption = run.request.pictureCaption, bn = bn)
      }
      if (run.error != null) item(key = "error") { ErrorCard(run.error!!, bn) { state.retry(fresh = true) } }
      else if (!run.done) item(key = "busy") { BusyCard(run.status, scenes.size, run.planned, bn) }
      else item(key = "foot") {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
          Text(
            if (bn) "এই পাঠ AI দিয়ে লেখা। কোনো তথ্যে সন্দেহ হলে বইয়ের সাথে মিলিয়ে নাও।"
            else "This lesson was written by AI. If a fact looks wrong, check it against the book.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
          )
          TextButton(onClick = { state.retry(fresh = true) }) {
            Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (bn) "নতুন করে লেখো" else "Write it again")
          }
        }
      }
    }
  }
}

@Composable
private fun LessonHead(title: String, where: String, bn: Boolean) {
  Surface(
    shape = RoundedCornerShape(20.dp),
    color = MaterialTheme.colorScheme.primaryContainer,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (bn) "সহজ পাঠ" else "Easy lesson", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
      }
      Text(styled(title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
      if (where.isNotBlank()) Text(where, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f))
    }
  }
}

@Composable
private fun SceneCard(state: LibraryState, i: Int, s: Scene, picture: String?, caption: String, bn: Boolean) {
  Surface(
    shape = RoundedCornerShape(20.dp),
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth().animateContentSize(),
  ) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer) {
          Text(
            if (bn) "দৃশ্য ${Shelf.bn(i + 1)}" else "Scene ${i + 1}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
          )
        }
        Spacer(Modifier.width(10.dp))
        Text(styled(s.title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
      }
      if (picture != null) BookPicture(state, picture, caption)
      s.parts.forEach { PartView(it, bn) }
    }
  }
}

@Composable
private fun BookPicture(state: LibraryState, path: String, caption: String) {
  val bmp by produceState<android.graphics.Bitmap?>(null, path) {
    value = withContext(Dispatchers.IO) { state.books.picture(path) }
  }
  val image = bmp ?: return
  Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    Image(
      image.asImageBitmap(),
      contentDescription = caption.ifBlank { "Picture from the book" },
      modifier = Modifier.fillMaxWidth(0.85f).aspectRatio(image.width.toFloat() / image.height)
        .background(Color.White, RoundedCornerShape(10.dp)),
    )
    if (caption.isNotBlank()) Text(styled(caption), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
  }
}

private val BODY = 1.6.em

@Composable
private fun PartView(p: Part, bn: Boolean) {
  when (p) {
    is Part.Say -> Text(styled(p.text), style = MaterialTheme.typography.bodyLarge.copy(lineHeight = BODY))
    is Part.Points -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      p.items.forEachIndexed { i, t -> NumberedRow(i + 1, t, MaterialTheme.colorScheme.primary) }
    }
    is Part.Steps -> StepsView(p.items, bn)
    is Part.Table -> LessonTable(p.rows)
    is Part.Flow -> FlowView(p.items)
    is Part.Rings -> RingsView(p.label, p.rings)
    is Part.Pick -> PickView(p, bn)
    is Part.Remember -> RememberView(p.text, bn)
    is Part.Quiz -> QuizView(p, bn)
    is Part.Picture -> Unit
  }
}

@Composable
private fun NumberedRow(n: Int, text: String, accent: Color) {
  Row(
    Modifier.fillMaxWidth().background(accent.copy(alpha = 0.06f), RoundedCornerShape(12.dp)).padding(10.dp),
    verticalAlignment = Alignment.Top,
  ) {
    Box(Modifier.size(26.dp).background(accent, CircleShape), contentAlignment = Alignment.Center) {
      Text(Shelf.bn(n), color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
    Spacer(Modifier.width(10.dp))
    Text(styled(text), style = MaterialTheme.typography.bodyLarge.copy(lineHeight = BODY), modifier = Modifier.weight(1f))
  }
}

@Composable
private fun StepsView(items: List<String>, bn: Boolean) {
  val accent = MaterialTheme.colorScheme.tertiary
  Column(Modifier.fillMaxWidth().border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(14.dp)).padding(12.dp)) {
    Text(if (bn) "ধাপে ধাপে" else "Step by step", style = MaterialTheme.typography.labelLarge, color = accent)
    Spacer(Modifier.height(6.dp))
    items.forEachIndexed { i, t ->
      Row(Modifier.height(IntrinsicSize.Min)) {
        Column(Modifier.width(28.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
          Box(Modifier.size(22.dp).border(2.dp, accent, CircleShape), contentAlignment = Alignment.Center) {
            Text(Shelf.bn(i + 1), style = MaterialTheme.typography.labelSmall, color = accent)
          }
          if (i < items.lastIndex) Box(Modifier.width(2.dp).weight(1f).background(accent.copy(alpha = 0.4f)))
        }
        Spacer(Modifier.width(8.dp))
        Text(styled(t), style = MaterialTheme.typography.bodyLarge.copy(lineHeight = BODY), modifier = Modifier.weight(1f).padding(bottom = 10.dp))
      }
    }
  }
}

@Composable
private fun LessonTable(rows: List<List<String>>) {
  val line = MaterialTheme.colorScheme.outlineVariant
  Column(Modifier.fillMaxWidth().border(1.dp, line, RoundedCornerShape(10.dp))) {
    rows.forEachIndexed { r, row ->
      Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min)
          .background(if (r == 0) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),
      ) {
        row.forEachIndexed { c, cell ->
          if (c > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(line))
          Text(
            styled(cell),
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (r == 0) FontWeight.SemiBold else FontWeight.Normal),
            modifier = Modifier.weight(1f).padding(8.dp),
          )
        }
      }
      if (r < rows.lastIndex) HorizontalDivider(color = line)
    }
  }
}

@Composable
private fun FlowView(items: List<String>) {
  Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    items.forEachIndexed { i, t ->
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(0.85f),
      ) {
        Text(styled(t), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.padding(12.dp))
      }
      if (i < items.lastIndex) Icon(Icons.Rounded.ArrowDownward, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(2.dp))
    }
  }
}

/** A centre with dots on rings around it; the dots turn slowly so it reads as a model, not a chart. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RingsView(label: String, rings: List<Ring>) {
  val turn by rememberInfiniteTransition(label = "rings").animateFloat(
    0f, 1f, infiniteRepeatable(tween(24_000, easing = LinearEasing), RepeatMode.Restart), label = "turn",
  )
  val ringColor = MaterialTheme.colorScheme.outline
  val centre = MaterialTheme.colorScheme.error
  val dot = MaterialTheme.colorScheme.primary
  val summary = rings.joinToString(" · ") { (if (it.name.isNotBlank()) "${it.name}: " else "") + it.count }
  Column(
    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(16.dp)).padding(12.dp)
      .semantics { contentDescription = "$label $summary" },
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Box(Modifier.fillMaxWidth(0.8f).aspectRatio(1f), contentAlignment = Alignment.Center) {
      Canvas(Modifier.fillMaxSize()) {
        val r0 = size.minDimension / 2f
        val step = r0 * 0.82f / rings.size
        val core = min(step * 0.7f, r0 * 0.16f)
        val c = center
        rings.forEachIndexed { k, ring ->
          val radius = core + step * (k + 0.6f)
          drawCircle(ringColor, radius, c, style = Stroke(width = 2.dp.toPx()))
          val n = ring.count
          val dir = if (k % 2 == 0) 1 else -1
          for (d in 0 until n) {
            val a = 2 * PI * d / n + dir * 2 * PI * turn / (k + 1) - PI / 2
            drawCircle(dot, 6.dp.toPx(), Offset(c.x + radius * cos(a).toFloat(), c.y + radius * sin(a).toFloat()))
          }
        }
        drawCircle(centre, core, c)
      }
      if (label.isNotBlank()) Text(label, color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
    Spacer(Modifier.height(8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      rings.forEachIndexed { k, r ->
        Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
          Text(
            (if (r.name.isNotBlank()) r.name else Shelf.bn(k + 1)) + " → " + r.count,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
          )
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PickView(p: Part.Pick, bn: Boolean) {
  var chosen by remember(p) { mutableIntStateOf(0) }
  Column(
    Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(16.dp)).padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Text(if (bn) "একটি বেছে নাও" else "Pick one", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      p.options.forEachIndexed { i, o ->
        FilterChip(selected = i == chosen, onClick = { chosen = i }, label = { Text(styled(o.label)) })
      }
    }
    val o = p.options[chosen]
    if (o.rings.isNotEmpty()) RingsView(o.label, o.rings)
    if (o.note.isNotBlank()) Text(styled(o.note), style = MaterialTheme.typography.bodyLarge.copy(lineHeight = BODY))
  }
}

@Composable
private fun RememberView(text: String, bn: Boolean) {
  val accent = Color(0xFFB26A00)
  Row(
    Modifier.fillMaxWidth().background(Color(0xFFFFF4E0), RoundedCornerShape(14.dp)).padding(12.dp),
    verticalAlignment = Alignment.Top,
  ) {
    Icon(Icons.Rounded.Lightbulb, null, tint = accent, modifier = Modifier.size(22.dp))
    Spacer(Modifier.width(10.dp))
    Column {
      Text(if (bn) "মনে রাখো" else "Remember", style = MaterialTheme.typography.labelLarge, color = accent)
      Text(styled(text), style = MaterialTheme.typography.bodyLarge.copy(lineHeight = BODY), color = Color(0xFF3A2A00))
    }
  }
}

@Composable
private fun QuizView(q: Part.Quiz, bn: Boolean) {
  var picked by remember(q) { mutableIntStateOf(-1) }
  val good = Color(0xFF1B7F3B)
  val bad = MaterialTheme.colorScheme.error
  Column(
    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f), RoundedCornerShape(16.dp)).padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text(if (bn) "নিজে যাচাই করো" else "Check yourself", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
    Text(styled(q.question), style = MaterialTheme.typography.titleMedium)
    q.options.forEachIndexed { i, o ->
      val shown = picked >= 0
      val color = when {
        shown && i == q.answer -> good
        shown && i == picked -> bad
        else -> MaterialTheme.colorScheme.outline
      }
      Surface(
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(if (shown && (i == q.answer || i == picked)) 2.dp else 1.dp, color),
        color = if (shown && i == q.answer) good.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().clickable(enabled = !shown) { picked = i },
      ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
          Text(styled(o), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
          if (shown && i == q.answer) Text("✓", color = good, style = MaterialTheme.typography.titleMedium)
          if (shown && i == picked && i != q.answer) Text("✗", color = bad, style = MaterialTheme.typography.titleMedium)
        }
      }
    }
    if (picked >= 0) {
      Text(
        if (picked == q.answer) (if (bn) "ঠিক বলেছ!" else "Right!")
        else (if (bn) "এবার হয়নি — সবুজটি সঠিক উত্তর।" else "Not this time — the green one is right."),
        color = if (picked == q.answer) good else bad,
        style = MaterialTheme.typography.labelLarge,
      )
      TextButton(onClick = { picked = -1 }) { Text(if (bn) "আবার চেষ্টা" else "Try again") }
    }
  }
}

@Composable
private fun BusyCard(status: String, written: Int, planned: Int, bn: Boolean) {
  Surface(
    shape = RoundedCornerShape(20.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
      CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp)
      Spacer(Modifier.width(14.dp))
      Column {
        Text(status.ifBlank { if (bn) "তৈরি হচ্ছে…" else "Working…" }, style = MaterialTheme.typography.titleSmall)
        Text(
          if (written == 0) (if (bn) "প্রথম দৃশ্যটি আসতে এক মিনিটের মতো লাগতে পারে।" else "The first scene can take about a minute.")
          else (if (bn) "পড়তে থাকো, বাকি দৃশ্য নিচে আসছে।" else "Keep reading; the rest is on its way."),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (planned > 0) Text(
          if (bn) "${Shelf.bn(written)}/${Shelf.bn(planned)} দৃশ্য তৈরি" else "$written of $planned scenes ready",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
        )
      }
    }
  }
}

@Composable
private fun ErrorCard(message: String, bn: Boolean, onRetry: () -> Unit) {
  Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Text(message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onErrorContainer)
      Button(onClick = onRetry) { Text(if (bn) "আবার চেষ্টা করো" else "Try again") }
    }
  }
}
