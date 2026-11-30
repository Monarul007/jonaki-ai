package com.offlinegemma.app.harness

import com.offlinegemma.app.Source

/**
 * A tool the AI can call. Like Claude Code's tools: a name, a description the model reads, a parameter
 * schema, an availability check (offline, no photo attached, …), and [run], which never throws —
 * every failure comes back as a short result the model can read and react to ("offline", "no results").
 */
interface JonakiTool {
  val spec: ToolSpec
  val name: String get() = spec.name
  fun available(ctx: TurnContext): Boolean = true
  /**
   * Bookkeeping (the checklist, memory) rather than work: a step that only calls these does not use
   * up the turn's step budget. On the device three checklist updates once took half of six steps.
   */
  val bookkeeping: Boolean get() = false
  suspend fun run(call: ToolCall, ctx: TurnContext): ToolResult
}

/**
 * What a tool returns. [text] goes to the model (already numbered when it carries sources);
 * [chip] is the short line shown on the answer's tool chip.
 */
data class ToolResult(val text: String, val ok: Boolean, val chip: String = "")

/**
 * The web sources of one turn, numbered ONCE across every tool call in the turn. The number written
 * into a result is the source's position here, which is exactly what citations link to — so [3] in the
 * answer always opens the page the model read as [3] (the old path restarted at [1] per search).
 */
class SourceBook {
  private val list = mutableListOf<Source>()
  val all: List<Source> get() = list.toList()

  /** Adds [s] (or finds it if this URL is already numbered) and returns its number. */
  fun number(s: Source): Int {
    val i = list.indexOfFirst { it.url == s.url }
    if (i >= 0) return i + 1
    list += s
    return list.size
  }

  fun exists(n: Int) = n in 1..list.size
}

/** One item of the AI's own task list ([TodoTool]). */
data class Todo(val text: String, val done: Boolean)

/** Everything the tools and hooks of one turn share. */
class TurnContext(
  val question: String,
  val bengali: Boolean,
  val online: Boolean,
  val webAllowed: Boolean,
  /** OCR text of the attached photo, as "[Line N] …" lines, or "" when there is no photo. */
  val pageText: String,
  /**
   * Reads the attached photo's text if the model asks for it and the app has not read it yet.
   * The model's vision works at a capped resolution (~2500 patches), so dense option grids can be
   * missed where a heading is read fine — this is the escape hatch for exactly those cases, and it
   * costs nothing when the model never asks. A null result means "no text could be read".
   */
  val pageTextOnDemand: (suspend () -> String)? = null,
  /** What read_page has produced so far this turn, so a second call does not read the page again. */
  var readPageText: String = "",
  /** Full extracted text of attached documents, by name. */
  val documents: Map<String, String>,
  val sources: SourceBook = SourceBook(),
) {
  /** Queries already searched this turn (lower-cased), for the duplicate guard. */
  val searched = mutableSetOf<String>()
  var todos: List<Todo> = emptyList()
  /** Facts the AI asked to remember about the student this turn ([MemoryTool]). */
  val remembered = mutableListOf<String>()
  /** Study-file answer keys seen this turn ("উত্তর: …"), for the Stop hook. */
  val answerKeys = mutableListOf<String>()
}

class ToolRegistry(private val tools: List<JonakiTool>) {
  fun available(ctx: TurnContext) = tools.filter { it.available(ctx) }
  fun find(name: String) = tools.firstOrNull { it.name == name }
}
