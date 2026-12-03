package com.offlinegemma.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The app's "desk" visual language, first built for exam mode and now shared by every screen: a deep
 * navy hero with white figures and a soft aurora glow at the top of a screen, calm neutral cards
 * beneath it, and one accent per meaning (indigo/violet = the app and progress, teal = done or on,
 * amber = caution and minus marking, error red = something went wrong).
 *
 * Radii: 26 hero · 24 cards · 16 tiles and inner panels · pill for chips. Spacing steps of 4.
 */
object Desk {
  val Night = Color(0xFF141838)
  val Deep = Color(0xFF232A66)
  val Dusk = Color(0xFF2E2A78)
  val Amber = Color(0xFFF4B740)
  val AmberInk = Color(0xFF8A5A00)
  val AmberSoft = Color(0xFFFEF4DC)

  /** Light figures on the navy hero: teal for "done/on", lavender for "yours". */
  val OnNavyTeal = Color(0xFF7CE7D6)
  val OnNavyViolet = Color(0xFFC9BCFF)

  /** Subject colours for split bars: distinct, calm, readable on white and on navy. */
  val Palette = listOf(
    Color(0xFF6366F1), Color(0xFF14B8A6), Color(0xFFF59E0B), Color(0xFFEC4899), Color(0xFF8B5CF6),
    Color(0xFF0EA5E9), Color(0xFF22C55E), Color(0xFFF97316), Color(0xFF64748B), Color(0xFFA855F7),
  )

  val HeroShape = RoundedCornerShape(26.dp)
  val CardShape = RoundedCornerShape(24.dp)
  val TileShape = RoundedCornerShape(14.dp)

  /** The navy hero background, for full screens (voice, viewer) rather than one card. */
  val NightBrush = Brush.linearGradient(listOf(Night, Deep, Dusk))
}

/** Numbers that line up: tabular figures, so 1 and 8 take the same width as a count changes. */
val Tabular = TextStyle(fontFeatureSettings = "tnum")

/** The navy hero card. Content sits on white text; the glow is drawn behind it. */
@Composable
fun DeskHero(
  modifier: Modifier = Modifier,
  padding: PaddingValues = PaddingValues(22.dp),
  content: @Composable ColumnScope.() -> Unit,
) {
  val shape = Desk.HeroShape
  Box(
    modifier
      .fillMaxWidth()
      .shadow(18.dp, shape, ambientColor = Brand.Indigo.copy(alpha = 0.35f), spotColor = Brand.Indigo.copy(alpha = 0.35f))
      .clip(shape)
      .background(Desk.NightBrush)
      .auroraGlow()
      .padding(padding),
  ) {
    Column(content = content)
  }
}

/** Two soft glows, violet top-right and teal bottom-left: atmosphere, not decoration. */
fun Modifier.auroraGlow(violet: Float = 0.55f, teal: Float = 0.35f): Modifier = drawBehind {
  drawCircle(
    Brush.radialGradient(listOf(Brand.Violet.copy(alpha = violet), Color.Transparent), center = Offset(size.width * 0.95f, 0f), radius = size.width * 0.6f),
    radius = size.width * 0.6f, center = Offset(size.width * 0.95f, 0f),
  )
  drawCircle(
    Brush.radialGradient(listOf(Brand.Teal.copy(alpha = teal), Color.Transparent), center = Offset(0f, size.height), radius = size.width * 0.55f),
    radius = size.width * 0.55f, center = Offset(0f, size.height),
  )
}

/** Small spaced caps above a hero title ("JONAKI · EXAM CENTRE"). */
@Composable
fun HeroEyebrow(text: String, color: Color = Color.White.copy(alpha = 0.62f)) {
  Text(
    text.uppercase(),
    style = MaterialTheme.typography.labelMedium,
    color = color,
    letterSpacing = 1.4.sp,
    fontWeight = FontWeight.SemiBold,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
  )
}

@Composable
fun HeroTitle(text: String, size: Int = 28) {
  Text(
    text,
    // Tight tracking suits Latin titles only: with it, "প্রশ্নব্যাংক" wrapped after its "ং" on a
    // line with room to spare.
    style = MaterialTheme.typography.headlineMedium.copy(lineBreak = LineBreak.Simple),
    fontSize = size.sp,
    lineHeight = (size + 6).sp,
    letterSpacing = if (text.any { it in 'ঀ'..'৿' }) 0.sp else (-0.4).sp,
    fontWeight = FontWeight.SemiBold,
    color = Color.White,
  )
}

/** Body copy on the hero: white at a calm alpha. */
@Composable
fun HeroBody(text: String) {
  Text(text, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.74f))
}

/** A row of figures inside the hero, divided by hairlines. */
@Composable
fun HeroStats(vararg stats: Triple<String, String, Color>) {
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
      Column(Modifier.weight(1f).padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = tint, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, style = LocalTextStyle.current.merge(Tabular))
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
 * A glass button on the hero: icon over a short label. Used for the home screen's Talk / Scan /
 * Attach, where the hero is the place the eye lands first.
 */
@Composable
fun HeroAction(
  icon: ImageVector,
  label: String,
  description: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  accent: Boolean = false,
) {
  Surface(
    onClick = onClick,
    shape = RoundedCornerShape(18.dp),
    color = if (accent) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f),
    contentColor = Color.White,
    border = BorderStroke(1.dp, Color.White.copy(alpha = if (accent) 0.26f else 0.12f)),
    modifier = modifier.height(76.dp),
  ) {
    Column(
      Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      Icon(icon, description, tint = if (accent) Desk.OnNavyTeal else Color.White, modifier = Modifier.size(22.dp))
      Spacer(Modifier.height(6.dp))
      Text(label, style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
  }
}

/**
 * The calm card under a hero: the lightest surface, a hairline border and a faint indigo shadow, so
 * it lifts off the aurora background in light theme and still reads as a card in dark theme.
 */
@Composable
fun DeskCard(
  modifier: Modifier = Modifier,
  onClick: (() -> Unit)? = null,
  color: Color = deskCardColor(),
  elevated: Boolean = true,
  content: @Composable () -> Unit,
) {
  val shape = Desk.CardShape
  val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
  val lifted = if (elevated) {
    modifier.shadow(10.dp, shape, ambientColor = Brand.Indigo.copy(alpha = 0.10f), spotColor = Brand.Indigo.copy(alpha = 0.14f))
  } else modifier
  if (onClick != null) {
    Surface(onClick = onClick, modifier = lifted, shape = shape, color = color, border = border, content = content)
  } else {
    Surface(lifted, shape = shape, color = color, border = border, content = content)
  }
}

/**
 * Card fill: the lightest surface in light theme (white on the pale aurora). In dark theme the
 * "lowest" surface is darker than the page, so a card would sink into a hole; one step up lifts it.
 */
@Composable
fun deskCardColor(): Color {
  val scheme = MaterialTheme.colorScheme
  return if (scheme.surface.luminance() < 0.5f) scheme.surfaceContainerLow else scheme.surfaceContainerLowest
}

/** Spaced caps above a group of cards ("RECENT", "START WITH"), with an optional action on the right. */
@Composable
fun DeskLabel(text: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
  Row(modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(
      text.uppercase(),
      style = MaterialTheme.typography.labelLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      letterSpacing = 0.8.sp,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.weight(1f),
    )
    trailing?.invoke(this)
  }
}

/** An icon in a softly tinted rounded square: the leading mark of a row. */
@Composable
fun IconTile(icon: ImageVector, tint: Color, modifier: Modifier = Modifier, size: Dp = 42.dp, iconSize: Dp = 21.dp, alpha: Float = 1f) {
  Box(
    modifier
      .size(size)
      .clip(Desk.TileShape)
      .background(Brush.linearGradient(listOf(tint.copy(alpha = 0.20f * alpha), tint.copy(alpha = 0.08f * alpha)))),
    contentAlignment = Alignment.Center,
  ) { Icon(icon, null, tint = tint.copy(alpha = alpha), modifier = Modifier.size(iconSize)) }
}

/** A pill track of choices; the selected one is a raised white pill. Scrolls when it overflows. */
@Composable
fun SegmentTabs(items: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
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
fun FactChip(text: String, fg: Color = MaterialTheme.colorScheme.onSurfaceVariant, bg: Color = MaterialTheme.colorScheme.surfaceContainerHigh) {
  Text(
    text,
    style = MaterialTheme.typography.labelMedium.merge(Tabular),
    color = fg,
    fontWeight = FontWeight.Medium,
    maxLines = 1,
    modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 11.dp, vertical = 5.dp),
  )
}

@Composable
fun FactRow(content: @Composable RowScope.() -> Unit) {
  Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}
