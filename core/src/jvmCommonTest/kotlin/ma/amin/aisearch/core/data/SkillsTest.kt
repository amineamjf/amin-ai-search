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
    val q = set.widen(ParsedQuestion("imm 4", Intent.LIST, listOf(Condition(ColumnRef.ANY, CondOp.CONTAINS, "imm 4"))))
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

  private fun pack(extra: String, id: String = "t1", version: String = "1.0") = SkillPackCodec.parse(json(extra, id, version))

  @Test fun thePromptExampleIsAValidPackAndPassesItsOwnTests() {
    val p = SkillPackCodec.parse(SkillPrompt.EXAMPLE)
    val failed = SkillTests.run(p, columns).filter { !it.passed }
    assertTrue(failed.joinToString { it.example.question + ": " + it.problems }, failed.isEmpty())
    assertEquals(p, SkillPackCodec.parse(SkillPackCodec.toJson(p)))
  }

  @Test fun thePromptCarriesColumnTitlesButNoRecords() {
    val text = SkillPrompt.build(columns.map { it.name })
    assertTrue("Adresse" in text)
    for (value in listOf("Karim", "000201", "K-2001", "0611223344", "HAY SALAM")) assertFalse(value, value in text)
  }

  @Test fun aPackPastedWithFencesIsRead() {
    val pasted = "Here is your pack:\n```json\n" + json() + "\n```\nTell me if you want more."
    assertEquals("t1", SkillPackCodec.parse(SkillPackCodec.extract(pasted)).id)
  }

  @Test fun nothingImportedIsUsedBeforeApproval() {
    val store = SkillStore(db)
    store.propose(pack(""","synonyms":[{"terms":["imm","immeuble"]}]"""))
    assertEquals(1, store.pending().size)
    assertTrue(store.list().isEmpty())
    assertTrue(store.activeSet().isEmpty)
    store.approve("t1", activate = false)
    assertTrue(store.pending().isEmpty())
    assertFalse(store.list().single().active)
  }

  @Test fun anUpdateOfAnActivePackWaitsForApprovalAndCanBeRolledBack() {
    val store = SkillStore(db)
    store.propose(pack(""","synonyms":[{"terms":["imm","immeuble"]}]"""))
    store.approve("t1", activate = true)
    store.propose(pack(""","synonyms":[{"terms":["res","residence"]}]""", version = "1.1"))
    assertEquals("1.0", store.activeSet().packs.single().version)
    store.approve("t1", activate = false)
    assertEquals("1.1", store.activeSet().packs.single().version)
    store.restore(store.versions("t1").single { it.version == "1.0" })
    assertEquals("1.0", store.activeSet().packs.single().version)
    assertEquals(listOf("imm", "immeuble"), store.activeSet().packs.single().synonyms.single().terms)
  }

  @Test fun aRejectedProposalChangesNothing() {
    val store = SkillStore(db)
    store.propose(pack(""))
    store.reject("t1")
    assertTrue(store.pending().isEmpty())
    assertTrue(store.list().isEmpty())
    assertTrue(store.versions("t1").isEmpty())
  }

  @Test fun expressionsOfSeveralWordsTriggerRulesInFourLanguages() {
    val set = SkillSet(listOf(pack(""","searchRules":[{"anyWords":["أحادي الطور","طور واحد","courant monophasé","single phase"],"field":"meter_type","op":"contains","value":"monophas"}]""")))
    for (q in listOf("العدادات أحادي الطور", "عطيني طور واحد", "les compteurs courant monophasé", "single phase meters")) {
      val parsed = set.parse(q, columns)
      assertTrue(q, parsed.conditions.any { it.column.field == MeterField.METER_TYPE && it.value == "monophas" })
      assertEquals(q, 1, parsed.conditions.size)
    }
  }

  @Test fun intentAndQuestionWordsOfSeveralWords() {
    val set = SkillSet(listOf(pack(""","intentWords":[{"intent":"COUNT","words":["قداش من"]}],"fieldMappings":[{"field":"phone","questionWords":["numero gsm"]}]""")))
    assertEquals(Intent.COUNT, set.parse("قداش من عداد", columns).intent)
    assertTrue(set.parse("numero gsm de Karim Bennani", columns).show.any { it.field == MeterField.PHONE })
  }

  @Test fun definitionsAnswerOnlyForExactGlossaryTerms() {
    val set = SkillSet(listOf(pack(""","glossary":[{"term":"disjoncteur","definition":"Coupe le courant.","equivalents":["ديجونكتور","breaker"]}]""")))
    for (q in listOf("ما معنى ديجونكتور؟", "شنو هو disjoncteur", "c'est quoi un disjoncteur ?", "what is breaker")) {
      assertEquals(q, "disjoncteur", set.define(q)?.entry?.term)
    }
    assertEquals(null, set.define("what is the phone of Karim Bennani"))
    assertEquals(null, set.define("disjoncteur"))
  }

  @Test fun exactNumbersStayExactWithAPackActive() {
    val set = SkillSet(listOf(pack(""","synonyms":[{"terms":["imm","immeuble"]}]""")))
    val q = set.parse("000201", columns)
    assertTrue(q.conditions.all { it.op == CondOp.EQUALS && it.value == "000201" })
  }

  @Test fun longNumbersInAPackAreFlagged() {
    assertEquals(listOf("0611223344"), pack(""","description":"call 0611223344"""").suspiciousNumbers())
    assertTrue(SkillPackCodec.parse(SkillPrompt.EXAMPLE).suspiciousNumbers().isEmpty())
  }
}
