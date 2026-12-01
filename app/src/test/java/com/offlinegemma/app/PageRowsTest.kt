package com.offlinegemma.app

import org.junit.Assert.assertEquals
import org.junit.Test

/** Two-column option grids and the question's own numbers, from the phone's readings (2026-12-01). */
class PageRowsTest {
  private fun p(text: String, left: Int, top: Int, right: Int) = PageRows.Piece(text, left, top, right, top + 40)

  @Test fun theRightColumnGoesBackBesideItsRow() {
    // bn_exam: the left column first, the right column as scraps after the last question.
    val read = listOf(
      p("২. 235U এর নিউট্রন সংখ্যা কত?", 100, 1400, 620),
      p("ক) ৯২", 100, 1470, 230),
      p("গ)২৩৫", 100, 1545, 250),
      p("৩. লোহার বস্তুতে মরিচা পড়া কোন ধরনের পরিবর্তন?", 100, 1640, 950),
      p("ক) ভৌত", 100, 1710, 240),
      p("(খ", 1130, 1470, 1170),
      p("(ঘ", 1130, 1545, 1170),
      p("১৪৩", 1185, 1470, 1270),
      p("৩২৭", 1185, 1545, 1270),
      p("রাসায়নিক", 1185, 1710, 1360),
    )
    assertEquals(
      listOf(
        "২. 235U এর নিউট্রন সংখ্যা কত?",
        "ক) ৯২ (খ) ১৪৩",
        "গ)২৩৫ (ঘ) ৩২৭",
        "৩. লোহার বস্তুতে মরিচা পড়া কোন ধরনের পরিবর্তন?",
        "ক) ভৌত রাসায়নিক",
      ),
      PageRows.rows(read).map { it.text },
    )
  }

  @Test fun aSecondColumnOfProseIsNotWoven() {
    val read = listOf(
      p("The first column of an article runs down the page in long lines", 100, 100, 900),
      p("and keeps going for a while before it ends at the bottom here.", 100, 150, 900),
      p("The second column starts back at the top with its own long lines", 1000, 100, 1800),
    )
    assertEquals(read.map { it.text }, PageRows.rows(read).map { it.text })
  }

  @Test fun linesInReadingOrderAreLeftAlone() {
    val read = listOf(p("(ক) আল্লামা ইকবাল (খ) স্যার সৈয়দ আহমদ খান", 100, 100, 1200), p("(গ) মুহাম্মদ আলী জিন্নাহ", 100, 160, 700))
    assertEquals(read.map { it.text }, PageRows.rows(read).map { it.text })
  }

  @Test fun theQuestionsTemperatureIsPutBack() {
    val q = "৩. 'পানির স্কুটনাংক 100°C বলতে কী বোঝায়? ব্যাখ্যা করো।"
    val a = "৩. 'পানির স্ফুটনাংক 10°C বলতে কী বোঝায়?\n'পানির স্ফুটনাঙ্ক 10°C বলতে বোঝায় পানি ফুটতে শুরু করে।"
    assertEquals(a.replace("10°C", "100°C"), PageRead.keepNumbers(a, q))
    assertEquals("স্ফুটনাঙ্ক ১০০°C", PageRead.keepNumbers("স্ফুটনাঙ্ক ১০°C", q))
    // The full page read the sign as "100° 0 C", and the answer wrote the degree in math.
    val garbled = "৩. 'পানির স্কুটনাংক 100° 0 C বলতে কী বোঝায়? ব্যাখ্যা করো।"
    assertEquals(
      "পানির স্ফুটনাঙ্ক \$100^\\circ\\text{C}\$ (সাধারণ চাপে)",
      PageRead.keepNumbers("পানির স্ফুটনাঙ্ক \$10^\\circ\\text{C}\$ (সাধারণ চাপে)", garbled),
    )
  }

  @Test fun otherNumbersAreKept() {
    val q = "পানির স্ফুটনাংক 100°C বলতে কী বোঝায়?"
    // A different value, a value the question also has, a number without a sign.
    val a = "বরফ গলে 0°C তাপমাত্রায়, পানি ফোটে 100°C এ, আর 10 মিনিট লাগে। চাপ কমলে 90°C এও ফুটতে পারে।"
    assertEquals(a, PageRead.keepNumbers(a, q))
    assertEquals("সুদ 15%", PageRead.keepNumbers("সুদ 15%", "মুনাফার হার 10% হলে…"))
  }
}
