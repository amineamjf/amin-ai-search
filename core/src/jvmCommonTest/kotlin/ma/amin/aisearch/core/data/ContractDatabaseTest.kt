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

/** The contract database layout ("Liste des contrats" headers) with fully synthetic, anonymised rows. */
class ContractDatabaseTest {
  private lateinit var dir: File
  private lateinit var db: Db
  private lateinit var engine: RecordQueryEngine

  private val csv = """
    Num Cta Abt;Titulaire;Adresse Liv;Cat Abt;Sdm Actu;Mrq Cpt;Agence / Commune;Coord X;Coord Y;No Tel 1 Cli;Portable
    0001001;CLIENT ALPHA;HAY TEST 407 RUE 1;DOM;4S2A181458802;MARQUE1;SIDI KACEM;34.2000000;-5.7000000;0600000001;
    0001002;CLIENT BETA;HAY TEST 407 RUE 2;DOM;4S2A191459902;MARQUE1;SIDI KACEM;34.2000300;-5.7000000;;0600000002
    0001003;CLIENT GAMMA;HAY TEST 12;DOM;4S2A181467302;MARQUE2;ZIRARA;34.3000000;-5.8000000;0600000003;
    0001004;CLIENT DELTA;HAY TEST 9;DOM;4S2A171458801;MARQUE2;ZIRARA;;;;
    0001005;CLIENT EPSILON;DOUAR TEST 3;DOM;4S20191234502;MARQUE3;ZAGGOTA;;;;
    0001006;CLIENT ZETA;HAY TEST 77;DOM;4S2A181458802;MARQUE3;;;;;
    0001007;CLIENT ETA;HAY TEST 78;DOM;ABC123;MARQUE3;SIDI KACEM;;;;
  """.trimIndent()

  @Before fun setUp() {
    dir = Files.createTempDirectory("contracts").toFile()
    db = Db(BundledSQLiteDriver().open(File(dir, "c.db").path))
    val store = MeterWorkbookStore(db)
    val result = store.importCsv(File(dir, "contracts.csv").apply { writeText(csv) }, "test://contracts")
    assertEquals(8, result.rowCount) // header + 7 contracts
    engine = RecordQueryEngine(db, store)
  }

  @After fun tearDown() {
    db.close()
    dir.deleteRecursively()
  }

  private fun rows(): List<MeterRowRecord> = engine.page(RecordFilter(), emptyList(), 0, 100).rows

  @Test fun headersAreMappedToTheirFields() {
    val byField = engine.columns().filter { it.field != null }.associate { it.field!! to it.name }
    assertEquals("Num Cta Abt", byField[MeterField.CONTRACT])
    assertEquals("Titulaire", byField[MeterField.CUSTOMER])
    assertEquals("Adresse Liv", byField[MeterField.ADDRESS])
    assertEquals("Sdm Actu", byField[MeterField.METER]) // not "Mrq Cpt"
    assertEquals("Mrq Cpt", byField[MeterField.METER_TYPE])
    assertEquals("Agence / Commune", byField[MeterField.REGION])
    assertEquals("No Tel 1 Cli", byField[MeterField.PHONE])
    assertEquals("Coord X", byField[MeterField.LATITUDE])
    assertEquals("Coord Y", byField[MeterField.LONGITUDE])
  }

  @Test fun identifiersKeepTheirLeadingZerosAndRawText() {
    val r = rows().first { it.valueOf(MeterField.CUSTOMER) == "CLIENT ALPHA" }
    assertEquals("0001001", r.valueOf(MeterField.CONTRACT))
    assertEquals("0600000001", r.valueOf(MeterField.PHONE))
    assertEquals("34.2000000", r.valueOf(MeterField.LATITUDE))
  }

  @Test fun policeIsReadPerCommunePattern() {
    assertEquals("14588", Police.of("4S2A181458802", "SIDI KACEM"))
    assertEquals("14588", Police.of("4S2A181458802", "Zirara"))
    assertEquals("12345", Police.of("4S20191234502", "ZAGGOTA"))
    assertNull(Police.of("4S2A181458802", "ZAGGOTA")) // the other commune's pattern does not apply
    assertNull(Police.of("4S2A181458802", null)) // unknown commune: never guessed
    assertNull(Police.of("ABC123", "SIDI KACEM"))
    assertNull(Police.of("4S20191234504", "ZAGGOTA")) // suffix must be 01, 02 or 03
  }

  @Test fun policeSearchStaysInTheAskedCommune() {
    val sidi = Police.find(engine, Police.parse("police 14588 sidi kacem")!!)
    assertEquals(listOf("0001001"), sidi.map { it.valueOf(MeterField.CONTRACT) })
    val zirara = Police.find(engine, Police.parse("police 14673 zirara")!!)
    assertEquals(listOf("0001003"), zirara.map { it.valueOf(MeterField.CONTRACT) })
    // 14673 belongs to Zirara: asking for it in Sidi Kacem returns nothing.
    assertTrue(Police.find(engine, Police.parse("police 14673 sidi kacem")!!).isEmpty())
  }

  @Test fun policeCollisionAcrossCommunesShowsEveryCandidate() {
    val all = Police.find(engine, Police.parse("police 14588")!!)
    // 14588 exists in Sidi Kacem (0001001) and in Zirara (0001004): both are shown. 0001006 has no commune, so it is not guessed.
    assertEquals(setOf("0001001", "0001004"), all.map { it.valueOf(MeterField.CONTRACT) }.toSet())
    assertEquals(setOf("SIDI KACEM", "ZIRARA"), all.map { it.valueOf(MeterField.REGION) }.toSet())
    val q = Police.parse("police 14588")!!
    assertNull(q.communeKey)
  }

  @Test fun policeQuestionGoesThroughTheAnswerer() {
    val engine = engine
    val parser = QuestionParser(engine.columns())
    val a = QuestionAnswerer(engine).answer(parser.parse("police 14588 sidi kacem"))
    assertTrue(a is Answer.Records)
    assertEquals(1, (a as Answer.Records).page.total)
  }

  @Test fun otherQuestionsAreNotTreatedAsPolice() {
    assertNull(Police.parse("0001001"))
    assertNull(Police.parse("كم عدد العدادات"))
  }
}
