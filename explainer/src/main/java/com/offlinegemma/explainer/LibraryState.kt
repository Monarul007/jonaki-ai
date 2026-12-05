package com.offlinegemma.explainer

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.offlinegemma.explainer.book.BookRepository
import com.offlinegemma.explainer.book.BookSearch
import com.offlinegemma.explainer.book.ShelfFilter
import com.offlinegemma.explainer.lesson.Lesson
import com.offlinegemma.explainer.lesson.LessonModel
import com.offlinegemma.explainer.lesson.LessonRequest
import com.offlinegemma.explainer.lesson.LessonStore
import com.offlinegemma.explainer.lesson.LessonWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Where the student is in the library. Owned by the app (like its other controllers), so leaving the
 * library and coming back returns to the same book and page.
 */
class LibraryState(context: Context) {
  val books = BookRepository(context.applicationContext.assets)
  private val lessons = LessonStore(File(context.applicationContext.filesDir, "lessons"))
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

  /** The app lends its AI model here. Null: lessons cannot be written (reading still works). */
  var model: LessonModel? = null

  sealed interface Place {
    data object Shelf : Place
    data class Index(val bookId: String) : Place
    /** [page]/[block]: where to open; null opens the chapter's start. */
    data class Reader(val bookId: String, val chapter: Int, val page: Int? = null, val block: Int = 0) : Place
    /** A lesson; back returns to [from]. */
    data class Lesson(val from: Place) : Place
  }

  var place: Place by mutableStateOf(Place.Shelf)
  var filter by mutableStateOf(ShelfFilter())

  /** One step back. False when already on the shelf (the caller leaves the library). */
  fun back(): Boolean {
    place = when (val p = place) {
      Place.Shelf -> return false
      is Place.Index -> Place.Shelf
      is Place.Reader -> Place.Index(p.bookId)
      is Place.Lesson -> { stopLesson(); p.from }
    }
    return true
  }

  // ---------------- lessons ----------------

  /** The lesson on screen: what was asked, what is written so far, and what is happening. */
  class LessonRun(val request: LessonRequest) {
    var lesson by mutableStateOf<Lesson?>(null)
    var status by mutableStateOf("")
    var planned by mutableStateOf(0)
    var error by mutableStateOf<String?>(null)
    var done by mutableStateOf(false)
  }

  var lesson by mutableStateOf<LessonRun?>(null)
    private set
  private var job: Job? = null

  /** Opens a lesson for [request]; [fresh] writes it again even if one is saved. */
  fun explain(request: LessonRequest, fresh: Boolean = false) {
    stopLesson()
    val run = LessonRun(request)
    lesson = run
    val from = (place as? Place.Lesson)?.from ?: place
    place = Place.Lesson(from)
    job = scope.launch { write(run, fresh) }
  }

  /** A free question from "explain anything": find the book passage it is about, then explain. */
  fun ask(question: String) {
    val q = question.trim()
    if (q.isEmpty()) return
    stopLesson()
    val pending = LessonRun(LessonRequest(q, ""))
    lesson = pending
    place = Place.Lesson(place.let { if (it is Place.Lesson) it.from else it })
    pending.status = if (pending.request.bengali) "বইয়ে খুঁজছে…" else "Looking in the books…"
    job = scope.launch {
      val req = withContext(Dispatchers.IO) { runCatching { requestFor(q) }.getOrDefault(LessonRequest(q, "")) }
      val run = LessonRun(req)
      lesson = run
      write(run, fresh = false)
    }
  }

  fun retry(fresh: Boolean = true) { lesson?.let { explain(it.request, fresh) } }

  private fun stopLesson() {
    job?.cancel()
    job = null
  }

  private suspend fun write(run: LessonRun, fresh: Boolean) {
    val m = model
    if (m == null) {
      run.error = if (run.request.bengali) "এই অ্যাপে AI মডেল নেই, তাই পাঠ লেখা যাচ্ছে না।" else "No AI model in this app, so no lesson can be written."
      return
    }
    try {
      // The model may still be waking up (it loads when the app opens). Wait a little for it.
      var waited = 0
      while (!m.isReady && waited < WAKE_WAIT_MS) {
        run.status = if (run.request.bengali) "জোনাকি জেগে উঠছে…" else "Jonaki AI is waking up…"
        delay(1000); waited += 1000
      }
      if (!m.isReady) {
        run.error = if (run.request.bengali) "AI মডেল এখনো চালু হয়নি। একটু পরে আবার চেষ্টা করো।" else "The AI model is not ready yet. Try again in a moment."
        return
      }
      val lesson = LessonWriter(m, lessons).write(run.request, fresh) { p ->
        withContext(Dispatchers.Main) {
          run.lesson = p.lesson
          run.status = p.status
          run.planned = p.planned
        }
      }
      run.lesson = lesson
      run.status = ""
      run.done = true
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      run.status = ""
      run.error = e.message ?: if (run.request.bengali) "পাঠ লেখা যায়নি।" else "The lesson could not be written."
    }
  }

  /** The best book passage for a free question, with the next one for context. */
  private fun requestFor(question: String): LessonRequest {
    val passages = books.library().flatMap { info ->
      val book = books.book(info.id)
      book.chapters.filter { it.ready }.flatMap { ch -> BookSearch.passages(info.id, info.title, books.chapter(info.id, ch)) }
    }
    val hit = BookSearch.search(passages, question, 1).firstOrNull()?.passage ?: return LessonRequest(question, "")
    val i = passages.indexOf(hit)
    val next = passages.getOrNull(i + 1)?.takeIf { it.page == hit.page || it.heading == hit.heading }
    return LessonRequest(
      topic = question,
      source = listOfNotNull(hit.heading, hit.text, next?.text).joinToString("\n"),
      where = "${hit.bookTitle} · পৃষ্ঠা ${com.offlinegemma.explainer.book.Shelf.bn(hit.page)}",
      picture = hit.picture?.let { "${hit.bookId}/$it" },
      pictureCaption = hit.pictureCaption,
    )
  }

  private companion object {
    const val WAKE_WAIT_MS = 120_000
  }
}
