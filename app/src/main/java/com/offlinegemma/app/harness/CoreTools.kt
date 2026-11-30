package com.offlinegemma.app.harness

import android.content.Context
import com.offlinegemma.app.Adjudicator
import com.offlinegemma.app.Jina
import com.offlinegemma.app.JsRunner
import com.offlinegemma.app.Knowledge
import com.offlinegemma.app.Semantic
import com.offlinegemma.app.Source
import com.offlinegemma.app.Tools
import com.offlinegemma.app.Tutor
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The tools Jonaki's AI can call. Each wraps code the app already had; what changed is WHO decides:
 * the model calls them when it judges they help, instead of the app running them on word-list rules.
 */
private fun p(name: String, desc: String, type: String = "string", required: Boolean = true) =
  ToolSpec.Param(name, type, desc, required)

class StudySearchTool(private val app: Context) : JonakiTool {
  override val spec = ToolSpec(
    "study_search",
    "Search the student's offline study files: Bangladeshi exam questions with answer keys (BCS, NTRCA), " +
      "textbook passages. Use it first for exam, textbook and Bangladesh questions. Works offline.",
    listOf(p("query", "What to look for, in the question's own language")),
  )

  override suspend fun run(call: ToolCall, ctx: TurnContext): ToolResult {
    val q = call.arg("query").ifBlank { ctx.question }.take(400)
    val semantic = if (Semantic.isReady) runCatching { Semantic.search(app, q, 3).map { it.passage } }.getOrNull() else null
    val hits = semantic?.takeIf { it.isNotEmpty() } ?: runCatching { Knowledge.search(app, q, 3) }.getOrDefault(emptyList())
    if (hits.isEmpty()) return ToolResult("No passage in the study files matches. Try other words, or another tool.", ok = false, chip = "nothing found")
    hits.forEach { Adjudicator.answerKey(it)?.let { k -> ctx.answerKeys += k.answer } }
    val body = hits.mapIndexed { i, h -> "(S${i + 1}) ${h.title}: ${h.text.take(700)}" }.joinToString("\n\n")
    return ToolResult(
      "Study file passages (an 'উত্তর:' line is the official answer key; use a passage only if it states what was asked; " +
        "do not cite these with [n]):\n$body",
      ok = true, chip = "${hits.size} passage(s)",
    )
  }
}

class WebSearchTool(private val app: Context) : JonakiTool {
  override val spec = ToolSpec(
    "web_search",
    "Search the internet for current or unknown facts: news, people in office, prices, dates, results. " +
      "Results are numbered; cite them in the answer like [1].",
    listOf(p("query", "3-8 search words")),
  )

  override fun available(ctx: TurnContext) = ctx.online && ctx.webAllowed

  override suspend fun run(call: ToolCall, ctx: TurnContext): ToolResult {
    val q = call.arg("query").ifBlank { ctx.question }.take(200)
    val r = runCatching { Tutor.webSearch(q, 5) }.getOrNull()
      ?: return ToolResult("The search did not answer (network problem). Try again once, or answer from what you know.", ok = false, chip = "failed")
    val hits = r.sources.zip(r.snippets + List(r.sources.size) { "" }).filter { it.first.url.startsWith("http") }.take(5)
    if (hits.isEmpty()) return ToolResult("No results for '$q'. Try different words.", ok = false, chip = "no results")
    // The two best pages are read too: a snippet alone is often too short to hold the answer.
    val pages = coroutineScope {
      hits.take(2).map { (s, _) ->
        async { s.url to withTimeoutOrNull(15_000) { runCatching { Tools.webFetch(app, s.url, q, 700) }.getOrNull() } }
      }.map { it.await() }.toMap()
    }
    val body = hits.joinToString("\n\n") { (s, snip) ->
      val n = ctx.sources.number(s)
      val page = pages[s.url]?.takeIf { it.ok }?.text?.takeIf { Tools.usablePage(it) }?.take(700).orEmpty()
      "[$n] ${s.title}\n$snip\n$page".trim()
    }
    // The reminder sits in the result, not only the system prompt: on the emulator the model read
    // DuckDuckGo results without the answer and replied "not stated in the search results" instead of
    // trying jina_search. A small model follows what it has just read far better than a rule from the start.
    val next = if (JinaSearchTool.offered(ctx)) "\n\nIf these results do not contain the answer, call jina_search with different words before answering." else ""
    return ToolResult("Web results for '$q' (today is ${today()}; prefer the newest when they disagree):\n\n$body$next", ok = true, chip = "${hits.size} results")
  }
}

/**
 * A second, deeper web search through Jina (the user's own key). The AI decides to use it when
 * web_search (DuckDuckGo) came back without the answer; it returns the result pages' own text, not
 * just snippets, so it costs more time and window. Offered only when a key is set.
 */
class JinaSearchTool : JonakiTool {
  override val spec = ToolSpec(
    "jina_search",
    "A deeper web search that also reads the result pages. Use it only when web_search did not give the " +
      "answer. Results are numbered; cite them like [1].",
    listOf(p("query", "3-8 search words, different from the web_search that failed")),
  )

  override fun available(ctx: TurnContext) = ctx.online && ctx.webAllowed && Jina.hasKey

  companion object {
    /** Worth suggesting after a web_search: available, and not already tried this turn. */
    fun offered(ctx: TurnContext) =
      ctx.online && ctx.webAllowed && Jina.hasKey && ctx.searched.none { it.startsWith("jina_search:") }
  }

  override suspend fun run(call: ToolCall, ctx: TurnContext): ToolResult {
    val q = call.arg("query").ifBlank { ctx.question }.take(200)
    val hits = runCatching { Jina.search(q, 3, readPages = true) }.getOrElse {
      return ToolResult("The deeper search did not answer (${it.message ?: "network problem"}). Answer from what you have.", ok = false, chip = "failed")
    }
    if (hits.isEmpty()) return ToolResult("No results for '$q'.", ok = false, chip = "no results")
    val body = hits.joinToString("\n\n") { h ->
      val n = ctx.sources.number(Source(h.title, h.url))
      val page = Tools.pickLines(Jina.plainLines(h.content), q, 600)
      "[$n] ${h.title}\n${h.snippet}\n$page".trim()
    }
    return ToolResult("Deeper web results for '$q' (today is ${today()}):\n\n$body", ok = true, chip = "${hits.size} results (Jina)")
  }
}

class WebFetchTool(private val app: Context) : JonakiTool {
  override val spec = ToolSpec(
    "web_fetch",
    "Read one web page in full (a link the user gave, or a result worth reading closely).",
    listOf(p("url", "The page address, starting with http")),
  )

  override fun available(ctx: TurnContext) = ctx.online && ctx.webAllowed

  override suspend fun run(call: ToolCall, ctx: TurnContext): ToolResult {
    val url = call.arg("url")
    if (!url.startsWith("http")) return ToolResult("That is not a web address.", ok = false)
    val page = runCatching { Tools.webFetch(app, url, ctx.question, 1800) }.getOrNull()
    if (page == null || !page.ok || !Tools.usablePage(page.text)) return ToolResult("The page could not be read (blocked, empty or needs JavaScript).", ok = false, chip = "unreadable")
    val n = ctx.sources.number(Source(page.title.ifBlank { url }, url))
    return ToolResult("[$n] ${page.title}\n${page.text}", ok = true, chip = page.title.take(40) + if (page.via == "direct") "" else " (${page.via})")
  }
}

class CalculateTool(private val app: Context) : JonakiTool {
  override val spec = ToolSpec(
    "calculate",
    "Work out arithmetic exactly. Use it for EVERY sum, percentage, ratio, average, interest or unit conversion " +
      "instead of doing it in your head. Example: 0.17*2350.",
    listOf(p("expression", "A JavaScript arithmetic expression using only numbers, + - * / ( ) and Math functions")),
  )

  override suspend fun run(call: ToolCall, ctx: TurnContext): ToolResult {
    val expr = call.arg("expression").replace('×', '*').replace('÷', '/').take(300)
    if (expr.isBlank() || !JsRunner.runnable(expr) || Regex("[A-Za-z_]{2,}").findAll(expr).any { !it.value.startsWith("Math") && it.value !in MATH_OK }) {
      return ToolResult("Write the expression with numbers and + - * / ( ) only.", ok = false, chip = "bad expression")
    }
    val r = JsRunner.run(app, "console.log($expr)")
    return if (r.ok && r.output.isNotBlank()) {
      ToolResult("$expr = ${Tools.tidyNumber(r.output.trim())}", ok = true, chip = "= ${Tools.tidyNumber(r.output.trim())}")
    } else ToolResult("The expression could not be worked out: ${r.output.take(200)}", ok = false, chip = "error")
  }

  companion object { private val MATH_OK = setOf("sqrt", "pow", "abs", "round", "floor", "ceil", "log", "PI", "E") }
}

class RunCodeTool(private val app: Context) : JonakiTool {
  override val spec = ToolSpec(
    "run_code",
    "Run a JavaScript program in a sandbox (no internet, no files) and return what it prints with console.log. " +
      "Use it to test code you wrote for the student.",
    listOf(p("code", "Complete JavaScript that prints its result with console.log")),
  )

  override suspend fun run(call: ToolCall, ctx: TurnContext): ToolResult {
    val code = call.arg("code")
    if (code.isBlank() || !JsRunner.runnable(code)) return ToolResult("That code cannot run here (it needs input, the internet, or never stops).", ok = false)
    val r = JsRunner.run(app, code)
    return ToolResult((if (r.ok) "Output:\n" else "Error:\n") + r.output.take(1500), ok = r.ok, chip = if (r.ok) "ran" else "error")
  }
}

class ReadPageTool : JonakiTool {
  override val spec = ToolSpec(
    "read_page",
    "Read the text of the photo the student attached, line by line ([Line N] tags). Use it to find the exact " +
      "question or the lines a question refers to.",
    listOf(
      p("from_line", "First line number (1 for the start)", type = "integer", required = false),
      p("to_line", "Last line number", type = "integer", required = false),
    ),
  )

  // Offered whenever a photo exists: the model may want the printed text the picture is too
  // coarse to resolve (a dense option grid), and the app reads it only if asked.
  override fun available(ctx: TurnContext) = ctx.pageText.isNotBlank() || ctx.pageTextOnDemand != null

  override suspend fun run(call: ToolCall, ctx: TurnContext): ToolResult {
    // Nothing was read up front: read it now, once, and keep it on the context for the next call.
    val text = ctx.pageText.ifBlank {
      ctx.readPageText.ifBlank { ctx.pageTextOnDemand?.invoke().orEmpty() }
    }.also { ctx.readPageText = it }
    if (text.isBlank()) {
      return ToolResult(
        "No text could be read from the photo. Read the picture itself.",
        ok = false,
        chip = "no page text",
      )
    }
    val lines = text.lines()
    val from = call.arg("from_line").toDoubleOrNull()?.toInt()?.coerceAtLeast(1) ?: 1
    val to = call.arg("to_line").toDoubleOrNull()?.toInt()?.coerceAtMost(lines.size) ?: lines.size
    val part = lines.filter { l ->
      val n = Regex("""\[Line (\d+)]""").find(l)?.groupValues?.get(1)?.toIntOrNull() ?: return@filter true
      n in from..to
    }.joinToString("\n")
    return ToolResult(part.take(3000).ifBlank { "Those lines are empty." }, ok = part.isNotBlank(), chip = "lines $from–$to")
  }
}

class ReadDocumentTool : JonakiTool {
  override val spec = ToolSpec(
    "read_document",
    "Search inside the document the student attached (PDF, Word, PowerPoint, Excel) and return the parts that " +
      "match. Use it instead of guessing what the document says.",
    listOf(p("query", "Words to find in the document")),
  )

  override fun available(ctx: TurnContext) = ctx.documents.isNotEmpty()

  override suspend fun run(call: ToolCall, ctx: TurnContext): ToolResult {
    val words = call.arg("query").lowercase().split(Regex("\\s+")).filter { it.length > 1 }
    val out = ctx.documents.entries.joinToString("\n\n") { (name, text) ->
      // Paragraph windows ranked by how many query words they contain (structure, not subject words).
      val paras = text.split(Regex("\\n\\s*\\n")).filter { it.isNotBlank() }
      val best = paras.sortedByDescending { para -> words.count { para.lowercase().contains(it) } }.take(4)
      "From $name:\n" + best.joinToString("\n…\n") { it.trim().take(600) }
    }
    return ToolResult(out.take(3000), ok = out.isNotBlank(), chip = "document")
  }
}

class TodoTool : JonakiTool {
  override val bookkeeping get() = true
  override val spec = ToolSpec(
    "todo_write",
    "For a request with several parts (e.g. 'answer all four questions on this page'), write your plan as a short " +
      "checklist and update it as you finish each part. List only the parts the user asked for, not everything " +
      "else on the page. Not needed for a simple question.",
    listOf(
      p(
        "items",
        "The whole checklist, one item per line. Start an item you have NOT finished with [ ] and one you " +
          "have finished with [x]. At the start everything is [ ]; call again with the finished ones marked [x].",
      ),
    ),
  )

  override suspend fun run(call: ToolCall, ctx: TurnContext): ToolResult {
    // The model sends this two ways: one item per line, or a JSON array of the items (it was asked
    // for lines, but a small model routinely answers an "array of strings" parameter with JSON).
    // Splitting only on newlines turned the second shape into ONE item holding the whole array —
    // the checklist then showed a single line of bracketed text and "0 of 1".
    val items = call.args["items"]
    val raw: List<String> = when (items) {
      is List<*> -> items.map { it.toString() }
      else -> call.arg("items").let { text ->
        val trimmed = text.trim()
        // Only real JSON arrays: a checklist line legitimately begins with "[x]", and org.json is
        // lenient enough to parse "[x] (ক)" as an array containing "x" — which collapsed the whole
        // plan back into one item. A JSON array of strings starts with a quote.
        if (trimmed.startsWith("[\"") || trimmed.startsWith("['")) {
          runCatching {
            val arr = org.json.JSONArray(trimmed)
            (0 until arr.length()).map { arr.getString(it) }
          }.getOrElse { text.lines() }
        } else text.lines()
      }
    }
    ctx.todos = raw.mapNotNull { l ->
      val t = l.trim().removePrefix("-").trim()
      if (t.isBlank()) null else Todo(t.removePrefix("[x]").removePrefix("[X]").removePrefix("[ ]").trim(), t.startsWith("[x]", true))
    }.take(8)
    return ToolResult("Checklist saved (${ctx.todos.count { it.done }}/${ctx.todos.size} done). Continue.", ok = true, chip = "${ctx.todos.size} steps")
  }
}

class MemoryTool : JonakiTool {
  override val bookkeeping get() = true
  override val spec = ToolSpec(
    "memory_update",
    "Remember one lasting fact about the student for future chats (their class, exam target, preferred language, " +
      "a weak subject). Only facts the student told you; never anything private like phone numbers.",
    listOf(p("fact", "One short sentence")),
  )

  override suspend fun run(call: ToolCall, ctx: TurnContext): ToolResult {
    val fact = call.arg("fact").take(160)
    if (fact.isBlank() || Regex("""\d{6,}|@""").containsMatchIn(fact)) return ToolResult("Not saved.", ok = false)
    ctx.remembered += fact
    return ToolResult("Saved.", ok = true, chip = fact.take(40))
  }
}

internal fun today(): String = java.text.SimpleDateFormat("d MMMM yyyy", java.util.Locale.ENGLISH).format(java.util.Date())

object CoreTools {
  fun all(app: Context): List<JonakiTool> = listOf(
    StudySearchTool(app), WebSearchTool(app), JinaSearchTool(), WebFetchTool(app), CalculateTool(app), RunCodeTool(app),
    ReadPageTool(), ReadDocumentTool(), TodoTool(), MemoryTool(),
  )
}
