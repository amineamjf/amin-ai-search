package ma.amin.aisearch.core.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import ma.amin.aisearch.core.db.Db
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** "de / ديال / of X" means the customer and "f / dans / in X" the district, but a wrong guess never hides a record. */
class ColumnInferenceTest {
  private lateinit var dir: File
  private lateinit var db: Db
  private lateinit var engine: RecordQueryEngine
  private lateinit var answerer: QuestionAnswerer
  private lateinit var parser: QuestionParser

  private val csv = """
    N° Compteur;N° Contrat;Client;Téléphone;Secteur;Adresse
    000201;C-2001;Nadia Fassi;0600000001;Hay Nahda;12 rue Atlas
    000202;C-2002;Omar Chraibi;0600000002;Hay Nahda;7 rue Zerktouni
    000203;C-2003;Leila Amrani;0600000003;Secteur 3;Lotissement Wifaq
  """.trimIndent()

  @Before fun setUp() {
    dir = Files.createTempDirectory("inference").toFile()
    db = Db(BundledSQLiteDriver().open(File(dir, "i.db").path))
    val store = MeterWorkbookStore(db)
    store.importCsv(File(dir, "c.csv").apply { writeText(csv) }, "test://inference")
    engine = RecordQueryEngine(db, store)
    answerer = QuestionAnswerer(engine)
    parser = QuestionParser(engine.columns())
  }

  @After fun tearDown() {
    db.close()
    dir.deleteRecursively()
  }

  private fun fields(question: String) = parser.parse(question).conditions.map { it.column.field }.distinct()

  private fun meters(question: String): List<String?> {
    val a = answerer.answer(parser.parse(question))
    assertTrue("$question → $a", a is Answer.Records)
    return (a as Answer.Records).page.rows.map { it.valueOf(MeterField.METER) }.sortedBy { it }
  }

  @Test fun nameAfterOfIsTheCustomer() {
    for (q in listOf("téléphone de Nadia Fassi", "phone number of Nadia Fassi", "téléphone ديال Nadia Fassi", "adresse de Nadia Fassi")) {
      assertEquals(q, listOf(MeterField.CUSTOMER), fields(q))
      assertEquals(q, listOf("000201"), meters(q))
    }
  }

  @Test fun placeAfterInIsTheRegion() {
    for (q in listOf("les clients f Hay Nahda", "les compteurs à Hay Nahda", "meters in Hay Nahda", "compteurs dans Hay Nahda")) {
      assertEquals(q, listOf(MeterField.REGION), fields(q))
      assertEquals(q, listOf("000201", "000202"), meters(q))
    }
    assertEquals(2, (answerer.answer(parser.parse("combien de compteurs à Hay Nahda")) as Answer.Count).count)
  }

  @Test fun aPlaceAfterOfIsNotACustomerForPlainLists() {
    assertEquals(listOf(null), fields("les compteurs de Hay Nahda"))
  }

  @Test fun aPlaceWrittenOnlyInTheAddressIsStillFound() {
    assertEquals(listOf("000203"), meters("compteurs à Wifaq"))
    assertEquals(1, (answerer.answer(parser.parse("combien de compteurs à Wifaq")) as Answer.Count).count)
  }
}
