package ma.amin.aisearch.core.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import ma.amin.aisearch.core.db.Db
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PositionFixesTest {
  @Test fun aCorrectionSurvivesReimportAndCanBeUndone() {
    val dir = Files.createTempDirectory("fix").toFile()
    val db = Db(BundledSQLiteDriver().open(File(dir, "f.db").path))
    val store = MeterWorkbookStore(db)
    val csv = File(dir, "f.csv").apply { writeText("Num Cta Abt;Titulaire;Coord X;Coord Y\n0001;A;34.200000;-5.700000\n0002;B;;\n") }
    fun import() = store.importCsv(csv, "test://fix")
    fun row(name: String): MeterRowRecord {
      val engine = RecordQueryEngine(db, store)
      return engine.page(RecordFilter(listOf(Condition(ColumnRef.of(MeterField.CUSTOMER), CondOp.EQUALS, name)))).rows.single()
    }
    import()
    val fixes = PositionFixes(db, store)
    assertTrue(fixes.save(row("A").rowId, Gps.Point(34.3, -5.8)))
    assertTrue(fixes.save(row("B").rowId, Gps.Point(34.4, -5.9)))
    import()
    fixes.reapply()
    assertEquals(Gps.Point(34.3, -5.8), Gps.position(row("A")))
    assertEquals(Gps.Point(34.4, -5.9), Gps.position(row("B")))
    fixes.undo(row("A").rowId)
    fixes.undo(row("B").rowId)
    assertEquals(Gps.Point(34.2, -5.7), Gps.position(row("A")))
    assertNull(Gps.position(row("B")))
    db.close()
    dir.deleteRecursively()
  }

  @Test fun theClosestMeterIsFoundHoweverFarAndCopiedFormatsAreRead() {
    val dir = Files.createTempDirectory("far").toFile()
    val db = Db(BundledSQLiteDriver().open(File(dir, "f.db").path))
    val store = MeterWorkbookStore(db)
    store.importCsv(File(dir, "f.csv").apply { writeText("compteur;Latitude;Longitude\nM1;34.200000;-5.700000\n") }, "test://far")
    val engine = RecordQueryEngine(db, store)
    assertEquals(1, Gps.closest(engine, Gps.Point(34.245, -5.7)).total)
    for (text in listOf("34°12'00.0\"N 5°42'00.0\"W", "34.2° N, 5.7° W", "34,200000, -5,700000")) {
      val q = Gps.parse(text)!!
      assertEquals(text, 34.2, q.center.lat, 1e-6)
      assertEquals(text, -5.7, q.center.lon, 1e-6)
    }
    db.close()
    dir.deleteRecursively()
  }
}
