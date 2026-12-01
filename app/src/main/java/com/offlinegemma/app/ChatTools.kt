package com.offlinegemma.app

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf

/**
 * What one chat may use to answer: any mix can be on at once. Chosen from the "+" sheet beside the
 * message box, and remembered for that chat only.
 */
data class ChatTools(
  /** Search the web and read pages (the only thing that uses the internet). */
  val web: Boolean,
  /** Search the study files on the phone (answer keys, textbooks). */
  val study: Boolean,
  /** Agent mode: the model may call tools by itself while it answers. */
  val agent: Boolean,
  /** Think before answering questions with numbers in them. */
  val think: Boolean,
)

/**
 * Each chat's [ChatTools], kept apart from the chat files so saved chats keep their format. A chat
 * the student never changed has no entry and follows the defaults in Settings, which stay live.
 */
class ChatToolStore(context: Context, private val prefs: Prefs) {
  private val sp = context.getSharedPreferences("chat_tools", Context.MODE_PRIVATE)

  /** Bumped on every change, so a screen reading [get] redraws. */
  private val version = mutableIntStateOf(0)

  fun defaults() = ChatTools(prefs.webSearch, prefs.studyFiles, prefs.agent, prefs.thinking)

  fun get(chatId: String): ChatTools {
    version.intValue
    val saved = sp.getString(chatId, null) ?: return defaults()
    fun flag(c: Char, def: Boolean) = saved.indexOf(c).let { i -> if (i < 0 || i + 1 >= saved.length) def else saved[i + 1] == '1' }
    val d = defaults()
    return ChatTools(flag('w', d.web), flag('s', d.study), flag('a', d.agent), flag('t', d.think))
  }

  fun set(chatId: String, tools: ChatTools) {
    fun b(v: Boolean) = if (v) '1' else '0'
    sp.edit().putString(chatId, "w${b(tools.web)}s${b(tools.study)}a${b(tools.agent)}t${b(tools.think)}").apply()
    version.intValue++
  }

  fun remove(chatId: String) {
    sp.edit().remove(chatId).apply()
    version.intValue++
  }

  fun clear() {
    sp.edit().clear().apply()
    version.intValue++
  }
}
