package ma.amin.aisearch.core.data

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The export requests R1-R10 (eval/exports/requests.json, written BEFORE the feature: step 1 baseline 0/23, see results/step1-baseline.txt)
 * and a second set of 11 new phrasings (heldout.json). The second set was unseen when first measured (6/11) and was then used to fix
 * gaps, so it is a development set from now on; results/step2-3.txt keeps both numbers.
 */
class ExportRequestBaselineTest {
  @After fun reset() {
    MeterField.extraHeaders = emptyMap()
  }

  private fun requests() = ExportRequestEval.load(File("../eval/exports/requests.json"))
  private fun second() = ExportRequestEval.load(File("../eval/exports/heldout.json"))

  private fun verdicts(): List<ExportRequestEval.Verdict> {
    MeterField.extraHeaders = BuiltinKnowledge.headerAliases(null)
    val knowledge = BuiltinKnowledge.skillSet(null)
    return ExportRequestEval.run(requests() + second()) { q, cols -> knowledge.parse(q, cols) }
  }

  @Test fun requestsLoad() {
    assertEquals(23, requests().size)
    assertEquals(setOf("R1", "R2", "R3", "R4", "R5", "R6", "R7", "R8", "R9", "R10"), requests().map { it.id }.toSet())
    assertEquals(11, second().size)
  }

  @Test fun exportRequestsAreUnderstood() {
    val v = verdicts()
    val text = ExportRequestEval.render("export interpreter", v)
    println(text)
    File("build/reports/exports").apply { mkdirs() }.resolve("exports.txt").writeText(text)
    val failed = v.filter { !it.exportOk }.map { it.item.id + "/" + it.item.lang }
    assertTrue("not understood: $failed", failed.isEmpty())
  }

  @Test fun aNewRequestAfterAnExportIsNotMergedIntoIt() {
    val r1 = ExportInterpreter.understand("Exporte en Excel les clients sans téléphone à Sidi Kacem, seulement le nom, l'adresse et les coordonnées.")!!
    val r4 = ExportInterpreter.understand("Donne-moi les compteurs de marque MARQUE1 en DN 15, triés par tournée, avec le lien Maps.", r1)!!
    assertEquals(listOf(ExportColumn.BRAND, ExportColumn.DN), r4.conditions.map { it.column })
    assertTrue(r4.columns.isEmpty())
    assertTrue(!r4.only)
  }

  @Test fun anOrdinaryQuestionIsNotAnExport() {
    assertNull(ExportInterpreter.understand("ما هو هاتف محمد العلوي"))
    assertNull(ExportInterpreter.understand("combien de compteurs à Sidi Kacem ?"))
    assertNull(ExportInterpreter.understand("14588 sidi kacem"))
  }

  @Test fun ghirIsOnlyNotNegation() {
    val s = ExportInterpreter.understand("عطيني لائحة العدادات ديال Zaggota بالعقد والعداد غير.")!!
    assertTrue(s.only)
    assertEquals(listOf(ExportColumn.CONTRACT, ExportColumn.METER), s.columns)
    assertTrue(s.conditions.none { it.op == "empty" })
  }
}
