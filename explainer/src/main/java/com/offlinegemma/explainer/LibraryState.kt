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
import com.offlinegemma.explainer.lesson.FallbackLesson
import com.offlinegemma.explainer.lesson.LessonPrompts
import com.offlinegemma.explainer.lesson.VisualPlan
import com.offlinegemma.explainer.lesson.VisualTeachingPlanner
import com.offlinegemma.explainer.visual.VisualEngine
import com.offlinegemma.explainer.visual.runtime.LearningProgress
import com.offlinegemma.explainer.visual.runtime.ResourceCoordinator
import com.offlinegemma.explainer.visual.runtime.SceneEvent
import androidx.compose.runtime.mutableStateListOf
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
  private val appContext = context.applicationContext
  val books = BookRepository(context.applicationContext.assets)
  /** The visual engine: interactive scenes that work with or without the AI model. */
  val visual: VisualEngine by lazy { VisualEngine(appContext) }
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
    /** Shown above the lesson when it was built without the AI (no model, or the model failed). */
    var notice by mutableStateOf<String?>(null)
    /** Questions the student asked during the lesson, with Jonaki's answers. */
    val followUps = mutableStateListOf<FollowUp>()
    /** Bumped when the student interrupts: the lesson's scenes pause until the student plays them again. */
    var interrupts by mutableStateOf(0)
    val progress = LearningProgress()
    /** The lesson's running hands-on scenes, by scene id: kept here so scrolling never resets them. */
    val sessions = HashMap<String, com.offlinegemma.explainer.visual.runtime.SceneSession>()
  }

  class FollowUp(val question: String) {
    var answer by mutableStateOf<String?>(null)
    var failed by mutableStateOf(false)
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
      val found = withContext(Dispatchers.IO) { runCatching { requestFor(q) }.getOrDefault(LessonRequest(q, "")) }
      // The planner may pick a visual scene and its starting values; anything it gets wrong is refused
      // and the app's own choice (the scene anchored to the book section found) is kept.
      val fallback = VisualPlan("concept_intro", found.demos.firstOrNull())
      val m = model
      val plan = if (m != null && m.isReady) {
        pending.status = if (pending.request.bengali) "দেখানোর উপায় বাছাই করছে…" else "Choosing how to show it…"
        runCatching { VisualTeachingPlanner(m, visual.scenes, visual.blueprints).plan(q, found.source, fallback) }.getOrDefault(fallback)
          .also { m.release() }
      } else fallback
      lastPlan = plan
      val req = found.copy(demos = listOfNotNull(plan.sceneId), blueprint = plan.blueprint, demoSettings = plan.settings)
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

  /** The planner's last choice, for the developer lab. */
  var lastPlan: VisualPlan? = null
    private set

  /**
   * A question asked in the middle of a lesson. The lesson's scenes pause; the answer is written from the
   * lesson's own book text; the student resumes the scene with its play button.
   */
  fun followUp(question: String) {
    val run = lesson ?: return
    val q = question.trim()
    if (q.isEmpty() || !run.done) return
    val f = FollowUp(q)
    run.followUps += f
    run.interrupts++
    run.progress.record(run.request.topic, SceneEvent.StudentInterrupted(q))
    val m = model
    if (m == null || !m.isReady) { f.failed = true; return }
    scope.launch {
      ResourceCoordinator.modelBusy = true
      try {
        val text = m.write(LessonPrompts.followUp(run.request, q), LessonPrompts.ROLE, FOLLOW_UP_TOKENS).trim()
        if (text.isBlank()) f.failed = true else f.answer = text
      } catch (e: CancellationException) { throw e } catch (e: Exception) { f.failed = true } finally {
        ResourceCoordinator.modelBusy = false
        m.release()
      }
    }
  }

  private suspend fun write(run: LessonRun, fresh: Boolean) {
    val m = model
    if (m == null) {
      fallback(run, if (run.request.bengali) "এই ফোনে AI মডেল চালু নেই, তাই বইয়ের মূল কথা আর হাতে-কলমে পরীক্ষাটি দেখানো হলো।" else "No AI model here, so the book's key points and the hands-on demo are shown.")
      return
    }
    ResourceCoordinator.modelBusy = true
    try {
      // The model may still be waking up (it loads when the app opens). Wait a little for it.
      var waited = 0
      while (!m.isReady && waited < WAKE_WAIT_MS) {
        run.status = if (run.request.bengali) "জোনাকি জেগে উঠছে…" else "Jonaki AI is waking up…"
        delay(1000); waited += 1000
      }
      if (!m.isReady) {
        fallback(run, if (run.request.bengali) "AI মডেল এখনো চালু হয়নি, তাই বইয়ের মূল কথা দেখানো হলো। পরে \"নতুন করে লেখো\" চাপো।" else "The AI model is not ready yet, so the book's key points are shown.")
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
      if (!fallback(run, if (run.request.bengali) "AI পাঠটি লিখতে পারেনি, তাই বইয়ের মূল কথা দেখানো হলো।" else "The AI could not write this lesson, so the book's key points are shown.")) {
        run.error = e.message ?: if (run.request.bengali) "পাঠ লেখা যায়নি।" else "The lesson could not be written."
      }
    } finally {
      ResourceCoordinator.modelBusy = false
    }
  }

  /** A lesson from the book's own words and the topic's scenes, with no AI. False when there is nothing to show. */
  private fun fallback(run: LessonRun, notice: String): Boolean {
    val l = FallbackLesson.build(run.request) ?: return false.also {
      if (run.request.demos.isNotEmpty()) { run.notice = notice; run.done = true; run.status = "" }
    }
    run.lesson = l
    run.notice = notice
    run.status = ""
    run.done = true
    return true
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
      demos = visual.scenes.forTopic(hit.bookId, hit.heading.orEmpty()),
      topic = question,
      source = listOfNotNull(hit.heading, hit.text, next?.text).joinToString("\n"),
      where = "${hit.bookTitle} · পৃষ্ঠা ${com.offlinegemma.explainer.book.Shelf.bn(hit.page)}",
      picture = hit.picture?.let { "${hit.bookId}/$it" },
      pictureCaption = hit.pictureCaption,
    )
  }

  private companion object {
    const val WAKE_WAIT_MS = 120_000
    const val FOLLOW_UP_TOKENS = 260
  }
}
