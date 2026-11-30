package com.offlinegemma.app

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The web fallback order (DuckDuckGo → Jina; page → Jina Reader) and Jina's answer parsing. */
class WebFallbackTest {

  private fun found(n: Int) = Tutor.SearchResult("r", List(n) { Source("t$it", "https://x/$it") })

  @Test
  fun duckDuckGoWithResultsIsUsedAndJinaIsNotCalled() = runBlocking {
    var jinaCalls = 0
    val r = WebChain.first(
      listOf<Pair<String, suspend () -> Tutor.SearchResult?>>("ddg" to { found(3) }, "jina" to { jinaCalls++; found(1) }),
      good = { it.sources.isNotEmpty() },
    )
    assertEquals(3, r.sources.size)
    assertEquals(0, jinaCalls)
  }

  @Test
  fun emptyOrFailedDuckDuckGoFallsBackToJina() = runBlocking {
    val empty = WebChain.first(
      listOf<Pair<String, suspend () -> Tutor.SearchResult?>>("ddg" to { found(0) }, "jina" to { found(2) }),
      good = { it.sources.isNotEmpty() },
    )
    assertEquals(2, empty.sources.size)
    val failed = WebChain.first(
      listOf<Pair<String, suspend () -> Tutor.SearchResult?>>("ddg" to { throw java.io.IOException("timeout") }, "jina" to { found(2) }),
      good = { it.sources.isNotEmpty() },
    )
    assertEquals(2, failed.sources.size)
  }

  @Test
  fun noKeyMeansDuckDuckGosOwnNoResultsAnswerIsKept() = runBlocking {
    // Jina search returns null without a key; the caller still gets "No results", not an exception.
    val r = WebChain.first(
      listOf<Pair<String, suspend () -> Tutor.SearchResult?>>("ddg" to { Tutor.SearchResult("No results for 'q'.", emptyList()) }, "jina" to { null }),
      good = { it.sources.isNotEmpty() },
    )
    assertEquals("No results for 'q'.", r.text)
  }

  @Test
  fun whenEverythingFailsTheFirstErrorIsReported() {
    val e = runCatching {
      runBlocking {
        WebChain.first(
          listOf<Pair<String, suspend () -> Tools.Page?>>(
            "direct" to { throw java.io.IOException("the site answered HTTP 403") },
            "jina" to { throw java.io.IOException("Jina answered HTTP 429") },
          ),
          good = { it.ok },
        )
      }
    }.exceptionOrNull()
    assertEquals("the site answered HTTP 403", e?.message)
  }

  @Test
  fun anEmptyJavaScriptPageIsReadThroughJina() = runBlocking {
    val p = WebChain.first(
      listOf<Pair<String, suspend () -> Tools.Page?>>(
        "direct" to { Tools.Page("x", "The page came back almost empty.", ok = false) },
        "jina" to { Tools.Page("x", "Real text ".repeat(20), via = "Jina Reader") },
      ),
      good = { it.ok },
    )
    assertEquals("Jina Reader", p.via)
  }

  @Test
  fun anErrorShellWithASuccessCodeIsNotAReadPage() {
    // Quora's real answer to an app, as the emulator logged it.
    val title = "What is the proper definition of inflation? - Quora"
    val shell = "$title\n$title\nSomething went wrong. Wait a moment and try again.\nTry again"
    assertTrue(!Tools.substantial(title, shell))
    val real = "$title\n" + "Inflation is a general rise in prices across an economy over time, which lowers what money can buy. ".repeat(2)
    assertTrue(Tools.substantial(title, real))
  }

  @Test
  fun parsesJinaSearch() {
    val json = """{"code":200,"data":[
      {"title":"Louis Kahn","url":"https://en.wikipedia.org/wiki/Louis_Kahn","description":"American  architect\n of the parliament","content":"Kahn designed it."},
      {"title":"","url":"https://no-title.example"},
      {"title":"Bad link","url":"javascript:void(0)"},
      {"title":"Second","url":"https://b.example","description":"b"}]}"""
    val hits = Jina.parseSearch(json, 5)
    assertEquals(listOf("Louis Kahn", "Second"), hits.map { it.title })
    assertEquals("American architect of the parliament", hits[0].snippet)
    assertEquals("Kahn designed it.", hits[0].content)
    assertTrue(Jina.parseSearch("""{"code":401,"data":null}""", 5).isEmpty())
    assertTrue(Jina.parseSearch("not json", 5).isEmpty())
  }

  @Test
  fun parsesJinaReader() {
    val r = Jina.parseRead("""{"code":200,"data":{"title":"Louis Kahn","url":"https://u","content":"Line one\nLine two"}}""")
    assertEquals("Louis Kahn", r?.title)
    assertEquals("Line one\nLine two", r?.text)
    assertNull(Jina.parseRead("""{"code":200,"data":{"title":"x","content":""}}"""))
  }

  @Test
  fun markdownBecomesPlainLines() {
    val md = "| Louis Kahn |\n| --- |\n[![Image 1](https://img)](https://file) Kahn in 1969\n\nHe designed the [National Assembly](https://w/na) in Dhaka."
    assertEquals(
      listOf("| Louis Kahn |", "Kahn in 1969", "He designed the National Assembly in Dhaka."),
      Jina.plainLines(md),
    )
  }
}
