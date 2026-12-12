package ma.amin.aisearch.core.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import ma.amin.aisearch.core.db.Db
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Skills packs with synthetic data only. */
class SkillsTest {
  private lateinit var dir: File
  private lateinit var db: Db
  private lateinit var columns: List<ColumnInfo>

  private val csv = """
    Numéro de compteur;Numéro de contrat;Client;Téléphone;Commune;Adresse;Type
    000201;K-2001;Karim Bennani;0611223344;SIDI KACEM;IMMEUBLE 4 HAY SALAM;Monophasé
    000202;K-2002;Laila Chraibi;;SIDI KACEM;HAY NASR 8;Triphasé
  """.trimIndent()

  private fun json(extra: String = "", id: String = "t1", version: String = "1.0") =
    """{"format":"amin-skills-pack","schema":1,"id":"$id","name":"Test","version":"$version"$extra}"""

  @Before fun setUp() {
    dir = Files.createTempDirectory("skills").toFile()
    db = Db(BundledSQLiteDriver().open(File(dir, "s.db").path))
    val store = MeterWorkbookStore(db)
    store.importCsv(File(dir, "c.csv").apply { writeText(csv) }, "test://c")
    columns = RecordQueryEngine(db, store).columns()
  }

  @After fun tearDown() {
    MeterField.extraHeaders = emptyMap()
    db.close()
    dir.deleteRecursively()
  }

  private fun rejected(text: String): SkillException {
    try { SkillPackCodec.parse(text) } catch (e: SkillException) { return e }
    fail("should have been refused")
    throw IllegalStateException()
  }

  @Test fun validPackParsesAndRoundTrips() {
    val p = SkillPackCodec.parse(File("../docs/examples/meter-basics.skills.json").takeIf { it.exists() }?.readText()
      ?: json(""","synonyms":[{"terms":["imm","immeuble"]}]"""))
    val again = SkillPackCodec.parse(SkillPackCodec.toJson(p))
    assertEquals(p, again)
  }

  @Test fun badFormatAndSchemaAreRefused() {
    assertTrue(rejected("""{"format":"x","schema":9,"id":"a","name":"n","version":"1"}""").problems.size >= 2)
    assertTrue(rejected("not json").problems.isNotEmpty())
  }

  @Test fun digitSynonymsAreRefused() {
    rejected(json(""","synonyms":[{"terms":["12","douze"]}]"""))
  }

  @Test fun partialRuleOnNumericIdentifierIsRefused() {
    rejected(json(""","searchRules":[{"anyWords":["x"],"field":"meter","op":"contains","value":"00"}]"""))
    SkillPackCodec.parse(json(""","searchRules":[{"anyWords":["x"],"field":"meter","op":"equals","value":"000201"}]"""))
  }

  @Test fun zipRoundTripAndEntriesWithPathsAreIgnored() {
    val bytes = ByteArrayOutputStream().also { o ->
      ZipOutputStream(o).use { z ->
        z.putNextEntry(ZipEntry("../evil.json")); z.write("{}".toByteArray()); z.closeEntry()
        z.putNextEntry(ZipEntry("skills.json")); z.write(json().toByteArray()); z.closeEntry()
      }
    }.toByteArray()
    assertEquals("t1", SkillPackCodec.parseAny(bytes).id)
  }

  @Test fun synonymsWidenWordsButNeverNumbers() {
    val set = SkillSet(listOf(SkillPackCodec.parse(json(""","synonyms":[{"terms":["imm","immeuble"]}]"""))))
    val q = set.apply(ParsedQuestion("imm 4", Intent.LIST, listOf(Condition(ColumnRef.ANY, CondOp.CONTAINS, "imm 4"))), "imm 4")
    val any = q.conditions.single { it.op == CondOp.CONTAINS_ANY }
    assertTrue(any.values.containsAll(listOf("imm", "immeuble")))
    assertTrue(q.conditions.any { it.value == "4" && it.op == CondOp.CONTAINS })
    assertFalse(q.conditions.any { it.op == CondOp.CONTAINS_ANY && it.values.any { v -> v.any(Char::isDigit) } })
  }

  @Test fun questionWordsAreRewrittenToTheFieldWord() {
    val set = SkillSet(listOf(SkillPackCodec.parse(json(""","fieldMappings":[{"field":"phone","questionWords":["mobile"]}]"""))))
    val q = set.parse("mobile de Karim Bennani", columns)
    assertTrue(q.show.any { it.field == MeterField.PHONE })
  }

  @Test fun searchRuleAddsAFilter() {
    val set = SkillSet(listOf(SkillPackCodec.parse(json(""","searchRules":[{"id":"mono","anyWords":["mono"],"field":"meter_type","op":"contains","value":"monophas"}]"""))))
    val q = set.parse("mono", columns)
    assertTrue(q.conditions.any { it.column.field == MeterField.METER_TYPE && it.op == CondOp.CONTAINS && it.value == "monophas" })
  }

  @Test fun headerAliasesAreUsedByDetect() {
    val set = SkillSet(listOf(SkillPackCodec.parse(json(""","fieldMappings":[{"field":"meter","headers":["N° CPT"]}]"""))))
    MeterField.extraHeaders = set.headerAliases()
    assertEquals(MeterField.METER, MeterField.detect("N° CPT"))
  }

  @Test fun examplesRun() {
    val pack = SkillPackCodec.parse(json(""","examples":[{"question":"compter par commune","expect":{"intent":"GROUP_COUNT"}},{"question":"compter par commune","expect":{"intent":"DUPLICATES"}}]"""))
    val r = SkillTests.run(pack, columns)
    assertEquals(2, r.size)
    assertFalse(r[1].passed)
  }

  @Test fun storePersistsActivatesKeepsHistory() {
    val store = SkillStore(db)
    store.install(SkillPackCodec.parse(json(version = "1.0")))
    assertFalse(store.list().single().active)
    store.setActive("t1", true)
    store.install(SkillPackCodec.parse(json(version = "1.1")))
    assertTrue(store.list().single().active)
    assertEquals(listOf("1.0"), store.history("t1"))
    try { store.install(SkillPackCodec.parse(json(version = "0.9"))); fail() } catch (_: SkillException) {}
    assertEquals(1, store.activeSet().packs.size)
    store.delete("t1")
    assertTrue(store.list().isEmpty())
  }
}
