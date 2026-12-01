package com.offlinegemma.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Question picking on the phone's real readings of the 18-photo test set (2026-12-01). */
class PageFocusTest {
  private val mcqBn = """
    [Line 1] 8৭তম বিসিএস প্রিলিমিনারি — বহুনির্বাচনি প্রশ্ন
    [Line 2] ১. কোন মুসলিম চিন্তাবিদ প্রথম দ্বিজাতি তত্ত্বের স্পষ্ট ধারণা দেন?
    [Line 3] (ক) আল্লামা ইকবাল (খ) স্যার সৈয়দ আহমদ খান
    [Line 4] (গ) মুহাম্মদ আলী জিন্নাহ (ঘ) মাওলানা আকরম খাঁ
    [Line 5] ২. পাকিস্তান সরকার কত সালে বাংলাকে অন্যতম রাষ্ট্রভাষা হিসেবে স্বীকৃতি দেয়?
    [Line 6] (ক) ১৯৫২ (খ) ১৯৫৪
    [Line 7] (গ) ১৯৫৬ (ঘ) ১৯৬৯
    [Line 8] ৩. বাংলাদেশে এ পর্যন্ত কতবার জরুরি অবস্থা ঘোষণা করা হয়েছে?
    [Line 9] (ক) ৫ (খ) ৩
    [Line 10] (গ) ৪ (ঘ) ৭
    [Line 11] 8, কোন গ্যাসটি গ্রিনহাউস প্রভাবের জন্য দায়ী?
    [Line 12] (ক) হাইড্রোজেন (খ) নাইট্রোজেন
    [Line 13] (গ) অক্সিজেন (ঘ) মিথেন
  """.trimIndent()

  @Test fun theAskedNumberWinsOverAWrongPickAndKeepsItsOptions() {
    // Asked "৩ নং", the model named question 1's options.
    val f = PageRead.focus("[Line 3] (ক) আল্লামা ইকবাল (খ) স্যার সৈয়দ আহমদ খান\nCALC: NO", mcqBn, "৩ নং প্রশ্নের উত্তর দাও")
    assertEquals(listOf(8, 9, 10), PageRead.lines(f).keys.toList())
  }

  @Test fun aMisread8IsTheBengali4() {
    val f = PageRead.focus("", mcqBn, "৪ নং প্রশ্নের উত্তর দাও")
    assertEquals(listOf(11, 12, 13), PageRead.lines(f).keys.toList())
  }

  @Test fun theModelsPickIsWidenedToTheWholeQuestion() {
    val f = PageRead.focus("[Line 5] ২. পাকিস্তান সরকার…", mcqBn, "এই প্রশ্নটার উত্তর দাও")
    assertEquals(listOf(5, 6, 7), PageRead.lines(f).keys.toList())
  }

  /** The second run: the model copied the stems without their tags, and an option line came out as "(9) 8 () 4". */
  @Test fun untaggedPicksAndMisreadOptionsStillKeepTheOptions() {
    val page = mcqBn.replace("[Line 9] (ক) ৫ (খ) ৩\n", "").replace("[Line 10] (গ) ৪ (ঘ) ৭", "[Line 10] (9) 8 () 4")
    val f = PageRead.focus(
      "১. কোন মুসলিম চিন্তাবিদ প্রথম দ্বিজাতি তত্ত্বের স্পষ্ট ধারণা দেন?\n৩. বাংলাদেশে এ পর্যন্ত কতবার জরুরি অবস্থা ঘোষণা করা হয়েছে?",
      page, "এই দুটো প্রশ্নের উত্তর দাও",
    )
    assertEquals(listOf(2, 3, 4, 8, 10), PageRead.lines(f).keys.toList())
  }

  @Test fun aWordOnlyTheCopyHasIsDropped() {
    assertEquals("১. ৯৮০০ টাকা ভাগ করা হলো।", PageRead.merge("১. ৯৮০০ টাকা ভাগ করা হলো।", "১. ৯৮০০ টাকা paginate ভাগ করা হলো।"))
  }

  @Test fun allMeansTheWholePage() {
    assertEquals("", PageRead.focus("ALL\nCALC: NO", mcqBn, "সবগুলো প্রশ্নের উত্তর দাও"))
    assertEquals("", PageRead.focus("LINES: ALL", mcqBn, "answer all the questions"))
  }

  @Test fun aNumberOnTwoSectionsKeepsTheModelsOne() {
    val page = """
      [Line 1] সৃজনশীল প্রশ্ন
      [Line 2] ১.
      [Line 3] (ক) ব্যাপন কাকে বলে?
      [Line 4] (খ) নিঃসরণ কী?
      [Line 21] সংক্ষিপ্ত-উত্তর প্রশ্ন
      [Line 22] ১. আয়োডিনকে তরল অবস্থায় পাওয়া যায় না কেন? ব্যাখ্যা করো।
      [Line 23] ২. NH3 এর ব্যাপনের হার HCI থেকে বেশি কেন? ব্যাখ্যা করো।
      [Line 24] ©. 'পানির স্কুটনাংক 100” 0 ” বলতে কী বোঝায়? ব্যাখ্যা করো।
    """.trimIndent()
    val f = PageRead.focus("[Line 22]\n[Line 23]\n[Line 24]", page, "সংক্ষিপ্ত প্রশ্নের ১, ২ ও ৩ নং প্রশ্নের উত্তর দাও")
    assertEquals(listOf(22, 23, 24), PageRead.lines(f).keys.toList())
  }

  @Test fun aLetteredPartStopsAtTheNextPart() {
    val page = "[Line 1] ১.\n[Line 2] (ক) প্রশ্ন এক?\n[Line 3] (খ) প্রশ্ন দুই, যা\n[Line 4] দুই লাইনে চলে গেছে?\n[Line 5] (গ) প্রশ্ন তিন?"
    assertEquals(listOf(3, 4), PageRead.lines(PageRead.focus("", page, "answer only question (খ)")).keys.toList())
  }

  @Test fun anOptionsLineIsNotJunk() {
    assertFalse(PageRead.noise("(ক) ৫ (খ) ৩"))
    assertFalse(PageRead.noise("(গ) ৪ (ঘ) ৭"))
    assertTrue(PageRead.noise("আজ না পে +।। আদ ৬ ৬০ ৬ ৬ ৬ ৬ ৬ ৬ _ে েুে দ্"))
  }

  @Test fun theReadersCleanNumbersBeatTheCopys() {
    val reader = "২. পিতা ও পুত্রের বয়সের গড় ৩০ বছর ৬ বছর পর তাদের বয়সের অনুপাত হবে ৫:১। পুত্রের বর্তমান"
    val copy = "২. পিতা ও পুত্রের বয়স গড় ৬০ বছর। ও পুত্রর তদের বয়স গড় ১৫। পুত্রের বর্তমান"
    val merged = PageRead.merge(reader, copy)
    assertTrue(merged, merged.contains("৩০") && merged.contains("৬ বছর") && merged.contains("৫:১"))
    assertEquals("১. ৯৮০০ টাকা ২:৩:৪:৫ অনুপাতে", PageRead.merge("১. ৯৮০০ টাকা ২:৩:৪:৫ অনুপাতে", "১. ৪৮০০ টাকা ২:৩:৪:৬ অনুপাতে"))
  }

  @Test fun handwritingReadAsPrintIsRecognised() {
    val essay = """
      [Line 1] রায় এয, LS A /০১/ 200%
      [Line 2] CUT হুল aT _লীলাতুমি ং স্পাত্রতিক
      [Line 3] পরিরেশ , জনট্লোষ্টী . তাষা : ধর্ম, সাশাজিকি_ আগর
      [Line 4] আচরণ , পোন্ণাক-পরিচ্ছদ শু জীবনযাশ্রা স্রলালী =
      [Line 5] 'সব hat এই টবচিশের সুস্পষ্ট ara sits
      [Line 6] মে 1 Cyst AO গণি, , উত্তাল সমুদ্র ১ নদীলাতুক
      [Line 7] বিণ Tae, অসত্য নদ নদী oer অরপ্যানী,
      [Line 8] [Saat মর্প্রান্তর প্রতৃতি ageater অপরুপ টৈচিশ্যে
    """.trimIndent()
    assertTrue(PageRead.looksHandwritten(essay))
    val printed = """
      [Line 3] (ii) 235U + In 3 s6Ba + 36Kr + 'n + শক্তি
      [Line 4] (ii) Zn + CuCl,→ > ZnCl, + Cu + শক্তি
      [Line 22] ১. আয়োডিনকে তরল অবস্থায় পাওয়া যায় না কেন? ব্যাখ্যা করো।
      [Line 23] ২. NH3 এর ব্যাপনের হার HCI থেকে বেশি কেন? ব্যাখ্যা করো।
    """.trimIndent()
    assertFalse(PageRead.looksHandwritten(printed))
  }
}
