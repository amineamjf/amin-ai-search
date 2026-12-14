package ma.amin.aisearch.core.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ColumnViewTest {
  @Test fun namesAndVisibility() {
    val view = ColumnView(names = mapOf(MeterText.key("KMT X") to "الملاحظة"), hidden = setOf(MeterText.key("Trn")), language = "ar")
    assertEquals("رقم العقد", view.show("Num Cta Abt"))
    assertEquals("الملاحظة", view.show("KMT X"))
    assertEquals("Autre", view.show("Autre"))
    assertEquals("Titulaire", ColumnView().show("Titulaire"))
    assertFalse(view.isShown("TRN"))
    assertTrue(view.isShown("Titulaire"))
  }
}
