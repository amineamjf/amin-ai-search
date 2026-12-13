package ma.amin.aisearch.core.data

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Runs the independent benchmarks through the engine exactly as the app uses it (built-in knowledge on) and prints the reports
 * (see eval/understanding/README.md). The thresholds are regression guards well under the measured results, not targets.
 */
class UnderstandingEvalTest {
  private val schemas = listOf(UnderstandingEval.FRENCH, UnderstandingEval.ARABIC)

  @After fun reset() {
    MeterField.extraHeaders = emptyMap()
  }

  private fun measure(name: String): List<UnderstandingEval.Report> {
    val items = UnderstandingEval.load(File("../eval/understanding/$name.json"))
    MeterField.extraHeaders = BuiltinKnowledge.headerAliases(null)
    val knowledge = BuiltinKnowledge.skillSet(null)
    val reports = UnderstandingEval.run(items, schemas) { q, cols -> knowledge.parse(q, cols) }
    val text = UnderstandingEval.render("$name with built-in knowledge", reports)
    println(text)
    File("build/reports/understanding").apply { mkdirs() }.resolve("$name.txt").writeText(text)
    return reports
  }

  private fun share(reports: List<UnderstandingEval.Report>, functional: Boolean): Double {
    val all = reports.flatMap { it.verdicts }
    return all.count { if (functional) it.functional else it.strict }.toDouble() / all.size
  }

  @Test fun benchmarksLoad() {
    assertEquals(80, UnderstandingEval.load(File("../eval/understanding/questions80.json")).size)
    assertEquals(60, UnderstandingEval.load(File("../eval/understanding/heldout60.json")).size)
  }

  @Test fun developmentSet() {
    val r = measure("questions80")
    assertTrue("strict ${share(r, false)}", share(r, false) >= 0.70)
    assertTrue("functional ${share(r, true)}", share(r, true) >= 0.95)
  }

  /** Questions the vocabulary was never tuned on. */
  @Test fun heldOutSet() {
    val r = measure("heldout60")
    assertTrue("strict ${share(r, false)}", share(r, false) >= 0.50)
    assertTrue("functional ${share(r, true)}", share(r, true) >= 0.80)
  }
}
