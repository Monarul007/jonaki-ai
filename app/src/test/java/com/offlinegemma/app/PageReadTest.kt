package com.offlinegemma.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageReadTest {
  /** The text reader's real output for the NCTB chemistry page photographed on the phone. */
  private val page = """
    [Line 1] সৃজনশীল প্রশ্ন
    [Line 3] (ক) ব্যাপন কাকে বলে?
    [Line 13] (ক) নিঃসরণ কাকে বলে?
    [Line 21] সংক্ষিপ্ত-উত্তর প্রশ্ন
    [Line 22] ১. আয়োডিনকে তরল অবস্থায় পাওয়া যায় না কেন? ব্যাখ্যা করো।
    [Line 23] ২. NH3 এর ব্যাপনের হার HCI থেকে বেশি কেন? ব্যাখ্যা করো।
    [Line 24] ৩. 'পানির স্কুটনাংক 100” 0 ” বলতে কী বোঝায়? ব্যাখ্যা করো।
  """.trimIndent()

  @Test fun theNamedLinesComeFromThePageNotFromTheReply() {
    // The model "copied" line 22 with a word changed and added a question of its own (no tag).
    val reply = "[Line 22] ১. আয়োডিন তরল নয় কেন?\n[Line 23] ২. NH3 …\n৪. সুশাসনের পূর্বশর্ত কী?\n[Line 24] ৩."
    val kept = PageRead.keepRealLines(reply, page)
    assertEquals(
      "[Line 22] ১. আয়োডিনকে তরল অবস্থায় পাওয়া যায় না কেন? ব্যাখ্যা করো।\n" +
        "[Line 23] ২. NH3 এর ব্যাপনের হার HCI থেকে বেশি কেন? ব্যাখ্যা করো।\n" +
        "[Line 24] ৩. 'পানির স্কুটনাংক 100” 0 ” বলতে কী বোঝায়? ব্যাখ্যা করো।",
      kept,
    )
    assertFalse(kept.contains("সুশাসন"))
  }

  @Test fun aTagForALineThatDoesNotExistIsDropped() {
    assertEquals("[Line 3] (ক) ব্যাপন কাকে বলে?", PageRead.keepRealLines("[Line 3] x\n[Line 99] y", page))
  }

  @Test fun anUntaggedReplyKeepsOnlyLinesReallyOnThePage() {
    val kept = PageRead.keepRealLines("(ক) নিঃসরণ কাকে বলে?\nএকটি বানানো প্রশ্ন যা পাতায় নেই?", page)
    assertEquals("[Line 13] (ক) নিঃসরণ কাকে বলে?", kept)
  }

  @Test fun nothingUsableGivesNothing() {
    assertEquals("", PageRead.keepRealLines("I cannot tell.", page))
    assertEquals("", PageRead.keepRealLines("[Line 3] x", "no tags here"))
  }

  @Test fun plainDropsTheTags() {
    assertEquals("সৃজনশীল প্রশ্ন\n(ক) ব্যাপন কাকে বলে?", PageRead.plain("[Line 1] সৃজনশীল প্রশ্ন\n\n[Line 3] (ক) ব্যাপন কাকে বলে?"))
  }

  @Test fun theShortQuestionsAreSearchedOneByOneWithoutTheirNumbers() {
    val lines = PageRead.plain(PageRead.keepRealLines("[Line 21]\n[Line 22]\n[Line 23]\n[Line 24]", page))
    val qs = PageRead.questions(lines)
    assertEquals(3, qs.size) // the heading "সংক্ষিপ্ত-উত্তর প্রশ্ন" is not a question
    assertEquals("আয়োডিনকে তরল অবস্থায় পাওয়া যায় না কেন? ব্যাখ্যা করো।", PageRead.searchQuery(qs[0]))
    assertEquals("NH3 এর ব্যাপনের হার HCI থেকে বেশি কেন? ব্যাখ্যা করো।", PageRead.searchQuery(qs[1]))
    // "৩." misread as "©." is still taken for the item number.
    assertTrue(PageRead.searchQuery(qs[2]).startsWith("'পানির"))
  }

  @Test fun aQuestionThatRunsOverTwoLinesStaysOneQuestion() {
    val qs = PageRead.questions("(খ) ‘গ্যাস সিলিন্ডারের মুখ খুললে ব্যাপন ও\nনিঃসরণ উভয়ই ঘটে’-ব্যাখ্যা করো।\n(গ) কোনটি আগে বাষ্পীভূত\nহবে?")
    assertEquals(2, qs.size)
    assertEquals("(খ) ‘গ্যাস সিলিন্ডারের মুখ খুললে ব্যাপন ও নিঃসরণ উভয়ই ঘটে’-ব্যাখ্যা করো।", qs[0])
  }

  @Test fun theFocusStepsCalcLabelIsRead() {
    assertTrue(PageRead.saysCalc("[Line 2] 01001110\nCALC: YES"))
    assertTrue(PageRead.saysCalc("**CALC:** yes"))
    assertFalse(PageRead.saysCalc("[Line 22] ...\nCALC: NO"))
    assertFalse(PageRead.saysCalc("[Line 22] ..."))
  }

  @Test fun aLineMadeOutOfAPictureIsDropped() {
    val shot = "[Line 1] আজ না পে +।। আদ ৬ ৬০ ৬ ৬ ৬ ৬ ৬ ৬ _ে েুে দ্\n" +
      "[Line 2] 01001110 01101111 01110100 01110011 01110101\n[Line 3] 01101110 01111001 01100001"
    assertEquals("[Line 2] 01001110 01101111 01110100 01110011 01110101\n[Line 3] 01101110 01111001 01100001", PageRead.dropNoise(shot))
    // Real lines stay, short words, misread numbers and all.
    assertEquals(page, PageRead.dropNoise(page))
  }

  @Test fun aNumberBrokenByStrayMarksIsSeenAsGarbled() {
    assertTrue(PageRead.garbled("[Line 24] ৩. 'পানির স্কুটনাংক 100” 0 ” বলতে কী বোঝায়?"))
    assertTrue(PageRead.garbled("©. 'পানির স্কুটনাংক 100° 0” বলতে কী বোঝায়?"))
    assertFalse(PageRead.garbled("[Line 22] ১. আয়োডিনকে তরল অবস্থায় পাওয়া যায় না কেন? ব্যাখ্যা করো।"))
    assertFalse(PageRead.garbled("(খ) ‘গ্যাস সিলিন্ডারের মুখ খুললে’ 100°C"))
  }

  /**
   * The real case from the phone: the text reader's lines and the model's blind copy of the close-up.
   * Bengali words keep the reader's spelling, marks and numbers take the copy's.
   */
  @Test fun theTwoReadersAreMergedWordByWord() {
    // Raw strings; § stands for the dollar sign the model writes around LaTeX.
    val focus = """[Line 2] ১. আয়োডিনকে তরল অবস্থায় পাওয়া যায় না কেন? ব্যাখ্যা করো ।
[Line 3] ২. NH, এর ব্যাপনের হার HCl থেকে বেশি কেন? ব্যাখ্যা করো |
[Line 4] ©. 'পানির স্কুটনাংক 100° 0” বলতে কী বোঝায়? ব্যাখ্যা করো।"""
    val copy = """১. আয়োডিনকে সরল অবস্থায় পাওয়া যায় না কেন? ব্যাখ্যা করো।
২. §\text{NH}_3§ এর বাষ্পনের হার §\text{HCl}§ থেকে বেশি কেন? ব্যাখ্যা করো।
৩. "পানির ফুটনাঙ্ক §100^\circ\text{C}§" বলতে কী বোঝায়? ব্যাখ্যা করো।""".replace('§', '$')
    val lines = PageRead.plain(PageRead.proofread(focus, copy)).lines()
    assertEquals("১. আয়োডিনকে তরল অবস্থায় পাওয়া যায় না কেন? ব্যাখ্যা করো", lines[0]) // তরল, not সরল
    assertEquals("২. NH₃ এর ব্যাপনের হার HCl থেকে বেশি কেন? ব্যাখ্যা করো", lines[1]) // ব্যাপনের, NH₃
    assertEquals("৩. 'পানির স্কুটনাংক 100°C বলতে কী বোঝায়? ব্যাখ্যা করো।", lines[2]) // ৩. and 100°C
    assertFalse(PageRead.garbled(lines[2])) // so no second picture is needed for it
  }

  @Test fun aRewriteOrSomethingElseKeepsTheReadersLine() {
    val focus = "[Line 23] ২. NH, এর ব্যাপনের হার HCI থেকে বেশি কেন? ব্যাখ্যা করো"
    assertEquals(focus, PageRead.proofread(focus, "[Line 23] NH₃ হালকা, তাই এর ব্যাপনের হার বেশি।"))
    assertEquals(focus, PageRead.proofread(focus, "The picture shows a chemistry question."))
    assertEquals(focus, PageRead.proofread(focus, ""))
  }

  @Test fun latexBecomesPlainText() {
    val s = """§\text{NH}_3§ §100^\circ\text{C}§ §\text{H}_2\text{SO}_{4}§ 5\%""".replace('§', '$')
    assertEquals("NH₃ 100°C H₂SO₄ 5%", PageRead.plainMath(s))
  }

  @Test fun oneQuestionCanTakeAnAnswerKeyThreeCannot() {
    assertTrue(PageRead.singleQuestion("(ক) ব্যাপন কাকে বলে?"))
    assertTrue(PageRead.singleQuestion("সুশাসনের পূর্বশর্ত হচ্ছে–"))
    assertFalse(PageRead.singleQuestion(PageRead.plain(PageRead.keepRealLines("[Line 22]\n[Line 23]", page))))
    assertFalse(PageRead.singleQuestion(""))
  }
}
