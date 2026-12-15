package ma.amin.aisearch.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeFilterTest {
  @Test fun aCodeAfterTheTourColumnIsAFilterNotLost() {
    val spec = ExportInterpreter.understand("اعطيني ملف اكسل خاص ب tournée 4yk0fp28")!!
    assertEquals(listOf(ExportCondition(ExportColumn.TOUR, "contains", "4yk0fp28")), spec.conditions)
  }

  @Test fun anExportWithoutRowsStillNamesNone() {
    val spec = ExportInterpreter.understand("اعطيني ملف اكسل", null)
    assertTrue(spec == null || spec.conditions.isEmpty())
  }
}
