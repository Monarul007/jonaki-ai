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

  @Test fun ordinaryTextIsNotALoop() {
    val text = "আয়োডিন তাপ পেলে গলে না, সরাসরি বাষ্পে পরিণত হয়। ".repeat(1) +
      "এটাকে ঊর্ধ্বপাতন বলে। NH₃ এর আণবিক ভর 17, HCl এর 36.5, তাই NH₃ দ্রুত ছড়ায়। " +
      "01001110 01101111 01110100 01110011 01110101 01101110 01111001 01100001 মানে Notsunya।"
    assertNull(LoopGuard.loopStart(text))
    assertNull(LoopGuard.loopStart("short"))
  }
}
