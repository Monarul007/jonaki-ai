package com.offlinegemma.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LoopGuardTest {
  @Test fun aRunOfOnesIsALoop() {
    val good = "const binaryData = \"0100110001110100"
    val text = good + "1".repeat(400)
    assertEquals(good.length, LoopGuard.loopStart(text))
  }

  @Test fun aRepeatedPhraseIsALoop() {
    val good = "উত্তর: "
    val text = good + "আবার বলো। ".repeat(40)
    // The space before the loop matches the phrase's own last space, so it counts as part of it.
    assertEquals(good.length - 1, LoopGuard.loopStart(text))
  }

  /** The phone's screen: the same sum over and over, written two slightly different ways. */
  @Test fun aWobblingLoopIsCaught() {
    val good = "১ নং অঙ্ক: ৯৮০০ টাকা ২:৩:৪:৫ অনুপাতে ভাগ করলে মোট অংশ ১৪। সবচেয়ে বড় অংশ ৫/১৪, ছোট অংশ ২/১৪। "
    val a = "\\frac{১}{৫} × ৯৮০০ = "
    val b = "\\frac{১/৫} × ৯৮০০ = "
    val loop = (1..40).joinToString("") { if (it % 3 == 0) b else a }
    val start = LoopGuard.loopStart(good + loop)!!
    // Cut inside the loop's first stretch, never inside the real text.
    assertEquals(true, start >= good.length && start <= good.length + 120)
  }

  @Test fun ordinaryTextIsNotALoop() {
    val text = "আয়োডিন তাপ পেলে গলে না, সরাসরি বাষ্পে পরিণত হয়। ".repeat(1) +
      "এটাকে ঊর্ধ্বপাতন বলে। NH₃ এর আণবিক ভর 17, HCl এর 36.5, তাই NH₃ দ্রুত ছড়ায়। " +
      "01001110 01101111 01110100 01110011 01110101 01101110 01111001 01100001 মানে Notsunya।"
    assertNull(LoopGuard.loopStart(text))
    assertNull(LoopGuard.loopStart("short"))
    // A long real answer (the phone's chemistry answer, twice the window) is not a loop either.
    val answer = "আয়োডিন তরল অবস্থায় সহজে পাওয়া যায় না কারণ তাপে এটি সরাসরি বাষ্পে পরিণত হয় (ঊর্ধ্বপাতিত হয়)। " +
      "NH₃ এর আণবিক ভর 17 এবং HCl এর 36.5, তাই গ্রাহামের সূত্র অনুযায়ী NH₃ দ্রুত ব্যাপিত হয়। " +
      "পানির স্ফুটনাঙ্ক 100°C বলতে বোঝায়, এক বায়ুমণ্ডলীয় চাপে পানি 100°C তাপমাত্রায় ফুটতে শুরু করে এবং তরল থেকে বাষ্পে পরিণত হয়। " +
      "এই তাপমাত্রায় পানির বাষ্পচাপ বায়ুমণ্ডলের চাপের সমান হয়, তাই পানির ভেতর থেকে বুদবুদ উঠে আসে।"
    assertNull(LoopGuard.loopStart(answer))
    // Binary bytes are numbers, not a loop.
    assertNull(LoopGuard.loopStart((1..60).joinToString(" ") { Integer.toBinaryString(64 + it * 3).padStart(8, '0') }))
  }
}
