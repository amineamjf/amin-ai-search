package ma.amin.aisearch.core.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import ma.amin.aisearch.core.db.Db
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** Address search: house-number boundaries, accent/alias variants and shared addresses, on synthetic rows. */
class AddressTest {
  private lateinit var dir: File
  private lateinit var db: Db
  private lateinit var answerer: QuestionAnswerer
  private lateinit var parser: QuestionParser

  private val csv = """
    Num Cta Abt;Titulaire;Adresse Liv;Sdm Actu;Agence / Commune
    0000001;CLIENT A;HAY SAADA 407 RUE 1;M1;SIDI KACEM
    0000002;CLIENT B;HAY SAÂDA N° 407;M2;SIDI KACEM
    0000003;CLIENT C;HAY SAADA 1407;M3;SIDI KACEM
    0000004;CLIENT D;HAY SAADA 4071;M4;SIDI KACEM
    0000005;CLIENT E;HAY SAADA 407;M5;ZIRARA
  """.trimIndent()

  @Before fun setUp() {
    dir = Files.createTempDirectory("addr").toFile()
    db = Db(BundledSQLiteDriver().open(File(dir, "a.db").path))
    val store = MeterWorkbookStore(db)
    store.importCsv(File(dir, "a.csv").apply { writeText(csv) }, "test://addr")
    val engine = RecordQueryEngine(db, store)
    answerer = QuestionAnswerer(engine)
    parser = QuestionParser(engine.columns())
  }

  @After fun tearDown() {
    db.close()
    dir.deleteRecursively()
  }

  private fun clients(q: String): List<String> {
    val a = answerer.answer(parser.parse(q))
    return (a as Answer.Records).page.rows.map { it.valueOf(MeterField.CUSTOMER)!! }.sorted()
  }

  @Test fun houseNumberIsNotMatchedInsideALongerNumber() {
    assertEquals(listOf("CLIENT A", "CLIENT B", "CLIENT E"), clients("Saada 407"))
  }

  @Test fun houseNumberWithCommune() {
    assertEquals(listOf("CLIENT A", "CLIENT B"), clients("Saada 407 sidi kacem"))
  }

  @Test fun accentVariantsMatch() {
    assertEquals(listOf("CLIENT A", "CLIENT B", "CLIENT E"), clients("Saâda 407"))
  }

  @Test fun aColumnLeftOutOfTheSearchIsNotSearchedButCanStillBeNamed() {
    val engine = RecordQueryEngine(db, MeterWorkbookStore(db), setOf(MeterText.key("Titulaire")))
    fun count(column: ColumnRef, op: CondOp, value: String) = engine.count(RecordFilter(listOf(Condition(column, op, value))))
    assertEquals(0, count(ColumnRef.ANY, CondOp.CONTAINS, "CLIENT"))
    assertEquals(5, count(ColumnRef.ANY, CondOp.CONTAINS, "SAADA"))
    assertEquals(0, count(ColumnRef.ANY, CondOp.CONTAINS_WORD, "CLIENT"))
    assertEquals(5, count(ColumnRef.of(MeterField.CUSTOMER), CondOp.CONTAINS, "CLIENT"))
  }
}
