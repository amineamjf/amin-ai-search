package ma.amin.aisearch.core.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import ma.amin.aisearch.core.db.Db
import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** GPS nearest search on synthetic points laid out about 0, 4, 17 and 26 m from a centre (1e-5 degree of latitude ≈ 1.11 m). */
class GpsTest {
  private lateinit var dir: File
  private lateinit var db: Db
  private lateinit var engine: RecordQueryEngine

  private val csv = """
    Num Cta Abt;Titulaire;Sdm Actu;Agence / Commune;Coord X;Coord Y
    0000001;CLIENT ZERO;M1;SIDI KACEM;34.200000;-5.700000
    0000002;CLIENT FOUR;M2;SIDI KACEM;34.200036;-5.700000
    0000003;CLIENT SEVENTEEN;M3;SIDI KACEM;34.200153;-5.700000
    0000004;CLIENT TWENTYSIX;M4;SIDI KACEM;34.200234;-5.700000
    0000005;CLIENT FAR;M5;SIDI KACEM;34.300000;-5.800000
    0000006;CLIENT NO GPS;M6;SIDI KACEM;;
    0000007;CLIENT BAD GPS;M7;SIDI KACEM;abc;-5.700000
    0000008;CLIENT COMMA;M8;SIDI KACEM;"34,200000";"-5,700000"
  """.trimIndent()

  @Before fun setUp() {
    dir = Files.createTempDirectory("gps").toFile()
    db = Db(BundledSQLiteDriver().open(File(dir, "g.db").path))
    val store = MeterWorkbookStore(db)
    store.importCsv(File(dir, "g.csv").apply { writeText(csv) }, "test://gps")
    engine = RecordQueryEngine(db, store)
  }

  @After fun tearDown() {
    db.close()
    dir.deleteRecursively()
  }

  private fun near(q: String) = Gps.nearest(engine, Gps.parse(q)!!)
  private fun assertClose(expected: Double, actual: Double, tol: Double) =
    assertTrue("expected ~$expected but was $actual", abs(expected - actual) <= tol)

  private fun name(n: Gps.Nearby) = n.record.valueOf(MeterField.CUSTOMER)

  @Test fun distancesAreShownAndProbableOnlyUnderTenMetres() {
    val r = near("34.200000,-5.700000")
    val byName = r.associateBy { name(it) }
    assertClose(0.0, byName.getValue("CLIENT ZERO").meters, 0.5)
    assertClose(4.0, byName.getValue("CLIENT FOUR").meters, 0.5)
    assertClose(17.0, byName.getValue("CLIENT SEVENTEEN").meters, 0.7)
    assertClose(26.0, byName.getValue("CLIENT TWENTYSIX").meters, 0.7)
    assertEquals(Gps.Closeness.PROBABLE, byName.getValue("CLIENT FOUR").closeness)
    assertEquals(Gps.Closeness.NEARBY, byName.getValue("CLIENT SEVENTEEN").closeness)
    assertEquals(Gps.Closeness.NEARBY, byName.getValue("CLIENT TWENTYSIX").closeness)
  }

  @Test fun resultsAreSortedNearestFirstAndFarOrInvalidRecordsAreLeftOut() {
    val r = near("34.200000,-5.700000")
    assertEquals(r.map { it.meters }.sorted(), r.map { it.meters })
    val names = r.map { name(it) }
    assertTrue("CLIENT FAR" !in names)
    assertTrue("CLIENT NO GPS" !in names)
    assertTrue("CLIENT BAD GPS" !in names)
    // a comma-decimal value in the file is read as a coordinate too
    assertTrue("CLIENT COMMA" in names)
  }

  @Test fun everyCandidateIsKeptNotJustTheNearest() {
    assertTrue(near("34.200000,-5.700000").size >= 4)
  }

  @Test fun emptyWhenNothingIsNear() {
    assertTrue(near("35.000000,-6.000000").isEmpty())
  }

  @Test fun questionTextIsParsedOnlyWhenItHoldsAValidPosition() {
    assertNotNull(Gps.parse("proche de 34.2,-5.7"))
    assertNotNull(Gps.parse("قرب ٣٤.٢ ، -٥.٧".replace("،", ",")))
    assertNull(Gps.parse("police 14588"))
    assertNull(Gps.parse("999.5,10.2")) // latitude out of range
    assertNull(Gps.parse("0001001"))
  }

  @Test fun theAnswererReturnsDistances() {
    val a = QuestionAnswerer(engine).answer(QuestionParser(engine.columns()).parse("near 34.200000,-5.700000"))
    assertTrue(a is Answer.Nearby)
    assertTrue(abs((a as Answer.Nearby).results.first().meters) < 1.0)
  }

  @Test fun theTotalInTheRadiusIsReportedEvenWhenTheListIsShorter() {
    val all = Gps.search(engine, Gps.parse("34.200000,-5.700000")!!)
    val two = Gps.search(engine, Gps.parse("34.200000,-5.700000")!!, limit = 2)
    assertEquals(all.results.size, all.total)
    assertEquals(all.total, two.total)
    assertEquals(all.results.take(2).map { it.record.rowId }, two.results.map { it.record.rowId })
  }

  @Test fun anEmptyRadiusIsTellableFromAFileWithoutCoordinates() {
    assertEquals(0, Gps.search(engine, Gps.Query(Gps.Point(31.0, -8.0))).total)
    assertTrue(Gps.recordsWithCoordinates(engine) > 0)
  }

  @Test fun drawingOffsetsPointNorthAndEast() {
    val (east, north) = Gps.offsetMeters(Gps.Point(34.2, -5.7), Gps.Point(34.201, -5.699))
    assertClose(92.0, east, 1.0)
    assertClose(111.2, north, 1.0)
  }

  @Test fun plainLatitudeAndLongitudeHeadersAreCoordinates() {
    for ((lat, lon) in listOf("Latitude" to "Longitude", "LAT" to "LNG", "GPS Latitude" to "GPS Longitude", "خط العرض" to "خط الطول")) {
      assertEquals(lat, MeterField.LATITUDE, MeterField.detect(lat))
      assertEquals(lon, MeterField.LONGITUDE, MeterField.detect(lon))
    }
  }
}

class MapDataTest {
  @org.junit.Test fun onlyRecordsWithAPositionAreSentToTheMapAndTextIsEscaped() {
    val dir = java.nio.file.Files.createTempDirectory("map").toFile()
    val db = ma.amin.aisearch.core.db.Db(androidx.sqlite.driver.bundled.BundledSQLiteDriver().open(java.io.File(dir, "m.db").path))
    val store = MeterWorkbookStore(db)
    val csv = "compteur;Nom client;Latitude;Longitude\n000201;A \"B\";34.200000;-5.700000\n000202;C;;\n000203;D;34.300000;-5.700000\n"
    store.importCsv(java.io.File(dir, "m.csv").apply { writeText(csv) }, "test://m")
    val engine = RecordQueryEngine(db, store)
    val all = MapData.load(engine)
    org.junit.Assert.assertEquals(2, all.count)
    org.junit.Assert.assertTrue(all.json.contains("\"num\": \"000201\""))
    org.junit.Assert.assertTrue(all.json.contains("A \\\"B\\\""))
    org.junit.Assert.assertFalse(all.json.contains("000202"))
    val one = MapData.load(engine, max = 1)
    org.junit.Assert.assertTrue(one.truncated)
    org.junit.Assert.assertEquals(1, one.count)
    db.close()
    dir.deleteRecursively()
  }
}
