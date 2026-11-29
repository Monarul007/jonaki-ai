package com.offlinegemma.app

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.offlinegemma.app.ui.Brand

private fun digits(s: String, bengali: Boolean): String =
  if (!bengali) s else s.map { if (it in '0'..'9') '০' + (it - '0') else it }.joinToString("")

private fun fmt(v: Double): String = if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()

/**
 * Real-exam practice tests: pick BCS / NTRCA / primary / bank, see the paper's shape, change any
 * number (section counts, time, negative marking), and build. Edits are kept per preset until reset.
 */
@Composable
internal fun ExamPresetCard(exam: ExamController, papers: List<ExamPaper>, bengali: Boolean) {
  val context = LocalContext.current
  val scheme = MaterialTheme.colorScheme
  fun t(bn: String, en: String) = if (bengali) bn else en
  var presets by remember { mutableStateOf(ExamPresets.all(context)) }
  if (presets.isEmpty()) return
  var selected by remember { mutableStateOf(presets.first().id) }
  var editing by remember { mutableStateOf(false) }
  val p = presets.firstOrNull { it.id == selected } ?: presets.first()

  fun update(np: ExamPresets.Preset) {
    ExamPresets.save(context, np)
    presets = presets.map { if (it.id == np.id) np else it }
  }

  Surface(
    Modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.large,
    color = scheme.surfaceContainerLow,
    border = BorderStroke(1.dp, Brand.Teal.copy(alpha = 0.34f)),
  ) {
    Column(Modifier.padding(17.dp)) {
      Text(t("আসল পরীক্ষার মতো অনুশীলন", "Practise a real exam"), style = MaterialTheme.typography.titleMedium)
      Spacer(Modifier.height(10.dp))
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        presets.forEach { x ->
          val on = x.id == selected
          Box(
            Modifier.clip(RoundedCornerShape(12.dp))
              .background(if (on) scheme.primaryContainer else scheme.surfaceContainerHigh)
              .clickable { selected = x.id; editing = false }
              .padding(horizontal = 14.dp, vertical = 9.dp),
          ) {
            Text(
              (if (bengali) x.nameBn else x.nameEn).substringBefore(" (").substringBefore(" ("),
              style = MaterialTheme.typography.labelLarge,
              color = if (on) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
              maxLines = 1,
            )
          }
        }
      }
      Spacer(Modifier.height(12.dp))
      Text(if (bengali) p.nameBn else p.nameEn, style = MaterialTheme.typography.titleSmall)
      Spacer(Modifier.height(4.dp))
      Text(if (bengali) p.noteBn else p.noteEn, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
      Spacer(Modifier.height(8.dp))
      val summary = t(
        "${p.total} প্রশ্ন · ${p.minutes} মিনিট · ভুলে −${fmt(p.negative)}" + (if (p.passPercent > 0) " · পাস ${p.passPercent}%" else ""),
        "${p.total} questions · ${p.minutes} min · −${fmt(p.negative)} per wrong" + (if (p.passPercent > 0) " · pass ${p.passPercent}%" else ""),
      )
      Text(digits(summary, bengali), style = MaterialTheme.typography.labelLarge, color = Brand.Teal)
      Spacer(Modifier.height(8.dp))

      p.sections.forEachIndexed { i, s ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Text(
            if (bengali) s.bn else s.en,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          if (editing) {
            IconButton(onClick = {
              update(p.copy(sections = p.sections.mapIndexed { j, x -> if (j == i) x.copy(count = (x.count - 1).coerceAtLeast(0)) else x }))
            }) { Icon(Icons.Rounded.Remove, contentDescription = t("কমাও", "Fewer")) }
          }
          Text(digits(s.count.toString(), bengali), style = MaterialTheme.typography.labelLarge)
          if (editing) {
            IconButton(onClick = {
              update(p.copy(sections = p.sections.mapIndexed { j, x -> if (j == i) x.copy(count = (x.count + 1).coerceAtMost(200)) else x }))
            }) { Icon(Icons.Rounded.Add, contentDescription = t("বাড়াও", "More")) }
          }
        }
      }

      if (editing) {
        Spacer(Modifier.height(6.dp))
        Stepper(t("সময় (মিনিট)", "Time (minutes)"), digits(p.minutes.toString(), bengali),
          onMinus = { update(p.copy(minutes = (p.minutes - 5).coerceAtLeast(5))) },
          onPlus = { update(p.copy(minutes = (p.minutes + 5).coerceAtMost(300))) })
        Stepper(t("প্রতি ভুলে কাটা", "Cut per wrong answer"), digits(fmt(p.negative), bengali),
          onMinus = { update(p.copy(negative = ((p.negative - 0.25).coerceAtLeast(0.0)))) },
          onPlus = { update(p.copy(negative = ((p.negative + 0.25).coerceAtMost(1.0)))) })
        TextButton(onClick = {
          ExamPresets.reset(context, p.id)
          presets = ExamPresets.all(context)
        }) { Text(t("শুরুর মানে ফেরাও", "Reset to defaults")) }
      }

      Spacer(Modifier.height(12.dp))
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
          height = 44,
        )
      }
    }
  }
}

@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    IconButton(onClick = onMinus) { Icon(Icons.Rounded.Remove, contentDescription = null) }
    Text(value, style = MaterialTheme.typography.labelLarge, color = Color.Unspecified)
    IconButton(onClick = onPlus) { Icon(Icons.Rounded.Add, contentDescription = null) }
  }
}
