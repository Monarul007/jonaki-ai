package com.offlinegemma.explainer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.offlinegemma.explainer.LibraryState.Place
import com.offlinegemma.explainer.book.Block
import com.offlinegemma.explainer.book.Book
import com.offlinegemma.explainer.book.ChapterText
import com.offlinegemma.explainer.book.Inline
import com.offlinegemma.explainer.book.Shelf
import com.offlinegemma.explainer.book.BlockText
import com.offlinegemma.explainer.lesson.LessonRequest
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One row of the reader: a page marker or one block of a page. */
private sealed interface Row_ {
  data class PageMark(val page: Int) : Row_
  data class Item(val page: Int, val index: Int, val block: Block) : Row_
}

private class Loaded(val book: Book, val text: ChapterText)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderScreen(state: LibraryState, at: Place.Reader) {
  val loaded by produceState<Result<Loaded>?>(null, at.bookId, at.chapter) {
    value = withContext(Dispatchers.IO) {
      runCatching {
        val book = state.books.book(at.bookId)
        val ch = book.chapters.first { it.n == at.chapter }
        Loaded(book, state.books.chapter(at.bookId, ch))
      }
    }
  }
  val ch = loaded?.getOrNull()?.text?.chapter
  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(ch?.title ?: "", style = MaterialTheme.typography.titleMedium)
            if (ch != null) Text("অধ্যায় ${Shelf.bn(ch.n)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        },
        navigationIcon = { IconButton(onClick = { state.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
      )
    },
  ) { pad ->
    val l = loaded?.getOrNull()
    when {
      loaded == null -> Box(Modifier.padding(pad).fillMaxSize())
      l == null -> Problem(Modifier.padding(pad), loaded?.exceptionOrNull()?.message ?: "This chapter could not be read.")
      else -> ReaderBody(state, l, at, Modifier.padding(pad))
    }
  }
}

@Composable
private fun ReaderBody(state: LibraryState, l: Loaded, at: Place.Reader, modifier: Modifier) {
  val rows = remember(l) {
    buildList {
      l.text.pages.forEach { p ->
        add(Row_.PageMark(p.number))
        p.blocks.forEachIndexed { i, b -> add(Row_.Item(p.number, i, b)) }
      }
    }
  }
  val list = rememberLazyListState()
  LaunchedEffect(rows, at.page, at.block) {
    val target = at.page ?: return@LaunchedEffect
    val i = rows.indexOfFirst { it is Row_.Item && it.page == target && it.index == at.block }
      .takeIf { it >= 0 } ?: rows.indexOfFirst { it is Row_.PageMark && it.page == target }
    if (i >= 0) list.scrollToItem(i)
  }
  val chapters = l.book.chapters
  val pos = chapters.indexOfFirst { it.n == l.text.chapter.n }
  val prev = chapters.subList(0, pos).lastOrNull { it.ready }
  val next = chapters.drop(pos + 1).firstOrNull { it.ready }
  // The passage the student tapped, to explain. Only text blocks can be picked: a heading or a
  // picture alone says too little to build a lesson on.
  var picked by remember(l) { mutableStateOf<Row_.Item?>(null) }
  Box(modifier.fillMaxSize()) {
  LazyColumn(
    Modifier.fillMaxSize(),
    state = list,
    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = if (picked != null) 120.dp else 40.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item(key = "tip") {
      Text(
        "কোনো অংশ বুঝতে কষ্ট হলে সেটিতে ট্যাপ করো — জোনাকি ছবি আর উদাহরণ দিয়ে বুঝিয়ে দেবে।",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(10.dp)).padding(10.dp),
      )
    }
    itemsIndexed(rows, key = { _, r -> if (r is Row_.Item) "${r.page}.${r.index}" else "page${(r as Row_.PageMark).page}" }) { _, r ->
      when (r) {
        is Row_.PageMark -> PageMark(r.page)
        is Row_.Item -> if (explainable(r.block)) {
          val on = picked == r
          Box(
            Modifier.fillMaxWidth()
              .background(if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent, RoundedCornerShape(10.dp))
              .border(if (on) 1.5.dp else 0.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(10.dp))
              .clickable { picked = if (on) null else r }
              .padding(if (on) 6.dp else 0.dp),
          ) { BlockView(state, l.book.info.id, r.block) }
        } else BlockView(state, l.book.info.id, r.block)
      }
    }
    item {
      Row(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (prev != null) OutlinedButton(onClick = { state.place = Place.Reader(at.bookId, prev.n) }, modifier = Modifier.weight(1f)) {
          Text("← অধ্যায় ${Shelf.bn(prev.n)}")
        } else Spacer(Modifier.weight(1f))
        if (next != null) OutlinedButton(onClick = { state.place = Place.Reader(at.bookId, next.n) }, modifier = Modifier.weight(1f)) {
          Text("অধ্যায় ${Shelf.bn(next.n)} →")
        } else Spacer(Modifier.weight(1f))
      }
    }
  }
  val sel = picked
  if (sel != null) {
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = MaterialTheme.colorScheme.inverseSurface,
      shadowElevation = 6.dp,
      modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(14.dp),
    ) {
      Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
          "এই অংশটি বুঝতে চাও?",
          color = MaterialTheme.colorScheme.inverseOnSurface,
          style = MaterialTheme.typography.bodyMedium,
          modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { picked = null }) { Text("না", color = MaterialTheme.colorScheme.inverseOnSurface) }
        Button(onClick = {
          picked = null
          // Back from the lesson returns to this very passage.
          state.place = at.copy(page = sel.page, block = sel.index)
          state.explain(explainRequest(l, rows, sel))
        }) {
          Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("বুঝিয়ে দাও")
        }
      }
    }
  }
  }
}

private fun explainable(b: Block) = b is Block.Para || b is Block.ListBlock || b is Block.Box || b is Block.Table || b is Block.Equation

/** The tapped passage, the heading it sits under, and a picture from the same page. */
private fun explainRequest(l: Loaded, rows: List<Row_>, sel: Row_.Item): LessonRequest {
  val items = rows.filterIsInstance<Row_.Item>()
  val at = items.indexOf(sel)
  val heading = items.subList(0, at).lastOrNull { it.block is Block.Heading }?.let { BlockText.of(it.block) } ?: l.text.chapter.title
  // A short tapped line (an equation, a one-line list) is explained with the paragraph around it.
  val own = BlockText.of(sel.block)
  val around = if (own.length < 160) {
    listOfNotNull(
      items.getOrNull(at - 1)?.takeIf { explainable(it.block) }?.let { BlockText.of(it.block) },
      own,
      items.getOrNull(at + 1)?.takeIf { explainable(it.block) }?.let { BlockText.of(it.block) },
    ).joinToString("\n")
  } else own
  val fig = items.filter { it.page == sel.page }.flatMap { figuresIn(it.block) }.firstOrNull()
  return LessonRequest(
    topic = heading,
    source = around,
    where = "${l.book.info.title} · অধ্যায় ${Shelf.bn(l.text.chapter.n)} · পৃষ্ঠা ${Shelf.bn(sel.page)}",
    picture = fig?.let { "${l.book.info.id}/${it.src}" },
    pictureCaption = fig?.caption?.let(Inline::plain).orEmpty(),
  )
}

private fun figuresIn(b: Block): List<Block.Figure> = when (b) {
  is Block.Figure -> listOf(b)
  is Block.Box -> b.blocks.flatMap(::figuresIn)
  else -> emptyList()
}

@Composable
private fun PageMark(page: Int) {
  Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
    Text(
      "পৃষ্ঠা ${Shelf.bn(page)}",
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.padding(horizontal = 10.dp),
    )
    HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
  }
}

// ---------- blocks ----------

private val BODY_LINE = 1.65.em

@Composable
private fun BlockView(state: LibraryState, bookId: String, b: Block) {
  when (b) {
    is Block.Heading -> Text(
      styled(b.text),
      style = when (b.level) {
        1 -> MaterialTheme.typography.headlineSmall
        2 -> MaterialTheme.typography.titleLarge
        else -> MaterialTheme.typography.titleMedium
      },
      color = if (b.level <= 2) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.padding(top = if (b.level <= 2) 10.dp else 4.dp).semantics { heading() },
    )
    is Block.Para -> Text(styled(b.text), style = MaterialTheme.typography.bodyLarge.copy(lineHeight = BODY_LINE))
    is Block.ListBlock -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
      b.items.forEachIndexed { i, item ->
        Row {
          Text(if (b.ordered) "${Shelf.bn(i + 1)}." else "•", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(26.dp))
          Text(styled(item), style = MaterialTheme.typography.bodyLarge.copy(lineHeight = BODY_LINE), modifier = Modifier.weight(1f))
        }
      }
    }
    is Block.Box -> BoxView(state, bookId, b)
    is Block.Figure -> FigureView(state, bookId, b)
    is Block.Table -> TableView(b)
    is Block.Equation -> Text(
      styled(b.text),
      style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Normal),
      textAlign = TextAlign.Center,
      modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
  }
}

@Composable
private fun BoxView(state: LibraryState, bookId: String, b: Block.Box) {
  val accent = when (b.kind) {
    "outcomes" -> MaterialTheme.colorScheme.tertiary
    "activity", "experiment" -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.secondary
  }
  val label = b.title.ifBlank {
    when (b.kind) {
      "outcomes" -> "এ অধ্যায় পাঠ শেষে আমরা"
      "activity" -> "কাজ"
      "experiment" -> "পরীক্ষা"
      "example" -> "উদাহরণ"
      "exercise" -> "অনুশীলনী"
      else -> ""
    }
  }
  Surface(
    shape = RoundedCornerShape(14.dp),
    color = accent.copy(alpha = 0.06f),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      if (label.isNotBlank()) Text(styled(label), style = MaterialTheme.typography.titleSmall, color = accent)
      b.blocks.forEach { BlockView(state, bookId, it) }
    }
  }
}

@Composable
private fun FigureView(state: LibraryState, bookId: String, b: Block.Figure) {
  val bmp by produceState<android.graphics.Bitmap?>(null, b.src) {
    value = withContext(Dispatchers.IO) { state.books.picture("$bookId/${b.src}") }
  }
  Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    val image = bmp
    val desc = Inline.plain(b.caption).ifBlank { "Figure" }
    if (image != null) {
      Image(
        image.asImageBitmap(),
        contentDescription = desc,
        modifier = Modifier.fillMaxWidth(b.width).aspectRatio(image.width.toFloat() / image.height)
          .background(Color.White, RoundedCornerShape(8.dp)),
      )
    } else {
      Box(Modifier.fillMaxWidth(b.width).height(120.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
        .semantics { contentDescription = desc })
    }
    if (b.caption.isNotBlank()) {
      Text(
        styled(b.caption),
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Normal),
        color = MaterialTheme.colorScheme.primary,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = 6.dp),
      )
    }
  }
}

@Composable
private fun TableView(b: Block.Table) {
  val line = MaterialTheme.colorScheme.outlineVariant
  val cols = b.rows.maxOf { it.size }
  Column(Modifier.fillMaxWidth().border(1.dp, line, RoundedCornerShape(6.dp))) {
    b.rows.forEachIndexed { r, row ->
      val head = b.header && r == 0
      Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min)
          .background(if (head) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),
      ) {
        (0 until cols).forEach { c ->
          if (c > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(line))
          Text(
            styled(row.getOrElse(c) { "" }),
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (head) FontWeight.SemiBold else FontWeight.Normal),
            modifier = Modifier.weight(1f).padding(8.dp),
          )
        }
      }
      if (r < b.rows.size - 1) HorizontalDivider(color = line)
    }
  }
}

/** Book markup -> styled text: lowered/raised numbers in formulas, bold words. */
@Composable
internal fun styled(s: String): AnnotatedString = remember(s) {
  buildAnnotatedString {
    Inline.parse(s).forEach { run ->
      when (run.style) {
        Inline.Style.PLAIN -> append(run.text)
        Inline.Style.BOLD -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(run.text) }
        Inline.Style.SUB -> withStyle(SpanStyle(baselineShift = BaselineShift.Subscript, fontSize = 0.72.em)) { append(run.text) }
        Inline.Style.SUP -> withStyle(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 0.72.em)) { append(run.text) }
      }
    }
  }
}
