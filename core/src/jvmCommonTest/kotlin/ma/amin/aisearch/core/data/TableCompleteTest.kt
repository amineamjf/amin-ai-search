package ma.amin.aisearch.core.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import ma.amin.aisearch.core.db.Db
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Completing an attached or photographed table from a synthetic database. */
class TableCompleteTest {
  private lateinit var dir: File
  private lateinit var db: Db
  private lateinit var store: MeterWorkbookStore
  private lateinit var engine: RecordQueryEngine

  private val csv = """
    Num Cta Abt;Titulaire;Adresse Liv;Sdm Actu;Commune;No Tel 1 Cli;Portable
    0001001;CLIENT ALPHA;HAY TEST 1;4S2A181458802;SIDI KACEM;0600000001;
    0001002;CLIENT BETA;HAY TEST 2;4S2A191459902;ZIRARA;;0600000002
    0001003;CLIENT GAMMA;HAY TEST 3;4S2A181467302;ZIRARA;;
    0001004;CLIENT DELTA;HAY TEST 4;4S2A181467302;ZIRARA;;
  """.trimIndent()

  @Before fun setUp() {
    dir = Files.createTempDirectory("complete").toFile()
    db = Db(BundledSQLiteDriver().open(File(dir, "c.db").path))
    store = MeterWorkbookStore(db)
    store.importCsv(File(dir, "contracts.csv").apply { writeText(csv) }, "test://contracts")
    engine = RecordQueryEngine(db, store)
  }

  @After fun tearDown() {
    db.close()
    dir.deleteRecursively()
  }

  private fun complete(table: List<List<String>>, spec: ExportSpec = ExportSpec(kind = "complete_attached_file", intent = null)) =
    (ExportRunner.build(engine, store, spec, emptySet(), table) as ExportOutcome.Ready).result

  private val table = listOf(
    listOf("Note", "N° Compteur", "Nom", "Téléphone", "Contrat"),
    listOf("a", "4S2A181458802", "", "", "1001"),
    listOf("b", "4S2A191459902", "CLIENT BTA", "", ""),
    listOf("c", "4S2A181467302", "", "", ""),
    listOf("d", "ZZZ999999", "X", "", ""),
    listOf("e", "4S2A181467302", "", "", "0001004"),
  )

  @Test fun fillsEmptyCellsMarksDifferencesAndKeepsEveryRowAndColumn() {
    val result = complete(table)
    val header = result.previewHeader
    assertEquals(listOf("Note", "N° Compteur", "Nom", "Téléphone", "Contrat", "Adresse", "Commune", "Observation"), header)
    val rows = result.sheets.single().rows.toList()
    assertEquals(listOf("a", "b", "c", "d", "e"), rows.map { it.cells[0] })
    // empty name and phone filled, the contract that lost its zeros restored
    assertEquals(listOf("CLIENT ALPHA", "0600000001", "0001001", "HAY TEST 1", "SIDI KACEM"), rows[0].cells.subList(2, 7))
    assertEquals(ReportColors.COMPLETED, rows[0].cellFills[2])
    // a different name is kept and marked; the mobile column of the database also fills the phone
    assertEquals("CLIENT BTA", rows[1].cells[2])
    assertEquals(ReportColors.DIFFERENT, rows[1].cellFills[2])
    assertTrue(rows[1].cells.last().contains("base = CLIENT BETA"))
    assertEquals("0600000002", rows[1].cells[3])
    // two records share the meter: nothing is filled
    assertEquals("", rows[2].cells[2])
    assertEquals(ReportColors.VERIFY, rows[2].fill)
    // not found stays as typed
    assertEquals("X", rows[3].cells[2])
    assertEquals(ReportColors.PROBLEM, rows[3].fill)
    // the contract on the line says which of the two records it is
    assertEquals("CLIENT DELTA", rows[4].cells[2])
    val counts = result.counts!!
    assertEquals(listOf(5, 3, 1, 1), listOf(counts.source, counts.matched, counts.toVerify, counts.notFound))
    assertEquals(1, counts.differences)
  }

  @Test fun correctingReplacesTheValueAndKeepsTheOldOneInTheObservation() {
    val rows = complete(table, ExportSpec(kind = "complete_attached_file", intent = null, correct = true)).sheets.single().rows.toList()
    assertEquals("CLIENT BETA", rows[1].cells[2])
    assertTrue(rows[1].cells.last().contains("ancien: CLIENT BTA"))
  }

  @Test fun aCellTypedByHandIsLookedUpAgainAndNeverOverwritten() {
    val typed = listOf(listOf("N° Compteur", "Nom"), listOf("", ""), listOf("4S2A19145990Z", ""), listOf("4S2A181458802", "MY NAME"))
    val spec = ExportSpec(kind = "complete_attached_file", intent = null, correct = true, keep = setOf(3 to 1))
    val view = ExportRunner.build(engine, store, spec, emptySet(), typed).toView() as ExportView.Ready
    // the blank line is skipped, and each row still knows its line in the attached table
    assertEquals(listOf(2, 3), view.preview.review.map { it.source })
    assertEquals(2, view.preview.review[0].tone)
    assertEquals("MY NAME", view.preview.review[1].cells[1])
    assertEquals(listOf(0, 1), view.preview.editable.filterNotNull())
    val fixed = typed.toMutableList().also { it[2] = listOf("4S2A191459902", "") }
    assertEquals("CLIENT BETA", complete(fixed, spec).previewRows[0][1])
  }

  @Test fun aFileWithoutContractOrMeterIsReported() {
    val spec = ExportSpec(kind = "complete_attached_file", intent = null)
    assertTrue(ExportRunner.build(engine, store, spec, emptySet(), listOf(listOf("a", "b"), listOf("c", "d"))) is ExportOutcome.NoKeyColumn)
    assertTrue(ExportRunner.build(engine, store, spec, emptySet(), null) is ExportOutcome.NeedsFile)
  }

  @Test fun completionRequestsAreUnderstoodAndOrdinaryQuestionsAreNot() {
    for (text in listOf("كمل ليا هاد الجدول من قاعدة البيانات", "أكمل المعلومات في الملف", "نظم ليا هاد الصورة", "Complète ce tableau avec le téléphone")) {
      assertEquals(text, "complete_attached_file", ExportInterpreter.understand(text)?.kind)
    }
    val corrected = ExportInterpreter.understand("صحح ليا هاد الملف وزيد العنوان")!!
    assertTrue(corrected.correct)
    assertTrue(ExportColumn.ADDRESS in corrected.columns)
    assertTrue(ExportInterpreter.understand("صحح", ExportSpec(kind = "match_attached_file"))!!.correct)
    assertNull(ExportInterpreter.understand("شحال من عداد ف سيدي قاسم"))
    assertEquals("export", ExportInterpreter.understand("exporte la liste complète des clients de Zirara")?.kind)
  }

  @Test fun theCompletedWorkbookIsWrittenAndReadBack() {
    val result = complete(table)
    val file = File(dir, "out.xlsx")
    file.outputStream().use { ReportXlsx.write(result.sheets, it) }
    ReportXlsx.verify(file, result.sheets, ma.amin.aisearch.core.xlsx.ZipFixtures.parser)
    // and with a parser that processes namespaces, as Android's does
    ReportXlsx.verify(file, result.sheets) {
      ma.amin.aisearch.core.xlsx.ZipFixtures.parser().apply { setFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_NAMESPACES, true) }
    }
  }

  private fun words(vararg line: Pair<String, Float>, y: Float) = line.map { (t, x) -> OcrWord(t, x, y, x + t.length * 14f, y + 30f) }

  @Test fun aPhotographedTableIsRebuiltFromWordPositions() {
    val words = words("N°" to 50f, "Compteur" to 90f, "Nom" to 420f, "Téléphone" to 760f, y = 100f) +
      words("4S2A181458802" to 52f, "CLIENT" to 421f, "ALPHA" to 515f, y = 160f) +
      words("4S2A191459902" to 50f, "O600000009" to 762f, y = 222f)
    assertEquals(
      listOf(listOf("N° Compteur", "Nom", "Téléphone"), listOf("4S2A181458802", "CLIENT ALPHA", ""), listOf("4S2A191459902", "", "0600000009")),
      ImageTable.read(words),
    )
    assertNull(ImageTable.read(words("Facture" to 50f, "2026" to 300f, y = 10f)))
  }
}
