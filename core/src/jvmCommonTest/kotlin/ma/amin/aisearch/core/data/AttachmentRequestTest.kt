package ma.amin.aisearch.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentRequestTest {
  private val headers = listOf("Num Cta Abt", "Titulaire", "Adresse Liv", "Sdm Actu", "KMT X", "No Tel 1 Cli")
  private val view = ColumnView(names = mapOf(MeterText.key("KMT X") to "الملاحظة"), language = "ar")

  private fun spec(text: String, table: Boolean = false) = AttachmentRequest.spec(text, emptyList(), headers, view, table)

  @Test fun wantedColumnsAreReadFromTheWords() {
    val s = spec("أعطني اسم الزبون والعنوان")
    assertEquals(setOf(ExportColumn.CUSTOMER, ExportColumn.ADDRESS), s.columns.toSet())
    assertTrue(s.only)
    assertEquals("match_attached_file", s.kind)
  }

  @Test fun aColumnCanBeCalledByTheNameThePersonGaveIt() {
    assertEquals(listOf("KMT X"), spec("أعطني الملاحظة").headers)
  }

  @Test fun allInformationAndCorrection() {
    val s = spec("صحح الجدول وأعطني جميع المعلومات", table = true)
    assertTrue(s.allColumns)
    assertTrue(s.correct)
  }

  @Test fun aTableWithARequestBecomesANewFileFromTheDatabaseUnlessToldToCorrectIt() {
    assertEquals("match_attached_file", spec("أعطني ملفا جميلا بهذه العدادات", table = true).kind)
    assertEquals("match_attached_file", spec("", table = true).kind)
    assertEquals("complete_attached_file", spec("صحح الجدول", table = true).kind)
    assertEquals("complete_attached_file", spec("كمل الجدول", table = true).kind)
  }

  @Test fun followUpAddsAColumnButAQuestionIsLeftAlone() {
    val first = spec("أعطني العقد")
    val next = AttachmentRequest.followUp("زيد العنوان", headers, view, first)
    assertNotNull(next)
    assertEquals(listOf(ExportColumn.CONTRACT, ExportColumn.ADDRESS), next!!.columns)
    assertNull(AttachmentRequest.followUp("أعطني عنوان محمد العلوي", headers, view, first))
  }
}
