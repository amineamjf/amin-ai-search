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

/** French questions against a small synthetic file with French headers (no real customer data). */
class FrenchQuestionTest {
  private lateinit var dir: File
  private lateinit var db: Db
  private lateinit var answerer: QuestionAnswerer
  private lateinit var parser: QuestionParser
  private lateinit var engine: RecordQueryEngine

  private val csv = """
    Numéro de compteur;Numéro de contrat;Client;Téléphone;Commune;Adresse;Consommation;Type
    000201;K-2001;Karim Bennani;0611223344;SIDI KACEM;HAY SALAM 12;520;Monophasé
    000202;K-2002;Laila Chraibi;;SIDI KACEM;HAY NASR 8;130;Triphasé
    000203;K-2003;Omar Tazi;+212 662 33 44 55;ZIRARA;RUE DES FLEURS 5;780;Monophasé
    000204;K-2004;Karim Bennani;0611223344;ZIRARA;HAY AMAL 3;95;Monophasé
    000205;K-2005;Salma Idrissi;;SIDI KACEM;HAY SALAM 40;300;Prépayé
    000201;K-2006;Hassan Alaoui;0700998877;ZIRARA;AVENUE HASSAN II 1;610;Triphasé
  """.trimIndent()

  @Before fun setUp() {
    dir = Files.createTempDirectory("french").toFile()
    db = Db(BundledSQLiteDriver().open(File(dir, "f.db").path))
    val store = MeterWorkbookStore(db)
    store.importCsv(File(dir, "clients.csv").apply { writeText(csv) }, "test://clients")
    engine = RecordQueryEngine(db, store)
    answerer = QuestionAnswerer(engine)
    parser = QuestionParser(engine.columns())
  }

  @After fun tearDown() {
    db.close()
    dir.deleteRecursively()
  }

  private fun ask(q: String): Answer = answerer.answer(parser.parse(q))

  private fun meters(q: String): List<String> {
    val a = ask(q)
    assertTrue("$q → $a", a is Answer.Records)
    return (a as Answer.Records).page.rows.map { it.valueOf(MeterField.METER)!! }.sorted()
  }

  @Test fun frenchHeadersAreRecognised() {
    val fields = engine.columns().mapNotNull { it.field }.toSet()
    assertTrue(fields.toString(), fields.containsAll(listOf(MeterField.METER, MeterField.CONTRACT, MeterField.CUSTOMER, MeterField.PHONE, MeterField.REGION, MeterField.ADDRESS)))
  }

  @Test fun phoneOfANamedCustomer() {
    assertEquals(listOf(MeterField.PHONE), parser.parse("quel est le téléphone de Karim Bennani").show.mapNotNull { it.field })
    assertEquals(listOf("000201", "000204"), meters("quel est le téléphone de Karim Bennani"))
  }

  @Test fun elidedArticlesAreNotSearchWords() {
    assertEquals(listOf("000201", "000204"), meters("quelle est l'adresse de Karim Bennani"))
    assertEquals(listOf("000201", "000204"), meters("l’adresse d'Karim Bennani"))
  }

  @Test fun meterNumberWithoutLeadingZeros() {
    assertEquals(listOf("000201", "000201"), meters("compteur 201"))
  }

  @Test fun countInACommune() {
    val a = ask("combien de compteurs dans commune Sidi Kacem")
    assertTrue(a.toString(), a is Answer.Count)
    assertEquals(3, (a as Answer.Count).count)
  }

  @Test fun countPerCommune() {
    val a = ask("combien de compteurs par commune")
    assertTrue(a.toString(), a is Answer.Groups)
    assertEquals(mapOf("SIDI KACEM" to 3, "ZIRARA" to 3), (a as Answer.Groups).report.groups.associate { it.value to it.count })
  }

  @Test fun numericConditions() {
    assertEquals(listOf("000203"), meters("consommation superieur a 700"))
    assertEquals(listOf("000205"), meters("consommation entre 200 et 400"))
  }

  @Test fun customersWithoutAPhone() {
    assertEquals(listOf("000202", "000205"), meters("clients sans téléphone"))
  }

  @Test fun duplicatedMeters() {
    val a = ask("doublons de compteurs")
    assertTrue(a.toString(), a is Answer.Duplicates)
    val d = (a as Answer.Duplicates).result
    assertEquals(1, d.totalGroups)
    assertEquals("000201", d.groups.single().value)
    assertEquals(2, d.groups.single().count)
  }

  @Test fun sumInACommune() {
    val a = ask("somme consommation dans commune Sidi Kacem")
    assertTrue(a.toString(), a is Answer.Aggregate)
    assertTrue(kotlin.math.abs((a as Answer.Aggregate).result.value!! - 950.0) < 0.001)
  }

  @Test fun aNameAloneFindsTheRecord() {
    assertEquals(listOf("000202"), meters("Chraibi"))
  }
}
