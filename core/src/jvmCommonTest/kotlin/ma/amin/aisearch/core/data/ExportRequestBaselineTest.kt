package ma.amin.aisearch.core.data

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Step 1 baseline for the export feature. It prints and saves the report; the only assertions are that the 23 requests load and that
 * the score never falls below the recorded baseline. Step 2 and 3 raise [EXPORT_FLOOR] as they make the export part work.
 */
class ExportRequestBaselineTest {
  @After fun reset() {
    MeterField.extraHeaders = emptyMap()
  }

  private fun items() = ExportRequestEval.load(File("../eval/exports/requests.json"))

  @Test fun requestsLoad() {
    val items = items()
    assertEquals(23, items.size)
    assertEquals(setOf("R1", "R2", "R3", "R4", "R5", "R6", "R7", "R8", "R9", "R10"), items.map { it.id }.toSet())
  }

  @Test fun baseline() {
    MeterField.extraHeaders = BuiltinKnowledge.headerAliases(null)
    val knowledge = BuiltinKnowledge.skillSet(null)
    val verdicts = ExportRequestEval.run(items()) { q, cols -> knowledge.parse(q, cols) }
    val text = ExportRequestEval.render("current engine, no export feature", verdicts)
    println(text)
    File("build/reports/exports").apply { mkdirs() }.resolve("exports-baseline.txt").writeText(text)
    assertTrue("export part below its floor", verdicts.count { it.exportOk } >= EXPORT_FLOOR)
  }

  private companion object {
    const val EXPORT_FLOOR = 0
  }
}
