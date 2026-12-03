package com.offlinegemma.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewDay
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinegemma.app.ui.Brand
import com.offlinegemma.app.ui.DeskCard
import com.offlinegemma.app.ui.DeskHero
import com.offlinegemma.app.ui.DeskLabel
import com.offlinegemma.app.ui.Desk
import com.offlinegemma.app.ui.FactChip
import com.offlinegemma.app.ui.HeroBody
import com.offlinegemma.app.ui.HeroEyebrow
import com.offlinegemma.app.ui.HeroStats
import com.offlinegemma.app.ui.HeroTitle
import com.offlinegemma.app.ui.LocalExtraColors
import com.offlinegemma.app.ui.SegmentTabs
import com.offlinegemma.app.ui.Tabular
import com.offlinegemma.app.ui.auroraGlow
import kotlinx.coroutines.launch

/*
 * The question bank: every real paper in the pack, to READ (answers and explanations shown), take as a
 * QUIZ (tap an option, see right or wrong at once, running score), or flick through as REELS (one
 * question a screen, swipe up for the next). A timed, marked sitting of the same paper is one tap
 * away and runs in exam mode.
 *
 * The look is the app's desk language (ui/Desk.kt): navy hero with the aurora glow, calm cards, one
 * accent per meaning — teal for right, the error red for wrong, amber for minus marking.
 */

private fun bn(n: Int, bengali: Boolean): String =
  if (!bengali) "%,d".format(n) else "%,d".format(n).map { c -> if (c in '0'..'9') '০' + (c - '0') else c }.joinToString("")

private fun bnText(s: String, bengali: Boolean): String =
  if (!bengali) s else s.map { c -> if (c in '0'..'9') '০' + (c - '0') else c }.joinToString("")

private fun tintFor(category: String): Color = when (category) {
  "bcs" -> Brand.Indigo
  "ntrca" -> Brand.Teal
  "primary" -> Color(0xFFC77D2B)
  "govt" -> Color(0xFF6C7A89)
  else -> Color(0xFFE0A94A)
}

private fun categoryName(c: String, bengali: Boolean) = when (c) {
  "bcs" -> if (bengali) "বিসিএস" else "BCS"
  "ntrca" -> if (bengali) "শিক্ষক নিবন্ধন" else "NTRCA"
  "primary" -> if (bengali) "প্রাথমিক শিক্ষক" else "Primary"
  "govt" -> if (bengali) "সরকারি চাকরি" else "Govt job"
  else -> if (bengali) "অন্যান্য" else "Other"
}

/** Entry point from the sidebar. [onTimedExam] hands a paper to exam mode for a timed sitting. */
@Composable
fun QuestionBankScreen(bank: QuestionBankState, onBack: () -> Unit, onTimedExam: (ExamPaper) -> Unit) {
  LaunchedEffect(Unit) { bank.load() }
  BackHandler {
    when {
      bank.reels -> { bank.stopSpeaking(); bank.reels = false }
      bank.open != null || bank.showingSaved -> bank.close()
      else -> onBack()
    }
  }
  Box(Modifier.fillMaxSize()) {
    AuroraBackground()
    when {
      bank.reels -> ReelsScreen(bank)
      bank.open != null || bank.showingSaved -> PaperScreen(bank, onTimedExam)
      else -> BankHome(bank, onBack)
    }
  }
}

/* ================================================================== home */

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun BankHome(bank: QuestionBankState, onBack: () -> Unit) {
  val bengali = bank.bengali
  fun t(b: String, e: String) = if (bengali) b else e
  val scheme = MaterialTheme.colorScheme
  val papers = bank.papers
  val metas = bank.metas
  var filtersOpen by remember { mutableStateOf(false) }

  fun codeOf(p: ExamPaper) = metas[p.id]?.code?.ifBlank { p.category.uppercase() } ?: p.category.uppercase()
  val orgs = remember(papers, metas) {
    papers.groupingBy { codeOf(it) }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value }
  }
  val orgNames = remember(papers, metas) {
    papers.mapNotNull { p -> metas[p.id]?.let { codeOf(p) to it.organization } }.filter { it.second.isNotBlank() }.toMap()
  }
  fun orgLabel(code: String) = if (!bengali) code else when (code) {
    "BCS" -> "বিসিএস"
    "NTRCA" -> "শিক্ষক নিবন্ধন"
    "MOPME" -> "প্রাথমিক শিক্ষক"
    else -> orgNames[code] ?: code
  }
  fun fold(s: String) = s.lowercase().map { c -> if (c in '০'..'৯') '0' + (c - '০') else c }.joinToString("")
  val needle = fold(bank.query.trim())
  val shown = papers.filter { p ->
    val m = metas[p.id]
    val hay = fold(p.title + " " + p.titleBn + " " + (m?.organization ?: "") + " " + codeOf(p))
    (needle.isBlank() || needle.split(' ').filter { it.isNotBlank() }.all { hay.contains(it) }) &&
      (bank.org == null || codeOf(p) == bank.org) &&
      (bank.year == null || m?.year == bank.year) &&
      (bank.grade == null || m?.grade == bank.grade) &&
      (bank.subject == null || p.subjects.any { it.name == bank.subject })
  }.sortedWith(compareByDescending<ExamPaper> { metas[it.id]?.year ?: 0 }.thenBy { it.title })
  val totalQ = remember(papers) { papers.sumOf { it.questions.size } }
  val practised = bank.answers.size
  val inProgress = papers.map { it to bank.progress(it) }.filter { it.second in 0.001f..0.999f }
    .sortedByDescending { it.second }.take(6)
  val filterCount = listOfNotNull(bank.year, bank.grade, bank.subject).size

  LazyColumn(
    Modifier.fillMaxSize().statusBarsPadding(),
    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 36.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("ফিরে যান", "Back")) }
        Spacer(Modifier.weight(1f))
      }
    }
    item {
      DeskHero {
        HeroEyebrow(t("জোনাকি · আসল প্রশ্নের ভাণ্ডার", "Jonaki · real past papers"))
        Spacer(Modifier.height(8.dp))
        HeroTitle(t("প্রশ্নব্যাংক", "Question bank"), size = 30)
        Spacer(Modifier.height(6.dp))
        HeroBody(t("পড়ুন, কুইজ দিন বা রিলসে এক এক করে ঝালাই করুন।", "Read, quiz yourself, or flick through as reels."))
        Spacer(Modifier.height(16.dp))
        HeroStats(
          Triple(bn(papers.size, bengali), t("প্রশ্নপত্র", "papers"), Color.White),
          Triple(bn(totalQ, bengali), t("প্রশ্ন", "questions"), Desk.OnNavyViolet),
          Triple(bn(practised, bengali), t("অনুশীলন করেছেন", "practised"), Desk.OnNavyTeal),
        )
      }
    }
    item {
      SearchField(bank.query, { bank.query = it }, t("পরীক্ষা, প্রতিষ্ঠান বা সাল খুঁজুন", "Search exam, organisation or year"))
    }
    item {
      Row(verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          item { BankChip(t("সব", "All"), bank.org == null) { bank.org = null } }
          items(orgs) { (code, count) ->
            BankChip(orgLabel(code) + "  " + bn(count, bengali), bank.org == code) {
              bank.org = if (bank.org == code) null else code
            }
          }
        }
        Spacer(Modifier.width(8.dp))
        Surface(
          onClick = { filtersOpen = true },
          shape = CircleShape,
          color = if (filterCount > 0) Brand.Indigo else scheme.surfaceContainerHigh,
          modifier = Modifier.size(40.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Tune, t("ফিল্টার", "Filters"), Modifier.size(20.dp), tint = if (filterCount > 0) Color.White else scheme.onSurfaceVariant)
          }
        }
      }
    }
    if (filterCount > 0) {
      item {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          bank.year?.let { RemovableChip(bn(it, bengali).replace(",", "")) { bank.year = null } }
          bank.grade?.let { RemovableChip(it) { bank.grade = null } }
          bank.subject?.let { RemovableChip(it) { bank.subject = null } }
        }
      }
    }
    if (bank.loading) {
      item {
        Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
          Text(t("প্রশ্নপত্র খোলা হচ্ছে…", "Opening the papers…"), color = scheme.onSurfaceVariant)
        }
      }
    }
    if (!bank.loading && bank.query.isBlank() && bank.org == null && filterCount == 0) {
      if (inProgress.isNotEmpty()) {
        item { DeskLabel(t("চালিয়ে যান", "Continue")) }
        item {
          LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(inProgress) { (p, prog) -> ContinueCard(p, prog, bengali) { bank.openPaper(p) } }
          }
        }
      }
      if (bank.saved.isNotEmpty()) {
        item { SavedCard(bank.saved.size, bengali) { bank.openSaved() } }
      }
    }
    if (!bank.loading) {
      item {
        DeskLabel(t("প্রশ্নপত্র", "Papers")) {
          Text(
            bn(shown.size, bengali) + " / " + bn(papers.size, bengali),
            style = MaterialTheme.typography.labelMedium.merge(Tabular),
            color = scheme.onSurfaceVariant,
          )
        }
      }
      if (shown.isEmpty()) {
        item {
          Text(
            t("কিছু পাওয়া যায়নি। অন্য শব্দে খুঁজুন বা ফিল্টার সরান।", "Nothing matches. Try other words or clear a filter."),
            Modifier.fillMaxWidth().padding(28.dp),
            textAlign = TextAlign.Center,
            color = scheme.onSurfaceVariant,
          )
        }
      }
      var lastYear: Int? = -1
      shown.forEach { p ->
        val y = metas[p.id]?.year
        if (y != lastYear) {
          lastYear = y
          item(key = "y$y") { YearRule(y?.let { bn(it, bengali).replace(",", "") } ?: t("সাল অজানা", "Year unknown")) }
        }
        item(key = p.id) { BankPaperCard(p, metas[p.id], bank.progress(p), bengali) { bank.openPaper(p) } }
      }
    }
  }

  if (filtersOpen) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = { filtersOpen = false }, sheetState = sheet) {
      val years = remember(papers, metas) { papers.mapNotNull { metas[it.id]?.year }.distinct().sortedDescending() }
      val grades = remember(papers, metas) { papers.mapNotNull { metas[it.id]?.grade?.takeIf { g -> g.isNotBlank() } }.distinct().sorted() }
      val subjects = remember(papers) {
        // The pack's "not sorted" bucket is in nearly every paper, so as a paper filter it narrows nothing.
        papers.flatMap { p -> p.subjects }.filter { it.name != QuestionBankState.UNSORTED }
          .groupBy { it.name }.mapValues { e -> e.value.sumOf { it.count } }
          .entries.sortedByDescending { it.value }.map { it.key }
      }
      Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(t("ফিল্টার", "Filters"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
          if (filterCount > 0) TextButton(onClick = { bank.year = null; bank.grade = null; bank.subject = null }) { Text(t("সব মুছুন", "Clear all")) }
        }
        DeskLabel(t("সাল", "Year"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          years.forEach { y -> BankChip(bn(y, bengali).replace(",", ""), bank.year == y) { bank.year = if (bank.year == y) null else y } }
        }
        if (grades.isNotEmpty()) {
          DeskLabel(t("গ্রেড", "Grade"))
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            grades.forEach { g -> BankChip(g, bank.grade == g) { bank.grade = if (bank.grade == g) null else g } }
          }
        }
        DeskLabel(t("বিষয়", "Subject"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          subjects.forEach { s -> BankChip(s, bank.subject == s) { bank.subject = if (bank.subject == s) null else s } }
        }
        Spacer(Modifier.height(6.dp))
        Surface(
          onClick = { filtersOpen = false },
          shape = RoundedCornerShape(16.dp),
          color = Color.Transparent,
          modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
          Box(Modifier.background(Brand.aurora), contentAlignment = Alignment.Center) {
            Text(
              t("${bn(shown.size, true)}টি প্রশ্নপত্র দেখুন", "Show ${shown.size} papers"),
              color = Color.White, fontWeight = FontWeight.SemiBold,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, hint: String) {
  val scheme = MaterialTheme.colorScheme
  DeskCard(elevated = false) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
      Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
      Spacer(Modifier.width(12.dp))
      Box(Modifier.weight(1f)) {
        if (value.isEmpty()) Text(hint, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
        BasicTextField(
          value = value,
          onValueChange = onChange,
          singleLine = true,
          textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
          cursorBrush = SolidColor(Brand.Indigo),
          modifier = Modifier.fillMaxWidth(),
        )
      }
      if (value.isNotEmpty()) {
        Icon(Icons.Rounded.Clear, null, Modifier.size(20.dp).clip(CircleShape).clickable { onChange("") }, tint = scheme.onSurfaceVariant)
      }
    }
  }
}

@Composable
private fun BankChip(label: String, selected: Boolean, onClick: () -> Unit) {
  val scheme = MaterialTheme.colorScheme
  Box(
    Modifier
      .clip(RoundedCornerShape(50))
      .then(
        if (selected) Modifier.background(Brand.aurora)
        else Modifier.background(scheme.surfaceContainerLowest).border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(50)),
      )
      .clickable(onClick = onClick)
      .padding(horizontal = 15.dp, vertical = 9.dp),
  ) {
    Text(
      label,
      style = MaterialTheme.typography.labelLarge,
      color = if (selected) Color.White else scheme.onSurface,
      fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
      maxLines = 1,
    )
  }
}

@Composable
private fun RemovableChip(label: String, onRemove: () -> Unit) {
  Row(
    Modifier.clip(RoundedCornerShape(50)).background(Brand.Indigo.copy(alpha = 0.12f)).clickable(onClick = onRemove)
      .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = Brand.Indigo, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.width(4.dp))
    Icon(Icons.Rounded.Close, null, Modifier.size(14.dp), tint = Brand.Indigo)
  }
}

@Composable
private fun YearRule(label: String) {
  Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(label, style = MaterialTheme.typography.titleSmall.merge(Tabular), fontWeight = FontWeight.Bold, color = Brand.Indigo)
    Spacer(Modifier.width(10.dp))
    Box(Modifier.weight(1f).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)))
  }
}

@Composable
private fun BankPaperCard(p: ExamPaper, meta: ExamMeta?, progress: Float, bengali: Boolean, onClick: () -> Unit) {
  val scheme = MaterialTheme.colorScheme
  val tint = tintFor(p.category)
  DeskCard(Modifier.fillMaxWidth(), onClick = onClick) {
    Column(Modifier.padding(16.dp)) {
      Row(verticalAlignment = Alignment.Top) {
        Box(
          Modifier.size(52.dp).clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(tint.copy(alpha = 0.22f), tint.copy(alpha = 0.07f)))),
          contentAlignment = Alignment.Center,
        ) {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
              meta?.year?.let { bnText(it.toString(), bengali) } ?: "—",
              style = MaterialTheme.typography.titleSmall.merge(Tabular), fontWeight = FontWeight.Bold, color = tint,
            )
            Text(
              categoryName(p.category, bengali), fontSize = 8.sp, color = tint, maxLines = 1,
              overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 48.dp),
            )
          }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
          Text(
            if (bengali) p.titleBn else p.title,
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
          )
          val org = meta?.organization.orEmpty()
          if (org.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(org, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
        }
      }
      Spacer(Modifier.height(12.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        FactChip((if (bengali) bn(p.questions.size, true) + " প্রশ্ন" else "${p.questions.size} Qs"))
        FactChip(if (bengali) bn(p.durationMinutes, true) + " মিনিট" else "${p.durationMinutes} min")
        if (p.negative > 0) FactChip("−" + bnText(p.negative.toString().removeSuffix("0").removeSuffix("."), bengali), Desk.AmberInk, Desk.AmberSoft)
        Spacer(Modifier.weight(1f))
        if (progress > 0f) {
          Text(
            bnText(percent(progress), bengali),
            style = MaterialTheme.typography.labelMedium.merge(Tabular), color = Brand.Teal, fontWeight = FontWeight.SemiBold,
          )
        }
      }
      if (progress > 0f) {
        Spacer(Modifier.height(10.dp))
        SlimBar(progress, Brand.Teal, scheme.surfaceContainerHigh, 4.dp)
      }
    }
  }
}

@Composable
private fun ContinueCard(p: ExamPaper, progress: Float, bengali: Boolean, onClick: () -> Unit) {
  Surface(onClick = onClick, shape = Desk.CardShape, color = Color.Transparent, modifier = Modifier.width(220.dp)) {
    Column(
      Modifier.background(Desk.NightBrush).auroraGlow(0.35f, 0.25f).padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(
        if (bengali) p.titleBn else p.title, color = Color.White, fontWeight = FontWeight.SemiBold,
        maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.height(40.dp),
      )
      SlimBar(progress, Desk.OnNavyTeal, Color.White.copy(alpha = 0.15f), 5.dp)
      Text(
        bnText(percent(progress), bengali) + if (bengali) " শেষ" else " done",
        color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium.merge(Tabular),
      )
    }
  }
}

@Composable
private fun SavedCard(count: Int, bengali: Boolean, onClick: () -> Unit) {
  DeskCard(Modifier.fillMaxWidth(), onClick = onClick) {
    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
      Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Brand.Violet.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
      ) { Icon(Icons.Rounded.Bookmark, null, tint = Brand.Violet) }
      Spacer(Modifier.width(14.dp))
      Column(Modifier.weight(1f)) {
        Text(if (bengali) "সংরক্ষিত প্রশ্ন" else "Saved questions", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
        Text(
          if (bengali) "${bn(count, true)}টি প্রশ্ন — আবার দেখতে চাইলে" else "$count to revisit",
          style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

/* ================================================================== paper: read / quiz */

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PaperScreen(bank: QuestionBankState, onTimedExam: (ExamPaper) -> Unit) {
  val bengali = bank.bengali
  fun t(b: String, e: String) = if (bengali) b else e
  val scheme = MaterialTheme.colorScheme
  val paper = bank.open
  val all = remember(paper, bank.showingSaved, bank.saved.size) {
    when {
      bank.showingSaved -> bank.savedItems()
      else -> paper?.questions?.map { BankItem(paper, it) }.orEmpty()
    }
  }
  val items = bank.paperSubject?.let { s -> all.filter { it.q.subject == s } } ?: all
  val subjects = remember(all) { all.groupBy { it.q.subject }.map { it.key to it.value.size }
    .sortedWith(compareBy({ it.first == QuestionBankState.UNSORTED }, { -it.second })) }
  val (right, wrong, done) = bank.score(items)
  val meta = paper?.let { bank.meta(it) }
  val list = rememberLazyListState()
  val scope = rememberCoroutineScope()
  val mathColors = com.offlinegemma.app.Markdown.InlineColors(scheme.onSurface, scheme.surfaceContainerHigh, scheme.primary, scheme.tertiary)

  LazyColumn(
    Modifier.fillMaxSize().statusBarsPadding(),
    state = list,
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 40.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { bank.close() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("ফিরে যান", "Back")) }
        Text(
          if (bank.showingSaved) t("সংরক্ষিত প্রশ্ন", "Saved questions") else t("প্রশ্নপত্র", "Paper"),
          style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
        )
      }
    }
    item {
      DeskHero {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
          if (paper != null) {
            GlassPill(meta?.organization?.ifBlank { null } ?: categoryName(paper.category, bengali))
            GlassPill(if ((meta?.kind ?: "mcq") == "written") t("লিখিত", "Written") else "MCQ")
          } else {
            GlassPill(t("আপনার তালিকা", "Your list"))
          }
        }
        Spacer(Modifier.height(10.dp))
        meta?.date?.takeIf { it.isNotBlank() }?.let { HeroEyebrow(it) ; Spacer(Modifier.height(4.dp)) }
        HeroTitle(
          when {
            paper == null -> t("সংরক্ষিত প্রশ্ন", "Saved questions")
            bengali -> paper.titleBn
            else -> paper.title
          },
          size = 24,
        )
        Spacer(Modifier.height(16.dp))
        if (paper != null) {
          HeroStats(
            Triple(bn(paper.questions.size, bengali), t("প্রশ্ন", "questions"), Color.White),
            Triple(bn(paper.durationMinutes, bengali), t("মিনিট", "minutes"), Desk.OnNavyViolet),
            Triple(
              if (paper.negative > 0) "−" + bnText(paper.negative.toString().removeSuffix("0").removeSuffix("."), bengali) else bnText("0", bengali),
              t("ভুলে কাটা", "per wrong"), Desk.Amber,
            ),
          )
        } else {
          HeroStats(
            Triple(bn(all.size, bengali), t("প্রশ্ন", "questions"), Color.White),
            Triple(bn(bank.score(all).first, bengali), t("সঠিক", "right"), Desk.OnNavyTeal),
          )
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          Surface(
            onClick = { bank.reelsStart = 0; bank.reels = true },
            shape = RoundedCornerShape(16.dp), color = Color.Transparent,
            modifier = Modifier.weight(1f).height(52.dp),
          ) {
            Row(Modifier.background(Brand.aurora), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Rounded.ViewDay, null, tint = Color.White, modifier = Modifier.size(20.dp))
              Spacer(Modifier.width(8.dp))
              Text(t("রিলস মোড", "Reels"), color = Color.White, fontWeight = FontWeight.SemiBold)
            }
          }
          if (paper != null) {
            Surface(
              onClick = { onTimedExam(paper) },
              shape = RoundedCornerShape(16.dp),
              color = Color.White.copy(alpha = 0.10f),
              border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
              modifier = Modifier.weight(1f).height(52.dp),
            ) {
              Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Timer, null, tint = Desk.OnNavyTeal, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(t("সময় ধরে পরীক্ষা", "Timed exam"), color = Color.White, fontWeight = FontWeight.SemiBold)
              }
            }
          }
        }
      }
    }
    stickyHeader {
      Column(
        Modifier.fillMaxWidth().background(scheme.surface).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Box(Modifier.weight(1f)) {
            SegmentTabs(
              listOf("read" to t("📖  পড়া", "📖  Read"), "quiz" to t("🎯  কুইজ", "🎯  Quiz")),
              if (bank.mode == BankMode.READ) "read" else "quiz",
            ) { bank.mode = if (it == "read") BankMode.READ else BankMode.QUIZ }
          }
          AnimatedVisibility(bank.mode == BankMode.QUIZ, enter = fadeIn(), exit = fadeOut()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Spacer(Modifier.width(8.dp))
              ScorePill(right, wrong, bengali)
              IconButton(onClick = { bank.resetQuiz(items) }, enabled = done > 0) {
                Icon(Icons.Rounded.Refresh, t("আবার শুরু", "Start over"))
              }
            }
          }
        }
        if (bank.mode == BankMode.QUIZ && items.isNotEmpty()) {
          SlimBar(done.toFloat() / items.size, Brand.Teal, scheme.surfaceContainerHigh, 4.dp)
        }
        if (subjects.size > 1) {
          LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { BankChip(t("সব বিষয়", "All") + "  " + bn(all.size, bengali), bank.paperSubject == null) { bank.paperSubject = null } }
            items(subjects) { (s, c) ->
              BankChip("$s  ${bn(c, bengali)}", bank.paperSubject == s) { bank.paperSubject = if (bank.paperSubject == s) null else s }
            }
          }
        }
      }
    }
    if (items.isEmpty()) {
      item {
        Text(
          t("এখানে এখনো কোনো প্রশ্ন নেই।", "No questions here yet."),
          Modifier.fillMaxWidth().padding(32.dp), textAlign = TextAlign.Center, color = scheme.onSurfaceVariant,
        )
      }
    }
    items(items.size, key = { items[it].key }) { i ->
      val item = items[i]
      QuestionCard(
        index = i + 1,
        item = item,
        bank = bank,
        showSource = bank.showingSaved,
        mathColors = mathColors,
        onReels = { bank.reelsStart = i; bank.reels = true },
      )
    }
    if (bank.mode == BankMode.QUIZ && done == items.size && items.isNotEmpty()) {
      item { QuizDone(right, wrong, items.size, bengali, onAgain = { bank.resetQuiz(items); scope.launch { list.animateScrollToItem(0) } }) }
    }
  }
}

@Composable
private fun GlassPill(text: String) {
  Text(
    text,
    color = Color.White,
    style = MaterialTheme.typography.labelMedium,
    fontWeight = FontWeight.SemiBold,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
    modifier = Modifier.widthIn(max = 220.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.14f))
      .padding(horizontal = 11.dp, vertical = 5.dp),
  )
}

@Composable
private fun ScorePill(right: Int, wrong: Int, bengali: Boolean) {
  val extra = LocalExtraColors.current
  Row(
    Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 10.dp, vertical = 7.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(Icons.Rounded.Check, null, Modifier.size(15.dp), tint = extra.ok)
    Text(bn(right, bengali), style = MaterialTheme.typography.labelLarge.merge(Tabular), color = extra.ok, fontWeight = FontWeight.Bold)
    Spacer(Modifier.width(10.dp))
    Icon(Icons.Rounded.Close, null, Modifier.size(15.dp), tint = extra.bad)
    Text(bn(wrong, bengali), style = MaterialTheme.typography.labelLarge.merge(Tabular), color = extra.bad, fontWeight = FontWeight.Bold)
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionCard(
  index: Int,
  item: BankItem,
  bank: QuestionBankState,
  showSource: Boolean,
  mathColors: com.offlinegemma.app.Markdown.InlineColors,
  onReels: () -> Unit,
) {
  val bengali = bank.bengali
  fun t(b: String, e: String) = if (bengali) b else e
  val scheme = MaterialTheme.colorScheme
  val extra = LocalExtraColors.current
  val q = item.q
  val picked = bank.answers[item.key]
  val quiz = bank.mode == BankMode.QUIZ
  val reveal = !quiz || picked != null
  var explainOpen by remember(item.key) { mutableStateOf(false) }
  val labels = item.paper.labels

  DeskCard(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
          bn(index, bengali),
          style = MaterialTheme.typography.labelLarge.merge(Tabular), fontWeight = FontWeight.Bold, color = Color.White,
          modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Brand.Indigo).padding(horizontal = 9.dp, vertical = 4.dp),
        )
        FactChip(q.subject)
        if (showSource) FactChip(if (bengali) item.paper.titleBn else item.paper.title)
      }
      Text(com.offlinegemma.app.Markdown.inline(q.text, mathColors), style = MaterialTheme.typography.titleMedium, lineHeight = 26.sp, fontWeight = FontWeight.Medium)
      q.options.forEachIndexed { i, opt ->
        val isKey = i == q.answer
        val state = when {
          !reveal -> OptionState.OPEN
          isKey -> OptionState.RIGHT
          picked == i -> OptionState.WRONG
          else -> OptionState.DIM
        }
        OptionRow(
          label = labels.getOrElse(i) { "${i + 1}" },
          text = com.offlinegemma.app.Markdown.inline(opt, mathColors),
          state = state,
          onClick = if (quiz && picked == null) ({ bank.answer(item, i) }) else null,
        )
      }
      Row(verticalAlignment = Alignment.CenterVertically) {
        if (reveal && !q.explain.isNullOrBlank()) {
          Row(
            Modifier.clip(RoundedCornerShape(50)).background(Desk.AmberSoft).clickable { explainOpen = !explainOpen }
              .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(Icons.Rounded.Lightbulb, null, Modifier.size(16.dp), tint = Desk.AmberInk)
            Spacer(Modifier.width(6.dp))
            Text(t("ব্যাখ্যা", "Explanation"), color = Desk.AmberInk, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Icon(if (explainOpen) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, Modifier.size(18.dp), tint = Desk.AmberInk)
          }
        } else if (quiz && picked == null) {
          Text(t("একটি উত্তর বেছে নিন", "Pick an answer"), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
        }
        Spacer(Modifier.weight(1f))
        SmallIcon(Icons.AutoMirrored.Rounded.VolumeUp, t("পড়ে শোনান", "Read aloud")) { bank.speak(speakable(q, labels, reveal)) }
        SmallIcon(Icons.Rounded.PlayArrow, t("এখান থেকে রিলস", "Reels from here"), onClick = onReels)
        val isSaved = bank.saved.containsKey(item.key)
        SmallIcon(
          if (isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
          t("সংরক্ষণ", "Save"),
          tint = if (isSaved) Brand.Violet else scheme.onSurfaceVariant,
        ) { bank.toggleSaved(item) }
      }
      AnimatedVisibility(explainOpen && reveal, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Text(
          com.offlinegemma.app.Markdown.inline(q.explain.orEmpty(), mathColors),
          style = MaterialTheme.typography.bodyMedium, lineHeight = 22.sp,
          modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Desk.AmberSoft.copy(alpha = 0.55f)).padding(14.dp),
          color = scheme.onSurface,
        )
      }
      if (quiz && picked != null) {
        Text(
          if (picked == q.answer) t("✓ সঠিক!", "✓ Correct!") else t("✗ ভুল — সঠিক উত্তর ${labels.getOrElse(q.answer) { "" }}", "✗ Wrong — the answer is ${labels.getOrElse(q.answer) { "" }}"),
          color = if (picked == q.answer) extra.ok else extra.bad,
          style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
        )
      }
    }
  }
}

private fun speakable(q: ExamQuestion, labels: List<String>, withAnswer: Boolean): String = buildString {
  append(q.text).append(". ")
  q.options.forEachIndexed { i, o -> append(labels.getOrElse(i) { "" }).append(") ").append(o).append(". ") }
  if (withAnswer) append(" উত্তর: ").append(q.options.getOrElse(q.answer) { "" })
}

private enum class OptionState { OPEN, RIGHT, WRONG, DIM }

@Composable
private fun OptionRow(label: String, text: androidx.compose.ui.text.AnnotatedString, state: OptionState, onClick: (() -> Unit)?) {
  val scheme = MaterialTheme.colorScheme
  val extra = LocalExtraColors.current
  val bg by animateColorAsState(
    when (state) {
      OptionState.RIGHT -> extra.okContainer
      OptionState.WRONG -> extra.badContainer
      else -> scheme.surfaceContainerLow
    }, label = "optBg",
  )
  val border = when (state) {
    OptionState.RIGHT -> extra.ok
    OptionState.WRONG -> extra.bad
    else -> scheme.outlineVariant.copy(alpha = 0.6f)
  }
  val alpha by animateFloatAsState(if (state == OptionState.DIM) 0.55f else 1f, label = "optAlpha")
  Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(bg).border(1.dp, border, RoundedCornerShape(14.dp))
      .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
      .padding(horizontal = 12.dp, vertical = 11.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      Modifier.size(28.dp).clip(CircleShape).background(
        when (state) {
          OptionState.RIGHT -> extra.ok
          OptionState.WRONG -> extra.bad
          else -> scheme.surfaceContainerHighest
        },
      ),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
        color = if (state == OptionState.RIGHT || state == OptionState.WRONG) Color.White else scheme.onSurfaceVariant,
      )
    }
    Spacer(Modifier.width(12.dp))
    Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), color = scheme.onSurface.copy(alpha = alpha))
    if (state == OptionState.RIGHT) Icon(Icons.Rounded.Check, null, tint = extra.ok, modifier = Modifier.size(20.dp))
    if (state == OptionState.WRONG) Icon(Icons.Rounded.Close, null, tint = extra.bad, modifier = Modifier.size(20.dp))
  }
}

@Composable
private fun SmallIcon(icon: ImageVector, description: String, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, onClick: () -> Unit) {
  Box(Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
    Icon(icon, description, Modifier.size(20.dp), tint = tint)
  }
}

@Composable
private fun QuizDone(right: Int, wrong: Int, total: Int, bengali: Boolean, onAgain: () -> Unit) {
  fun t(b: String, e: String) = if (bengali) b else e
  DeskHero {
    HeroEyebrow(t("কুইজ শেষ", "Quiz complete"))
    Spacer(Modifier.height(6.dp))
    HeroTitle(bn(right, bengali) + " / " + bn(total, bengali), size = 34)
    Spacer(Modifier.height(4.dp))
    HeroBody(
      when {
        right * 10 >= total * 8 -> t("দারুণ! প্রস্তুতি খুব ভালো।", "Excellent — you are well prepared.")
        right * 10 >= total * 5 -> t("ভালো হয়েছে। ভুলগুলো আরেকবার দেখে নিন।", "Good. Look over the ones you missed.")
        else -> t("চালিয়ে যান — ভুলগুলো পড়ে আবার চেষ্টা করুন।", "Keep going — read the misses and try again.")
      },
    )
    Spacer(Modifier.height(14.dp))
    HeroStats(
      Triple(bn(right, bengali), t("সঠিক", "right"), Desk.OnNavyTeal),
      Triple(bn(wrong, bengali), t("ভুল", "wrong"), Color(0xFFFFB4AB)),
    )
    Spacer(Modifier.height(14.dp))
    Surface(onClick = onAgain, shape = RoundedCornerShape(16.dp), color = Color.White.copy(alpha = 0.14f), modifier = Modifier.fillMaxWidth().height(48.dp)) {
      Box(contentAlignment = Alignment.Center) { Text(t("আবার দিন", "Try again"), color = Color.White, fontWeight = FontWeight.SemiBold) }
    }
  }
}

/* ================================================================== reels */

@Composable
private fun ReelsScreen(bank: QuestionBankState) {
  val bengali = bank.bengali
  fun t(b: String, e: String) = if (bengali) b else e
  val items = remember(bank.open, bank.showingSaved, bank.paperSubject) { bank.items() }
  if (items.isEmpty()) { bank.reels = false; return }
  val pager = rememberPagerState(initialPage = bank.reelsStart.coerceIn(0, items.lastIndex)) { items.size }
  val scope = rememberCoroutineScope()
  val (right, wrong, _) = bank.score(items)
  LaunchedEffect(pager.currentPage) { bank.stopSpeaking() }

  Box(Modifier.fillMaxSize().background(Desk.NightBrush).auroraGlow(0.45f, 0.30f)) {
    val bridge = remember(pager) { ReelScrollBridge(pager, scope) }
    VerticalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
      ReelPage(items[page], bank, bridge, onNext = {
        if (page < items.lastIndex) scope.launch { pager.animateScrollToPage(page + 1) }
      })
    }
    // Top bar: close, position, score.
    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
          Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)).clickable { bank.stopSpeaking(); bank.reels = false },
          contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Close, t("বন্ধ করুন", "Close"), tint = Color.White) }
        Spacer(Modifier.width(10.dp))
        Text(
          bn(pager.currentPage + 1, bengali) + " / " + bn(items.size, bengali),
          color = Color.White, style = MaterialTheme.typography.titleSmall.merge(Tabular), fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.weight(1f))
        Row(
          Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 7.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(Icons.Rounded.Check, null, Modifier.size(15.dp), tint = Desk.OnNavyTeal)
          Text(bn(right, bengali), color = Desk.OnNavyTeal, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge.merge(Tabular))
          Spacer(Modifier.width(10.dp))
          Icon(Icons.Rounded.Close, null, Modifier.size(15.dp), tint = Color(0xFFFFB4AB))
          Text(bn(wrong, bengali), color = Color(0xFFFFB4AB), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge.merge(Tabular))
        }
      }
      Spacer(Modifier.height(10.dp))
      SlimBar((pager.currentPage + 1f) / items.size, Desk.OnNavyTeal, Color.White.copy(alpha = 0.14f), 3.dp)
    }
    if (pager.currentPage == 0 && items.size > 1) {
      Column(
        Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Icon(Icons.Rounded.KeyboardArrowUp, null, tint = Color.White.copy(alpha = 0.6f))
        Text(t("পরের প্রশ্নে যেতে উপরে সোয়াইপ করুন", "Swipe up for the next question"), color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReelPage(item: BankItem, bank: QuestionBankState, bridge: NestedScrollConnection, onNext: () -> Unit) {
  val bengali = bank.bengali
  fun t(b: String, e: String) = if (bengali) b else e
  val q = item.q
  val labels = item.paper.labels
  val picked = bank.answers[item.key]
  var explainOpen by remember(item.key) { mutableStateOf(false) }
  val onNavy = com.offlinegemma.app.Markdown.InlineColors(Color.White, Color.White.copy(alpha = 0.12f), Desk.OnNavyTeal, Desk.OnNavyViolet)
  val isSaved = bank.saved.containsKey(item.key)
  val good = Color(0xFF34D399)
  val bad = Color(0xFFFF8A80)
  val scroll = rememberScrollState()
  // An opened explanation usually starts below the fold: bring it into view.
  LaunchedEffect(explainOpen) {
    if (explainOpen) {
      kotlinx.coroutines.delay(80)
      scroll.animateScrollTo(scroll.maxValue)
    }
  }

  Box(Modifier.fillMaxSize()) {
    Column(
      Modifier.fillMaxSize().nestedScroll(bridge).statusBarsPadding().navigationBarsPadding()
        .padding(top = 70.dp, bottom = 24.dp, start = 20.dp, end = 76.dp)
        .verticalScroll(scroll),
      verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
      Spacer(Modifier.height(24.dp))
      FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GlassPill(q.subject)
        GlassPill(if (bengali) item.paper.titleBn else item.paper.title)
      }
      Text(
        com.offlinegemma.app.Markdown.inline(q.text, onNavy),
        color = Color.White, fontSize = 22.sp, lineHeight = 31.sp, fontWeight = FontWeight.SemiBold,
      )
      Spacer(Modifier.height(4.dp))
      q.options.forEachIndexed { i, opt ->
        val state = when {
          picked == null -> OptionState.OPEN
          i == q.answer -> OptionState.RIGHT
          i == picked -> OptionState.WRONG
          else -> OptionState.DIM
        }
        val bg by animateColorAsState(
          when (state) {
            OptionState.RIGHT -> good.copy(alpha = 0.22f)
            OptionState.WRONG -> bad.copy(alpha = 0.22f)
            else -> Color.White.copy(alpha = 0.08f)
          }, label = "reelBg",
        )
        Row(
          Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(bg)
            .border(1.dp, when (state) { OptionState.RIGHT -> good; OptionState.WRONG -> bad; else -> Color.White.copy(alpha = 0.16f) }, RoundedCornerShape(16.dp))
            .then(if (picked == null) Modifier.clickable { bank.answer(item, i) } else Modifier)
            .padding(horizontal = 14.dp, vertical = 13.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Box(
            Modifier.size(30.dp).clip(CircleShape).background(
              when (state) { OptionState.RIGHT -> good; OptionState.WRONG -> bad; else -> Color.White.copy(alpha = 0.14f) },
            ),
            contentAlignment = Alignment.Center,
          ) { Text(labels.getOrElse(i) { "" }, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge) }
          Spacer(Modifier.width(12.dp))
          Text(
            com.offlinegemma.app.Markdown.inline(opt, onNavy),
            color = Color.White.copy(alpha = if (state == OptionState.DIM) 0.5f else 1f),
            style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f),
          )
          if (state == OptionState.RIGHT) Icon(Icons.Rounded.Check, null, tint = good)
          if (state == OptionState.WRONG) Icon(Icons.Rounded.Close, null, tint = bad)
        }
      }
      AnimatedVisibility(picked != null, enter = fadeIn() + expandVertically(), exit = fadeOut()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.08f)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              if (picked == q.answer) t("✓ সঠিক উত্তর!", "✓ Correct!")
              else t("সঠিক উত্তর: ${labels.getOrElse(q.answer) { "" }}", "Answer: ${labels.getOrElse(q.answer) { "" }}"),
              color = if (picked == q.answer) good else Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
            )
            Surface(onClick = onNext, shape = RoundedCornerShape(50), color = Color.Transparent) {
              Row(Modifier.background(Brand.aurora).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t("পরেরটি", "Next"), color = Color.White, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Color.White, modifier = Modifier.size(18.dp))
              }
            }
          }
          if (explainOpen && !q.explain.isNullOrBlank()) {
            Text(
              com.offlinegemma.app.Markdown.inline(q.explain.orEmpty(), onNavy),
              color = Color.White.copy(alpha = 0.88f), style = MaterialTheme.typography.bodyMedium, lineHeight = 22.sp,
              modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.06f)).padding(14.dp),
            )
          }
        }
      }
    }
    // Side rail, thumb-height on the right like a reel's.
    Column(
      Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 12.dp, bottom = 90.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      RailButton(if (isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, t("সংরক্ষণ", "Save"), if (isSaved) Desk.OnNavyViolet else Color.White) {
        bank.toggleSaved(item)
      }
      RailButton(Icons.AutoMirrored.Rounded.VolumeUp, t("শুনুন", "Listen"), Color.White) { bank.speak(speakable(q, labels, picked != null)) }
      if (!q.explain.isNullOrBlank()) {
        RailButton(Icons.Rounded.Lightbulb, t("ব্যাখ্যা", "Why"), if (explainOpen) Desk.Amber else Color.White, enabled = picked != null) {
          explainOpen = !explainOpen
        }
      }
    }
  }
}

@Composable
private fun RailButton(icon: ImageVector, label: String, tint: Color, enabled: Boolean = true, onClick: () -> Unit) {
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Box(
      // No shadow: under a see-through fill it showed as a grey octagon inside the circle.
      Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = if (enabled) 0.16f else 0.06f))
        .border(1.dp, Color.White.copy(alpha = if (enabled) 0.22f else 0.08f), CircleShape)
        .clickable(enabled = enabled, onClick = onClick),
      contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = tint.copy(alpha = if (enabled) 1f else 0.4f), modifier = Modifier.size(24.dp)) }
    Spacer(Modifier.height(4.dp))
    Text(label, color = Color.White.copy(alpha = if (enabled) 0.8f else 0.4f), style = MaterialTheme.typography.labelSmall)
  }
}

/** A thin rounded progress bar: the Material one draws a stop dot at the end, which reads as "full". */
@Composable
private fun SlimBar(progress: Float, color: Color, track: Color, height: androidx.compose.ui.unit.Dp) {
  Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50)).background(track)) {
    Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(50)).background(color))
  }
}

/** "37%", and never "0%" for a paper that has been started. */
private fun percent(progress: Float): String =
  "${if (progress > 0f) (progress * 100).toInt().coerceAtLeast(1) else 0}%"

/**
 * A reel scrolls its own content (a long question, an opened explanation) and the pager turns pages.
 * Without this the page's scroll kept every swipe once an answered card was a little taller than the
 * screen, so the student could never swipe on. What the page cannot use moves the pager; a released
 * half-turned page settles on the next or previous question by the flick, else snaps back.
 */
private class ReelScrollBridge(
  private val pager: PagerState,
  private val scope: kotlinx.coroutines.CoroutineScope,
) : NestedScrollConnection {
  private val turning get() = pager.currentPageOffsetFraction != 0f

  override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
    // Mid-turn, the page follows the finger both ways before the content scrolls again.
    if (source != NestedScrollSource.UserInput || !turning) return Offset.Zero
    pager.dispatchRawDelta(-available.y)
    return Offset(0f, available.y)
  }

  override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
    if (source != NestedScrollSource.UserInput || available.y == 0f) return Offset.Zero
    pager.dispatchRawDelta(-available.y)
    return Offset(0f, available.y)
  }

  override suspend fun onPreFling(available: Velocity): Velocity {
    if (!turning) return Velocity.Zero
    val from = pager.settledPage
    val target = when {
      available.y < -FLICK -> from + 1
      available.y > FLICK -> from - 1
      else -> pager.currentPage
    }.coerceIn(0, pager.pageCount - 1)
    scope.launch { pager.animateScrollToPage(target) }
    return available
  }

  private companion object {
    const val FLICK = 900f
  }
}
