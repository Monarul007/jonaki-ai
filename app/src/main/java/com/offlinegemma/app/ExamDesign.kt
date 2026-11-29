package com.offlinegemma.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinegemma.app.ui.Brand

/**
 * Exam mode's visual language: an "exam desk" — a deep navy hero with white figures and a soft
 * aurora glow at the top of each screen, calm neutral cards beneath it, and one accent per meaning
 * (violet = progress, teal = done, amber = minus marking). Used by every exam screen so they read as
 * one product rather than a set of forms.
 */
internal object ExamLook {
  val Night = Color(0xFF141838)
  val Deep = Color(0xFF232A66)
  val Amber = Color(0xFFF4B740)
  val AmberInk = Color(0xFF8A5A00)
  val AmberSoft = Color(0xFFFEF4DC)

  /** Subject colours for the split bar: distinct, calm, readable on white and on navy. */
  val Palette = listOf(
    Color(0xFF6366F1), Color(0xFF14B8A6), Color(0xFFF59E0B), Color(0xFFEC4899), Color(0xFF8B5CF6),
    Color(0xFF0EA5E9), Color(0xFF22C55E), Color(0xFFF97316), Color(0xFF64748B), Color(0xFFA855F7),
  )
}

/** The navy hero card. Content sits on white text; the glow is drawn behind it. */
@Composable
internal fun DeskHero(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
  val shape = RoundedCornerShape(26.dp)
  Box(
    modifier
      .fillMaxWidth()
      .shadow(18.dp, shape, ambientColor = Brand.Indigo.copy(alpha = 0.35f), spotColor = Brand.Indigo.copy(alpha = 0.35f))
      .clip(shape)
      .background(Brush.linearGradient(listOf(ExamLook.Night, ExamLook.Deep, Color(0xFF2E2A78))))
      .drawBehind {
        // Two soft glows: violet top-right, teal bottom-left. Atmosphere, not decoration.
        drawCircle(
          Brush.radialGradient(listOf(Brand.Violet.copy(alpha = 0.55f), Color.Transparent), center = Offset(size.width * 0.95f, 0f), radius = size.width * 0.6f),
          radius = size.width * 0.6f, center = Offset(size.width * 0.95f, 0f),
        )
        drawCircle(
          Brush.radialGradient(listOf(Brand.Teal.copy(alpha = 0.35f), Color.Transparent), center = Offset(0f, size.height), radius = size.width * 0.55f),
          radius = size.width * 0.55f, center = Offset(0f, size.height),
        )
      }
      .padding(22.dp),
  ) {
    Column(content = content)
  }
}

/** Small spaced caps above a hero title ("JONAKI · EXAM CENTRE"). */
@Composable
internal fun HeroEyebrow(text: String) {
  Text(
    text.uppercase(),
    style = MaterialTheme.typography.labelMedium,
    color = Color.White.copy(alpha = 0.62f),
    letterSpacing = 1.4.sp,
    fontWeight = FontWeight.SemiBold,
  )
}

@Composable
internal fun HeroTitle(text: String, size: Int = 28) {
  Text(
    text,
    style = MaterialTheme.typography.headlineMedium,
    fontSize = size.sp,
    lineHeight = (size + 6).sp,
    letterSpacing = (-0.4).sp,
    fontWeight = FontWeight.SemiBold,
    color = Color.White,
  )
}

/** A row of figures inside the hero, divided by hairlines. */
@Composable
internal fun HeroStats(vararg stats: Triple<String, String, Color>) {
  Row(
    Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(18.dp))
      .background(Color.White.copy(alpha = 0.08f))
      .padding(vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    stats.forEachIndexed { i, (value, label, tint) ->
      if (i > 0) Box(Modifier.width(1.dp).height(30.dp).background(Color.White.copy(alpha = 0.14f)))
      Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = tint, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(
          label,
          color = Color.White.copy(alpha = 0.66f),
          style = MaterialTheme.typography.labelSmall,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

/**
 * The paper's shape at a glance: one stacked bar of section sizes, then a compact two-column legend.
 * Proportions are the point, so the bar carries no numbers; the legend does.
 */
@Composable
internal fun SplitBar(sections: List<Pair<String, Int>>, digits: (Int) -> String, onDark: Boolean = false) {
  val total = sections.sumOf { it.second }.coerceAtLeast(1)
  val lastLive = sections.indexOfLast { it.second > 0 }
  Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))) {
    sections.forEachIndexed { i, (_, n) ->
      if (n <= 0) return@forEachIndexed
      // The colour follows the section's position, so bar and legend always agree.
      Box(Modifier.weight(n.toFloat() / total).height(10.dp).background(ExamLook.Palette[i % ExamLook.Palette.size]))
      if (i < lastLive) Spacer(Modifier.width(2.dp))
    }
  }
  Spacer(Modifier.height(12.dp))
  // Two columns when the names are short; one when they are long (BCS's "Ethics, values and good
  // governance") — a truncated subject name is worse than a taller card.
  val perRow = if (sections.any { it.first.length > 16 }) 1 else 2
  val rows = sections.chunked(perRow)
  Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
    rows.forEachIndexed { r, pair ->
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        pair.forEachIndexed { c, (name, n) ->
          val color = ExamLook.Palette[(r * perRow + c) % ExamLook.Palette.size]
          LegendItem(name, digits(n), color, onDark, Modifier.weight(1f))
        }
        if (pair.size < perRow) Spacer(Modifier.weight(1f))
      }
    }
  }
}

@Composable
private fun LegendItem(name: String, count: String, color: Color, onDark: Boolean, modifier: Modifier) {
  val fg = if (onDark) Color.White else MaterialTheme.colorScheme.onSurface
  Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(8.dp).clip(CircleShape).background(color))
    Spacer(Modifier.width(7.dp))
    Text(
      name,
      Modifier.weight(1f),
      style = MaterialTheme.typography.bodySmall,
      color = fg.copy(alpha = 0.78f),
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.width(6.dp))
    Text(count, style = MaterialTheme.typography.labelLarge, color = fg, fontWeight = FontWeight.SemiBold)
  }
}

/** A pill track of choices; the selected one is a raised white pill. Scrolls when it overflows. */
@Composable
internal fun SegmentTabs(items: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
  val scheme = MaterialTheme.colorScheme
  Row(
    Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(16.dp))
      .background(scheme.surfaceContainerHigh)
      .horizontalScroll(rememberScrollState())
      .padding(4.dp),
    horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    items.forEach { (id, label) ->
      val on = id == selected
      Box(
        Modifier
          .then(if (on) Modifier.shadow(3.dp, RoundedCornerShape(12.dp)) else Modifier)
          .clip(RoundedCornerShape(12.dp))
          .background(if (on) scheme.surfaceContainerLowest else Color.Transparent)
          .clickable { onSelect(id) }
          .padding(horizontal = 14.dp, vertical = 9.dp),
      ) {
        Text(
          label,
          style = MaterialTheme.typography.labelLarge,
          color = if (on) scheme.primary else scheme.onSurfaceVariant,
          fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
          maxLines = 1,
        )
      }
    }
  }
}

/** A quiet fact chip ("100 questions"), optionally tinted (amber for minus marking). */
@Composable
internal fun FactChip(text: String, fg: Color = MaterialTheme.colorScheme.onSurfaceVariant, bg: Color = MaterialTheme.colorScheme.surfaceContainerHigh) {
  Text(
    text,
    style = MaterialTheme.typography.labelMedium,
    color = fg,
    fontWeight = FontWeight.Medium,
    maxLines = 1,
    modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 11.dp, vertical = 5.dp),
  )
}

@Composable
internal fun FactRow(content: @Composable RowScope.() -> Unit) {
  Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}
