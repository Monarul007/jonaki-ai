package com.offlinegemma.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ExamTitleTest {
  @Test
  fun downloadFurnitureIsCutFromPaperTitles() {
    assertEquals("১১ম শিক্ষক নিবন্ধন (প্রভাষক) প্রশ্ন সমাধান ২০১৪", Exams.tidyTitle("১১ম শিক্ষক নিবন্ধন (প্রভাষক) প্রশ্ন সমাধান ২০১৪ PDF ডাউনলোড করুন।"))
    assertEquals("১৮তম শিক্ষক নিবন্ধন (স্কুল স্তর) প্রশ্ন সমাধান", Exams.tidyTitle("১৮তম শিক্ষক নিবন্ধন (স্কুল স্তর) প্রশ্ন সমাধান PDF ডাউনলোড করুন।"))
    assertEquals("১৭তম শিক্ষক নিবন্ধন (স্কুল) প্রশ্ন সমাধান", Exams.tidyTitle("১৭তম শিক্ষক নিবন্ধন (স্কুল) প্রশ্ন সমাধান পড়ুন ও PDF ডাউনলোড করুন"))
    assertEquals("১৪তম শিক্ষক নিবন্ধন (স্কুল সমমান) প্রশ্ন সমাধান ২০১৭", Exams.tidyTitle("১৪তম শিক্ষক নিবন্ধন (স্কুল সমমান) প্রশ্ন সমাধান ২০১৭ PDF"))
    assertEquals("48th BCS", Exams.tidyTitle("48th BCS"))
  }
}
