package com.offlinegemma.app

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.offlinegemma.app.ui.Brand
import com.offlinegemma.app.ui.Desk
import com.offlinegemma.app.ui.DeskHero
import com.offlinegemma.app.ui.FactChip
import com.offlinegemma.app.ui.FactRow
import com.offlinegemma.app.ui.HeroEyebrow
import com.offlinegemma.app.ui.HeroStats
import com.offlinegemma.app.ui.HeroTitle
import com.offlinegemma.app.ui.SegmentTabs

private fun digits(s: String, bengali: Boolean): String =
  if (!bengali) s else s.map { if (it in '0'..'9') '০' + (it - '0') else it }.joinToString("")

private fun fmt(v: Double): String = if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()

private const val CUSTOM = "__custom"

/**
 * The one place a practice test starts: tabs for BCS / NTRCA / primary / bank (real exam shapes from
 * exam_presets.json) and Custom (the free mock builder, passed in as [custom]). A preset shows its
 * facts and subject split; "Change" opens per-section counts, time and minus marking, kept per preset.
 */
@Composable
internal fun ExamPresetCard(
  exam: ExamController,
  papers: List<ExamPaper>,
  bengali: Boolean,
  custom: @Composable () -> Unit,
) {
  val context = LocalContext.current
  val scheme = MaterialTheme.colorScheme
  fun t(bn: String, en: String) = if (bengali) bn else en
  var presets by remember { mutableStateOf(ExamPresets.all(context)) }
  var selected by remember { mutableStateOf(presets.firstOrNull()?.id ?: CUSTOM) }
  var editing by remember { mutableStateOf(false) }
  val p = presets.firstOrNull { it.id == selected }

  fun update(np: ExamPresets.Preset) {
    ExamPresets.save(context, np)
    presets = presets.map { if (it.id == np.id) np else it }
  }

  val shape = RoundedCornerShape(24.dp)
  Surface(
    Modifier.fillMaxWidth().shadow(10.dp, shape, ambientColor = Brand.Indigo.copy(alpha = 0.12f), spotColor = Brand.Indigo.copy(alpha = 0.18f)),
    shape = shape,
    color = scheme.surfaceContainerLowest,
    border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
  ) {
    Column(Modifier.padding(18.dp)) {
      SegmentTabs(
        presets.map { it.id to (if (bengali) it.shortBn else it.shortEn) } + (CUSTOM to t("নিজস্ব", "Custom")),
        selected,
      ) { selected = it; editing = false }
      Spacer(Modifier.height(16.dp))

      if (p == null) {
        custom()
        return@Column
      }

      Text(if (bengali) p.nameBn else p.nameEn, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
      Spacer(Modifier.height(4.dp))
      Text(if (bengali) p.noteBn else p.noteEn, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
      Spacer(Modifier.height(12.dp))
      FactRow {
        FactChip(digits("${p.total}", bengali) + t(" প্রশ্ন", " questions"))
        FactChip(digits("${p.minutes}", bengali) + t(" মিনিট", " min"))
        if (p.negative > 0) FactChip("−" + digits(fmt(p.negative), bengali) + t(" / ভুল", " / wrong"), Desk.AmberInk, Desk.AmberSoft)
      }
      if (p.passPercent > 0) {
        Spacer(Modifier.height(6.dp))
        FactChip(t("পাস ", "Pass ") + digits("${p.passPercent}", bengali) + "%", Brand.Teal, Brand.Teal.copy(alpha = 0.12f))
      }
      Spacer(Modifier.height(16.dp))

      if (!editing) {
        SplitBar(p.sections.map { (if (bengali) it.bn else it.en) to it.count }, { digits("$it", bengali) })
      } else {
        p.sections.forEachIndexed { i, s ->
          Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Box(
              Modifier.size(8.dp).clip(CircleShape).background(Desk.Palette[i % Desk.Palette.size]),
            )
            Spacer(Modifier.width(8.dp))
            Text(
              if (bengali) s.bn else s.en,
              style = MaterialTheme.typography.bodyMedium,
              modifier = Modifier.weight(1f),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Stepper(
              digits(s.count.toString(), bengali),
              onMinus = { update(p.copy(sections = p.sections.mapIndexed { j, x -> if (j == i) x.copy(count = (x.count - 1).coerceAtLeast(0)) else x })) },
              onPlus = { update(p.copy(sections = p.sections.mapIndexed { j, x -> if (j == i) x.copy(count = (x.count + 1).coerceAtMost(200)) else x })) },
            )
          }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Text(t("সময় (মিনিট)", "Time (minutes)"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
          Stepper(digits(p.minutes.toString(), bengali),
            onMinus = { update(p.copy(minutes = (p.minutes - 5).coerceAtLeast(5))) },
            onPlus = { update(p.copy(minutes = (p.minutes + 5).coerceAtMost(300))) })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Text(t("প্রতি ভুলে কাটা", "Cut per wrong answer"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
          Stepper(digits(fmt(p.negative), bengali),
            onMinus = { update(p.copy(negative = (p.negative - 0.25).coerceAtLeast(0.0))) },
            onPlus = { update(p.copy(negative = (p.negative + 0.25).coerceAtMost(1.0))) })
        }
        TextButton(onClick = {
          ExamPresets.reset(context, p.id)
          presets = ExamPresets.all(context)
        }) { Text(t("শুরুর মানে ফেরাও", "Reset to defaults")) }
      }

      Spacer(Modifier.height(16.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { editing = !editing }) {
          Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text(if (editing) t("সম্পাদনা শেষ", "Done") else t("বদলাও", "Change"))
        }
        Spacer(Modifier.width(8.dp))
        AuroraButton(
          t("শুরু করুন", "Create"),
          modifier = Modifier.weight(1f),
          onClick = {
            val built = ExamPresets.build(p, papers, System.currentTimeMillis())
            if (built == null) {
              Toast.makeText(context, t("প্রশ্ন পাওয়া যায়নি।", "No questions available."), Toast.LENGTH_SHORT).show()
            } else {
              if (built.mixed) Toast.makeText(
                context,
                t("এই প্রশ্নভান্ডারে বিষয়ের নাম নেই, তাই প্রশ্ন মিশিয়ে দেওয়া হলো।",
                  "This question set has no subject labels, so questions are mixed."),
                Toast.LENGTH_LONG,
              ).show() else if (built.short > 0) Toast.makeText(
                context,
                t("কিছু বিষয়ে যথেষ্ট প্রশ্ন নেই: ${built.short}টি কম।", "Some subjects ran short: ${built.short} fewer questions."),
                Toast.LENGTH_LONG,
              ).show()
              exam.openBrief(built.paper)
            }
          },
          height = 48,
        )
      }
    }
  }
}

@Composable
private fun Stepper(value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
  val scheme = MaterialTheme.colorScheme
  Row(
    Modifier.clip(RoundedCornerShape(50)).background(scheme.surfaceContainerHigh),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    IconButton(onClick = onMinus, modifier = Modifier.size(36.dp)) {
      Icon(Icons.Rounded.Remove, contentDescription = null, modifier = Modifier.size(16.dp))
    }
    Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = Color.Unspecified,
      modifier = Modifier.padding(horizontal = 4.dp))
    IconButton(onClick = onPlus, modifier = Modifier.size(36.dp)) {
      Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
    }
  }
}
