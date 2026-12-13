package ma.amin.aisearch.core.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** Runs the independent 80-question benchmark and prints the report (see eval/understanding/README.md). */
class UnderstandingEvalTest {
  private val file = File("../eval/understanding/questions80.json")

  @Test fun benchmarkLoads() {
    val items = UnderstandingEval.load(file)
    assertEquals(80, items.size)
  }

  @Test fun measure() {
    val items = UnderstandingEval.load(file)
    val reports = UnderstandingEval.run(items, listOf(UnderstandingEval.FRENCH, UnderstandingEval.ARABIC)) { q, cols ->
      QuestionParser(cols).parse(q) // the engine as it is, no knowledge added
    }
    val text = UnderstandingEval.render("current engine", reports)
    println(text)
    File("build/reports/understanding").apply { mkdirs() }.resolve("report.txt").writeText(text)
  }
}
