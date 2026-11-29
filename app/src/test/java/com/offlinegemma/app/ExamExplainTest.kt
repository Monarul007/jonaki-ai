package com.offlinegemma.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExamExplainTest {

  private val bn = ExamQuestion(
    n = 1, subject = "বাংলা", text = "'পৃথিবী' শব্দের সমার্থক কোনটি?",
    options = listOf("অবনী", "অম্বর", "অনল", "অর্ণব"), answer = 0,
  )
  private val en = ExamQuestion(
    n = 2, subject = "English", text = "What is the antonym of 'benign'?",
    options = listOf("kind", "malignant", "gentle", "mild"), answer = 1,
  )

  @Test
  fun theLanguageFollowsTheQuestionNotTheAppSetting() {
    assertTrue(ExamExplain.bengaliFor(bn))
    assertFalse(ExamExplain.bengaliFor(en))
    assertTrue(ExamExplain.writePrompt(bn, emptyList()).contains("সহজ বাংলায়"))
    assertTrue(ExamExplain.writePrompt(en, emptyList()).contains("Write in simple English"))
  }

  @Test
  fun theWritePromptStatesTheKeyAndNumbersTheReferences() {
    val refs = listOf(
      ExamExplain.Reference("Study file", "অবনী অর্থ পৃথিবী।"),
      ExamExplain.Reference("Web", "Avani means earth.", "https://example.org/a"),
    )
    val p = ExamExplain.writePrompt(bn, refs)
    assertTrue(p.contains("Correct answer, from the official key: (ক) অবনী"))
    assertTrue(p.contains("[1] Study file: অবনী অর্থ পৃথিবী।"))
    assertTrue(p.contains("[2] Web: Avani means earth."))
    assertTrue(p.contains(ExamExplain.DECLINE))
  }

  @Test
  fun aRewriteCarriesTheCheckersObjection() {
    val p = ExamExplain.writePrompt(en, emptyList(), objection = "it says (A) is correct")
    assertTrue(p.contains("rejected your previous draft"))
    assertTrue(p.contains("it says (A) is correct"))
    assertTrue(p.contains("(B) malignant"))
  }

  @Test
  fun theLettersMatchTheOnesPrintedOnScreen() {
    // An English item inside a Bengali paper is printed with ক খ গ ঘ; the explanation must use them.
    val p = ExamExplain.writePrompt(en, emptyList(), shown = listOf("ক", "খ", "গ", "ঘ"))
    assertTrue(p.contains("Correct answer, from the official key: (খ) malignant"))
    assertTrue(ExamExplain.checkPrompt(en, "x", shown = listOf("ক", "খ", "গ", "ঘ")).contains("(খ) malignant"))
  }

  @Test
  fun verdictsAreReadFromTheFirstWord() {
    assertEquals(true, ExamExplain.parseVerdict("YES")?.ok)
    assertEquals(true, ExamExplain.parseVerdict("**Yes**, it is fine")?.ok)
    val no = ExamExplain.parseVerdict("NO: it never explains why (B) is right.")
    assertEquals(false, no?.ok)
    assertEquals("it never explains why (B) is right.", no?.reason)
    assertNull(ExamExplain.parseVerdict("The explanation is mostly fine."))
  }

  @Test
  fun refusalsAreRecognised() {
    assertTrue(ExamExplain.declined(""))
    assertTrue(ExamExplain.declined("cannot_explain"))
    assertFalse(ExamExplain.declined("(ক) অবনী সঠিক, কারণ অবনী অর্থ পৃথিবী।"))
  }

  @Test
  fun anEnglishReplyToABengaliQuestionIsTheWrongLanguage() {
    assertTrue(ExamExplain.wrongLanguage(bn, "Option (A) is correct because Avani means earth."))
    assertFalse(ExamExplain.wrongLanguage(bn, "(ক) অবনী সঠিক, কারণ অবনী শব্দের অর্থ পৃথিবী [1]।"))
    // Formulas and citations do not count against Bengali.
    assertFalse(ExamExplain.wrongLanguage(bn, "উত্তর ৪, কারণ \\(\\mathrm{ab}=4\\) [2]।"))
    // An English question is never "wrong" for being English.
    assertFalse(ExamExplain.wrongLanguage(en, "Malignant is the opposite of benign."))
  }

  @Test
  fun finishLinksWebCitationsAndListsOnlyUsedSources() {
    val refs = listOf(
      ExamExplain.Reference("Study file", "x"),
      ExamExplain.Reference("Cambridge", "y", "https://dictionary.example/benign"),
      ExamExplain.Reference("Unused", "z", "https://unused.example"),
    )
    val out = ExamExplain.finish("Malignant is the opposite [2]. It is also in the notes [1].", refs, bengali = false)
    assertTrue(out.contains("[[2]](https://dictionary.example/benign)"))
    assertTrue(out.contains("Sources: [1] Study file; [2] [Cambridge](https://dictionary.example/benign)"))
    assertFalse(out.contains("unused.example"))
    assertEquals("No citations here.", ExamExplain.finish("No citations here.", refs, bengali = false))
  }

  @Test
  fun theSearchQueryHasTheStemAndTheKeyedOption() {
    val q = ExamExplain.searchQuery(en)
    assertTrue(q.contains("antonym of 'benign'"))
    assertTrue(q.endsWith("malignant"))
  }
}
