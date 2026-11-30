package com.offlinegemma.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Jina AI as the web fallback: s.jina.ai (search) and r.jina.ai (read a page as text).
 *
 * - Search needs the user's own key (Settings → Web search); without one it is skipped.
 * - The reader works without a key at a low rate limit; with the key it gets the user's quota.
 * - Only the search words or the page address go to Jina — nothing about the student.
 *
 * The key is set from [Prefs] and never stored in code or logs.
 */
object Jina {
  @Volatile var apiKey: String = ""
  val hasKey: Boolean get() = apiKey.isNotBlank()

  /** One search result; [content] is the page's text when the search was asked to read the pages. */
  data class Hit(val title: String, val url: String, val snippet: String, val content: String = "")
  data class Read(val title: String, val text: String)

  /** s.jina.ai's JSON answer → results with a real http(s) address and a title. */
  fun parseSearch(json: String, max: Int): List<Hit> = runCatching {
    val arr = JSONObject(json).optJSONArray("data") ?: return emptyList()
    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.mapNotNull { o ->
      val url = o.optString("url")
      val title = o.optString("title").trim()
      if (url.startsWith("http") && title.isNotEmpty()) {
        Hit(title, url, o.optString("description").replace(Regex("\\s+"), " ").trim().take(240), o.optString("content"))
      } else null
    }.take(max)
  }.getOrDefault(emptyList())

  /** r.jina.ai's JSON answer → title and markdown text, or null when it read nothing. */
  fun parseRead(json: String): Read? = runCatching {
    val d = JSONObject(json).optJSONObject("data") ?: return null
    val text = d.optString("content")
    if (text.isBlank()) null else Read(d.optString("title").ifBlank { d.optString("url") }, text)
  }.getOrNull()

  /**
   * Markdown → plain lines for [Tools.pickLines]: images dropped, links reduced to their words,
   * table rules and blank lines removed. (Every bracket is escaped: Android's regex engine is stricter.)
   */
  fun plainLines(md: String): List<String> = md.lines().map { line ->
    line.replace(Regex("""!\[[^\]]*\]\([^)]*\)"""), "")
      .replace(Regex("""\[([^\]]*)\]\([^)]*\)"""), "$1")
      .trim()
  }.filter { l -> l.isNotBlank() && l.trim('|', ' ', '-', ':').isNotBlank() }

  /**
   * Searches with the user's key. Throws when there is no key or the call fails.
   * [readPages] = true also returns each result page's text (Jina reads them), which is what the
   * agent's jina_search tool wants; the plain fallback only needs titles and snippets.
   */
  suspend fun search(query: String, max: Int, readPages: Boolean = false): List<Hit> {
    check(hasKey) { "no Jina key" }
    val body = get(
      "https://s.jina.ai/?q=" + URLEncoder.encode(query, "UTF-8"),
      extra = if (readPages) emptyMap() else mapOf("X-Respond-With" to "no-content"),
      timeoutMs = if (readPages) 40_000 else 20_000,
    )
    return parseSearch(body, max)
  }

  /** Reads [url] through Jina's reader (handles JavaScript pages and many blocked sites). */
  suspend fun read(url: String): Read? = parseRead(get("https://r.jina.ai/$url", timeoutMs = 25_000))

  private suspend fun get(url: String, extra: Map<String, String> = emptyMap(), timeoutMs: Int = 20_000): String =
    withContext(Dispatchers.IO) {
      val conn = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = timeoutMs
        readTimeout = timeoutMs
        setRequestProperty("Accept", "application/json")
        if (hasKey) setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
        extra.forEach { (k, v) -> setRequestProperty(k, v) }
      }
      try {
        val code = conn.responseCode
        if (code !in 200..299) throw java.io.IOException("Jina answered HTTP $code")
        conn.inputStream.use { it.readNBytes(2_000_000) }.toString(Charsets.UTF_8)
      } finally {
        conn.disconnect()
      }
    }
}
