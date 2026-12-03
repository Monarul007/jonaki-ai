package com.offlinegemma.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** One question of the archive together with the paper it came from (saved lists mix papers). */
data class BankItem(val paper: ExamPaper, val q: ExamQuestion) {
  val key: String get() = "${paper.id}#${q.n}"
}

enum class BankMode { READ, QUIZ }

/**
 * The question bank's state: the archive, the paper being read, the student's quiz answers and saved
 * questions. Lives in [App] so leaving for a timed exam and coming back keeps the open paper, its mode
 * and the scroll-relevant choices. Answers and saved questions survive restarts (one small prefs file).
 */
class QuestionBankState(private val app: App) {
  private val prefs = app.getSharedPreferences("question_bank", Context.MODE_PRIVATE)
  private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

  var papers by mutableStateOf<List<ExamPaper>>(emptyList())
    private set
  var metas by mutableStateOf<Map<String, ExamMeta>>(emptyMap())
    private set
  var loading by mutableStateOf(true)
    private set

  // Home filters.
  var query by mutableStateOf("")
  var org by mutableStateOf<String?>(null)
  var year by mutableStateOf<Int?>(null)
  var grade by mutableStateOf<String?>(null)
  var subject by mutableStateOf<String?>(null)

  // The open paper (null = home). "saved" opens the student's saved questions as one list.
  var open by mutableStateOf<ExamPaper?>(null)
    private set
  var showingSaved by mutableStateOf(false)
    private set
  var mode by mutableStateOf(BankMode.READ)
  var paperSubject by mutableStateOf<String?>(null)
  var reels by mutableStateOf(false)
  var reelsStart by mutableStateOf(0)

  /** key -> chosen option index, for quiz and reels. */
  val answers = mutableStateMapOf<String, Int>()
  val saved = mutableStateMapOf<String, Boolean>()

  val bengali: Boolean get() = app.prefs.answerBengali

  init {
    runCatching {
      val o = JSONObject(prefs.getString(KEY_ANSWERS, "{}") ?: "{}")
      for (k in o.keys()) answers[k] = o.getInt(k)
    }
    prefs.getStringSet(KEY_SAVED, emptySet())?.forEach { saved[it] = true }
  }

  fun load() {
    if (papers.isNotEmpty()) return
    scope.launch {
      loading = true
      val (p, m) = withContext(Dispatchers.IO) { Exams.papers(app) to Exams.meta(app) }
      papers = p
      metas = m
      loading = false
    }
  }

  fun meta(p: ExamPaper): ExamMeta? = metas[p.id]

  fun openPaper(p: ExamPaper) {
    open = p
    showingSaved = false
    paperSubject = null
    reels = false
  }

  fun openSaved() {
    open = null
    showingSaved = true
    paperSubject = null
    reels = false
  }

  fun close() {
    reels = false
    open = null
    showingSaved = false
  }

  /** The questions on screen: the open paper (or the saved list), narrowed to one subject if chosen. */
  fun items(): List<BankItem> {
    val all = when {
      showingSaved -> savedItems()
      else -> open?.let { p -> p.questions.map { BankItem(p, it) } }.orEmpty()
    }
    return paperSubject?.let { s -> all.filter { it.q.subject == s } } ?: all
  }

  fun savedItems(): List<BankItem> {
    val byId = papers.associateBy { it.id }
    return saved.keys.mapNotNull { key ->
      val id = key.substringBeforeLast('#')
      val n = key.substringAfterLast('#').toIntOrNull() ?: return@mapNotNull null
      val p = byId[id] ?: return@mapNotNull null
      p.questions.firstOrNull { it.n == n }?.let { BankItem(p, it) }
    }.sortedWith(compareBy({ it.paper.title }, { it.q.n }))
  }

  fun answer(item: BankItem, choice: Int) {
    if (answers.containsKey(item.key)) return
    answers[item.key] = choice
    persistAnswers()
  }

  /** Forget this paper's quiz answers (or the shown list's), so it can be taken again. */
  fun resetQuiz(items: List<BankItem>) {
    items.forEach { answers.remove(it.key) }
    persistAnswers()
  }

  fun toggleSaved(item: BankItem) {
    if (saved.remove(item.key) == null) saved[item.key] = true
    prefs.edit().putStringSet(KEY_SAVED, saved.keys.toSet()).apply()
  }

  /** Right / wrong / answered among [items]. */
  fun score(items: List<BankItem>): Triple<Int, Int, Int> {
    var right = 0
    var wrong = 0
    for (it in items) {
      val a = answers[it.key] ?: continue
      if (a == it.q.answer) right++ else wrong++
    }
    return Triple(right, wrong, right + wrong)
  }

  /** How much of a paper has been practised, 0..1. */
  fun progress(p: ExamPaper): Float {
    if (p.questions.isEmpty()) return 0f
    val done = p.questions.count { answers.containsKey("${p.id}#${it.n}") }
    return done.toFloat() / p.questions.size
  }

  private fun persistAnswers() {
    val o = JSONObject()
    answers.forEach { (k, v) -> o.put(k, v) }
    prefs.edit().putString(KEY_ANSWERS, o.toString()).apply()
  }

  fun speak(text: String) {
    app.speaker.readAloud(SPEAK_ID, text)
  }

  fun stopSpeaking() = app.speaker.stop()

  companion object {
    private const val KEY_ANSWERS = "answers"
    private const val KEY_SAVED = "saved"
    private const val SPEAK_ID = -7_000L

    /** The exam pack's name for questions its sources never gave a subject. */
    const val UNSORTED = "শ্রেণিবদ্ধ নয়"
  }
}
