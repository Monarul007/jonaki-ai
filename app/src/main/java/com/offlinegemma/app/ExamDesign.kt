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
import com.offlinegemma.app.ui.Desk

/*
 * Exam-only pieces of the shared "desk" look (see ui/Desk.kt): the subject split bar and its legend.
 * Kept here because only exam papers have sections.
 */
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
      Box(Modifier.weight(n.toFloat() / total).height(10.dp).background(Desk.Palette[i % Desk.Palette.size]))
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
          val color = Desk.Palette[(r * perRow + c) % Desk.Palette.size]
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
