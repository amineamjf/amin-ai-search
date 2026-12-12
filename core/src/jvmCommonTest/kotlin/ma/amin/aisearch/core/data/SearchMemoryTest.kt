package ma.amin.aisearch.core.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import ma.amin.aisearch.core.db.Db
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** The learning memory: confirmed records rank first, corrections are honoured, imported records are never touched. */
class SearchMemoryTest {
  private lateinit var dir: File
  private lateinit var db: Db
  private lateinit var store: MeterWorkbookStore
  private lateinit var memory: SearchMemory
  private var clock = 0L

  private val csv = """
    Num Cta Abt;Titulaire;Adresse Liv;Sdm Actu;Agence / Commune;Coord X;Coord Y
    0000001;AHMED;HAY SAADA 1;M1;SIDI KACEM;34.22610;-5.70780
    0000002;BRAHIM;HAY SAADA 2;M2;SIDI KACEM;34.22611;-5.70781
    0000003;CHAKIR;HAY SAADA 3;M3;SIDI KACEM;;
    0000004;DRISS;HAY SAADA 4;M4;ZIRARA;;
  """.trimIndent()

  @Before fun setUp() {
    dir = Files.createTempDirectory("memory").toFile()
    db = Db(BundledSQLiteDriver().open(File(dir, "m.db").path))
    store = MeterWorkbookStore(db)
    import(csv)
    memory = SearchMemory(db) { ++clock }
  }

  @After fun tearDown() {
    db.close()
    dir.deleteRecursively()
  }

  private fun import(text: String) = store.importCsv(File(dir, "m.csv").apply { writeText(text) }, "test://memory")

  private fun ask(q: String, pageSize: Int = 50): Answer {
    val engine = RecordQueryEngine(db, store)
    return QuestionAnswerer(engine, memory).answer(QuestionParser(engine.columns()).parse(q), pageSize = pageSize)
  }

  private fun records(q: String, pageSize: Int = 50) = ask(q, pageSize) as Answer.Records
  private fun names(a: Answer.Records) = a.page.rows.map { it.valueOf(MeterField.CUSTOMER) }
  private fun row(a: Answer.Records, name: String) = a.page.rows.first { it.valueOf(MeterField.CUSTOMER) == name }

  @Test fun confirmedRecordComesFirstNextTime() {
    val before = records("Saada")
    assertEquals(listOf("AHMED", "BRAHIM", "CHAKIR", "DRISS"), names(before))
    memory.confirm(before.memoryKey!!, row(before, "CHAKIR"))

    val after = records("Saada")
    assertEquals(listOf("CHAKIR", "AHMED", "BRAHIM", "DRISS"), names(after))
    assertEquals(before.page.total, after.page.total)
    assertEquals(mapOf(row(after, "CHAKIR").rowId to Verdict.CONFIRMED), after.verdicts)
  }

  @Test fun confirmedRecordBeyondThePageIsBroughtUp() {
    val all = records("Saada")
    memory.confirm(all.memoryKey!!, row(all, "DRISS"))
    val page = records("Saada", pageSize = 2)
    assertEquals(listOf("DRISS", "AHMED"), names(page))
    assertEquals(4, page.page.total)
  }

  @Test fun rejectionPutsLastAndCanBeTakenBack() {
    val a = records("Saada")
    memory.confirm(a.memoryKey!!, row(a, "AHMED"))
    memory.reject(a.memoryKey!!, row(a, "AHMED"))
    assertEquals(listOf("BRAHIM", "CHAKIR", "DRISS", "AHMED"), names(records("Saada")))
    memory.forget(a.memoryKey!!, row(a, "AHMED"))
    assertEquals(names(a), names(records("Saada")))
    assertEquals(0, memory.size())
  }

  @Test fun moreConfirmationsRankHigher() {
    val a = records("Saada")
    memory.confirm(a.memoryKey!!, row(a, "BRAHIM"))
    memory.confirm(a.memoryKey!!, row(a, "BRAHIM"))
    memory.confirm(a.memoryKey!!, row(a, "CHAKIR"))
    assertEquals(listOf("BRAHIM", "CHAKIR", "AHMED", "DRISS"), names(records("Saada")))
  }

  @Test fun anotherSearchIsNotAffected() {
    val a = records("Saada")
    memory.confirm(a.memoryKey!!, row(a, "CHAKIR"))
    assertEquals(listOf("AHMED", "BRAHIM", "CHAKIR"), names(records("Saada sidi kacem")))
  }

  @Test fun anAskedForOrderIsKept() {
    val a = records("Saada")
    memory.confirm(a.memoryKey!!, row(a, "CHAKIR"))
    val question = a.question.copy(sort = listOf(SortSpec(ColumnRef.of(MeterField.CUSTOMER), descending = true)))
    val sorted = QuestionAnswerer(RecordQueryEngine(db, store), memory).answer(question) as Answer.Records
    assertEquals(listOf("DRISS", "CHAKIR", "BRAHIM", "AHMED"), names(sorted))
  }

  @Test fun memorySurvivesImportingTheFileAgain() {
    val a = records("Saada")
    memory.confirm(a.memoryKey!!, row(a, "CHAKIR"))
    import(csv.replace("HAY SAADA 1;", "HAY SAADA 10;"))
    assertEquals("CHAKIR", names(records("Saada")).first())
  }

  @Test fun importedRecordsAreNeverChanged() {
    val a = records("Saada")
    val cells = a.page.rows.associate { it.rowId to it.cells }
    memory.confirm(a.memoryKey!!, row(a, "CHAKIR"))
    memory.reject(a.memoryKey!!, row(a, "AHMED"))
    memory.clear()
    assertEquals(cells, records("Saada").page.rows.associate { it.rowId to it.cells })
  }

  @Test fun gpsResultsStayNearestFirstAndAreOnlyMarked() {
    val q = "34.226100 -5.707800"
    val before = ask(q) as Answer.Nearby
    memory.confirm(before.memoryKey!!, before.results[1].record)
    val after = ask(q) as Answer.Nearby
    assertEquals(before.results.map { it.record.rowId }, after.results.map { it.record.rowId })
    assertEquals(mapOf(before.results[1].record.rowId to Verdict.CONFIRMED), after.verdicts)
  }

  @Test fun theSameSearchInOtherWordsHasTheSameKey() {
    val parser = QuestionParser(RecordQueryEngine(db, store).columns())
    fun key(q: String) = SearchMemory.queryKey(parser.parse(q))
    assertEquals(key("AHMED"), key("quelle est l'adresse de AHMED"))
    assertNotEquals(key("Saada 1"), key("Saada 2"))
    assertNull(key("combien de compteurs"))
  }
}
