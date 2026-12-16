package ma.amin.aisearch.core.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class TaughtColumnTest {
  @After fun reset() { ColumnView.current = ColumnView() }

  @Test fun theNamePersonGaveAColumnIsUnderstoodInARequest() {
    ColumnView.current = ColumnView(names = mapOf(MeterText.key("Trn") to "جولتي"))
    val spec = ExportInterpreter.understand("اعطيني ملف اكسل جولتي 4yk0fp28")!!
    assertEquals(listOf(ExportCondition(ExportColumn.TOUR, "contains", "4yk0fp28")), spec.conditions)
  }
}
