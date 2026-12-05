package com.offlinegemma.explainer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.offlinegemma.explainer.LibraryState.Place
import com.offlinegemma.explainer.book.Book
import com.offlinegemma.explainer.book.BookInfo
import com.offlinegemma.explainer.book.Shelf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The library: a shelf of books, each book's contents, and the reader. Its own back stack; [onExit]
 * is called when back is pressed on the shelf.
 */
@Composable
fun LibraryScreen(state: LibraryState, onExit: () -> Unit) {
  BackHandler { if (!state.back()) onExit() }
  AnimatedContent(state.place, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "library") { p ->
    when (p) {
      Place.Shelf -> ShelfScreen(state, onExit)
      is Place.Index -> IndexScreen(state, p.bookId)
      is Place.Reader -> ReaderScreen(state, p)
      is Place.Lesson -> LessonScreen(state)
    }
  }
}

// ---------- shelf ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShelfScreen(state: LibraryState, onExit: () -> Unit) {
  val loaded by produceState<Result<List<BookInfo>>?>(null) {
    value = withContext(Dispatchers.IO) { runCatching { state.books.library() } }
  }
  Scaffold(
    topBar = {
      TopAppBar(
        title = { Column { Text("লাইব্রেরি"); Text("Library", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
        navigationIcon = { IconButton(onClick = onExit) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
      )
    },
  ) { pad ->
    val books = loaded?.getOrNull()
    when {
      loaded == null -> Box(Modifier.padding(pad).fillMaxSize())
      books == null -> Problem(Modifier.padding(pad), loaded?.exceptionOrNull()?.message ?: "The library could not be read.")
      else -> ShelfBody(state, books, Modifier.padding(pad))
    }
  }
}

@Composable
private fun ShelfBody(state: LibraryState, books: List<BookInfo>, modifier: Modifier) {
  val f = state.filter
  val shown = Shelf.filter(books, f)
  LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    item { AskCard(state) }
    item {
      OutlinedTextField(
        value = f.query,
        onValueChange = { state.filter = f.copy(query = it) },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        placeholder = { Text("বই খুঁজুন") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
    }
    item {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ChipRow("শ্রেণি", Shelf.classes(books), f.classLevel, { Shelf.classLabel(listOf(it)) }) { state.filter = f.copy(classLevel = it) }
        ChipRow("বিষয়", Shelf.subjects(books), f.subject, { it }) { state.filter = f.copy(subject = it) }
        ChipRow("ধরন", Shelf.categories(books), f.category, Shelf::categoryLabel) { state.filter = f.copy(category = it) }
      }
    }
    if (shown.isEmpty()) {
      item {
        Text(
          "এই বাছাইয়ে কোনো বই নেই।",
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(vertical = 24.dp),
        )
      }
    }
    items(shown, key = { it.id }) { b -> BookCard(state, b) { state.place = Place.Index(b.id) } }
  }
}

/** "Explain anything": a free question, answered as a lesson built from the books. */
@Composable
private fun AskCard(state: LibraryState) {
  var q by rememberSaveable { mutableStateOf("") }
  Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        Spacer(Modifier.width(8.dp))
        Column {
          Text("যেকোনো বিষয় বুঝে নাও", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
          Text("ছবি, ধাপ আর ছোট কুইজ দিয়ে বুঝিয়ে দেবে", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
        }
      }
      OutlinedTextField(
        value = q,
        onValueChange = { q = it },
        placeholder = { Text("যেমন: ইলেকট্রন বিন্যাস কীভাবে হয়?") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { state.ask(q) }),
        modifier = Modifier.fillMaxWidth(),
      )
      Button(onClick = { state.ask(q) }, enabled = q.isNotBlank(), modifier = Modifier.align(Alignment.End)) {
        Text("বুঝিয়ে দাও")
      }
    }
  }
}

@Composable
private fun <T> ChipRow(label: String, values: List<T>, chosen: T?, name: (T) -> String, onPick: (T?) -> Unit) {
  if (values.isEmpty()) return
  Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(44.dp))
    FilterChip(selected = chosen == null, onClick = { onPick(null) }, label = { Text("সব") })
    values.forEach { v ->
      Spacer(Modifier.width(6.dp))
      FilterChip(selected = chosen == v, onClick = { onPick(if (chosen == v) null else v) }, label = { Text(name(v)) })
    }
  }
}

@Composable
private fun BookCard(state: LibraryState, b: BookInfo, onOpen: () -> Unit) {
  Surface(
    onClick = onOpen,
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
      Cover(state, b, Modifier.size(width = 72.dp, height = 96.dp))
      Spacer(Modifier.width(14.dp))
      Column(Modifier.weight(1f)) {
        Text(b.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (b.titleEn.isNotBlank()) Text(b.titleEn, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        Text(
          listOf(Shelf.classLabel(b.classes), Shelf.categoryLabel(b.category)).joinToString(" · "),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
        )
        val by = listOf(b.publisher, if (b.year > 0) Shelf.bn(b.year) else "").filter { it.isNotBlank() }.joinToString(" · ")
        if (by.isNotBlank()) Text(by, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
  }
}

@Composable
private fun Cover(state: LibraryState, b: BookInfo, modifier: Modifier) {
  val bmp by produceState<android.graphics.Bitmap?>(null, b.cover) {
    value = b.cover?.let { c -> withContext(Dispatchers.IO) { state.books.picture(c) } }
  }
  Box(
    modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
    contentAlignment = Alignment.Center,
  ) {
    val image = bmp
    if (image != null) {
      Image(image.asImageBitmap(), b.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    } else {
      Icon(Icons.AutoMirrored.Rounded.MenuBook, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
    }
  }
}

// ---------- contents ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IndexScreen(state: LibraryState, bookId: String) {
  val loaded by produceState<Result<Book>?>(null, bookId) {
    value = withContext(Dispatchers.IO) { runCatching { state.books.book(bookId) } }
  }
  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(loaded?.getOrNull()?.info?.title ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { IconButton(onClick = { state.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
      )
    },
  ) { pad ->
    val book = loaded?.getOrNull()
    when {
      loaded == null -> Box(Modifier.padding(pad).fillMaxSize())
      book == null -> Problem(Modifier.padding(pad), loaded?.exceptionOrNull()?.message ?: "This book could not be read.")
      else -> IndexBody(state, book, Modifier.padding(pad))
    }
  }
}

@Composable
private fun IndexBody(state: LibraryState, book: Book, modifier: Modifier) {
  var open by rememberSaveable(book.info.id) { mutableStateOf(book.chapters.firstOrNull { it.ready }?.n ?: -1) }
  LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    item {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
        Cover(state, book.info, Modifier.size(width = 60.dp, height = 80.dp))
        Spacer(Modifier.width(14.dp))
        Column {
          Text("সূচিপত্র", style = MaterialTheme.typography.titleLarge)
          Text(Shelf.classLabel(book.info.classes) + " · " + book.info.subject, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
    }
    items(book.chapters, key = { it.n }) { ch ->
      val expanded = open == ch.n && ch.ready
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (expanded) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().alpha(if (ch.ready) 1f else 0.55f),
      ) {
        Column {
          Row(
            Modifier.fillMaxWidth().clickable(enabled = ch.ready) { open = if (expanded) -1 else ch.n }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(Shelf.bn(ch.n), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(36.dp))
            Column(Modifier.weight(1f)) {
              Text(ch.title, style = MaterialTheme.typography.titleMedium)
              Text(
                if (ch.ready) "পৃষ্ঠা ${Shelf.bn(ch.firstPage)}–${Shelf.bn(ch.lastPage)}" else "শিগগিরই আসছে",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            if (ch.ready) Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
          }
          if (expanded) {
            TopicRow("অধ্যায়ের শুরু", ch.firstPage, level = 1) { state.place = Place.Reader(book.info.id, ch.n) }
            ch.topics.forEach { t ->
              TopicRow(t.title, t.page, t.level) { state.place = Place.Reader(book.info.id, ch.n, t.page, t.block) }
            }
            Spacer(Modifier.height(8.dp))
          }
        }
      }
    }
  }
}

@Composable
private fun TopicRow(title: String, page: Int, level: Int, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick)
      .padding(start = if (level > 1) 70.dp else 50.dp, end = 16.dp, top = 9.dp, bottom = 9.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      title,
      style = if (level > 1) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
      modifier = Modifier.weight(1f),
    )
    Text(Shelf.bn(page), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}

@Composable
internal fun Problem(modifier: Modifier, message: String) {
  Column(modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
    Text("বইটি খোলা যাচ্ছে না", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}
