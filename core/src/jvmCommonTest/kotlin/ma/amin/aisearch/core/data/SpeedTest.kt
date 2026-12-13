package ma.amin.aisearch.core.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import ma.amin.aisearch.core.db.Db
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

/** How long import and search take on a large synthetic file. The times are printed into the test report. */
class SpeedTest {
  @Test fun hundredThousandRows() {
    val dir = Files.createTempDirectory("speed").toFile()
    val db = Db(BundledSQLiteDriver().open(File(dir, "s.db").path))
    try {
      val file = File(dir, "big.csv")
      file.bufferedWriter().use { w ->
        w.write("رقم العداد;رقم العقد;اسم الزبون;الهاتف;الحي;العنوان;الاستهلاك;النوع\n")
        for (i in 1..100_000) w.write("M$i;C-${500_000 + i};زبون رقم$i;06${10_000_000 + i};حي ${i % 40};زنقة ${i % 300} دار ${i % 90};${i % 900};أحادي\n")
      }
      fun <T> timed(name: String, block: () -> T): T {
        val start = System.nanoTime()
        val result = block()
        println("SPEED $name: ${(System.nanoTime() - start) / 1_000_000} ms")
        return result
      }
      val store = MeterWorkbookStore(db)
      assertEquals(100_001, timed("import 100000 rows") { store.importCsv(file, "test://big") }.rowCount)
      val engine = RecordQueryEngine(db, store)
      val answerer = QuestionAnswerer(engine)
      val parser = timed("prepare search") { QuestionParser(engine.columns()) }
      for (q in listOf("M54321", "C-554321", "0610054321", "زبون رقم54321", "حي 7", "الاستهلاك أكبر من 850", "زنقة 12 دار 12")) {
        timed("search $q") { answerer.answer(parser.parse(q)) }
      }
    } finally {
      db.close()
      dir.deleteRecursively()
    }
  }
}
