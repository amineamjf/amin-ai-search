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

/** Approximate search, match explanations, diagnostics and snapshot comparison, on synthetic rows only. */
class NameMatchTest {
  private lateinit var dir: File
  private lateinit var db: Db
  private lateinit var store: MeterWorkbookStore
  private lateinit var engine: RecordQueryEngine
  private lateinit var answerer: QuestionAnswerer
  private lateinit var parser: QuestionParser

  private val csv = """
    Num Cta Abt;Titulaire;Adresse Liv;Sdm Actu;Agence / Commune;No Tel 1 Cli
    0001234;MOHAMED ALAOUI;HAY SALAM RUE 5 N 12;M-100;SIDI KACEM;0600000011
    0001235;FATIMA ZAHRA BENNANI;LOT ANDALOUS 7;M-101;SIDI KACEM;0600000012
    0001236;YOUSSEF EL IDRISSI;HAY SALAM RUE 9;M-102;ZIRARA;0600000013
    0001237;SAMIRA TAZI;DOUAR LAHRAOUA;M-103;ZIRARA;0600000014
    1234567;KARIM OUAZZANI;RUE DES ORANGERS 3;M-104;SIDI KACEM;0600000015
  """.trimIndent()

  @Before fun setUp() {
    dir = Files.createTempDirectory("nm").toFile()
    db = Db(BundledSQLiteDriver().open(File(dir, "n.db").path))
    store = MeterWorkbookStore(db)
    store.importCsv(File(dir, "n.csv").apply { writeText(csv) }, "test://names")
    engine = RecordQueryEngine(db, store)
    answerer = QuestionAnswerer(engine)
    parser = QuestionParser(engine.columns())
  }

  @After fun tearDown() {
    db.close()
    dir.deleteRecursively()
  }

  private fun ask(q: String) = answerer.answer(parser.parse(q))
  private fun customers(a: Answer): List<String> = when (a) {
    is Answer.Records -> a.page.rows.map { it.valueOf(MeterField.CUSTOMER)!! }
    is Answer.Approximate -> a.result.hits.map { it.record.valueOf(MeterField.CUSTOMER)!! }
    else -> error("unexpected $a")
  }

  @Test fun exactNameIsAnOrdinaryMatch() {
    val a = ask("Mohamed Alaoui")
    assertTrue(a is Answer.Records)
    assertEquals(listOf("MOHAMED ALAOUI"), customers(a))
  }

  @Test fun partialNameAndPartialAddressStillFindTheRecord() {
    assertEquals(listOf("FATIMA ZAHRA BENNANI"), customers(ask("Fatim Benn")))
    assertTrue("MOHAMED ALAOUI" in customers(ask("salam rue 5")))
  }

  @Test fun aTypoGivesApproximateCandidatesNeverExactOnes() {
    val a = ask("Fatima Zahra Benani")
    assertTrue("expected approximate but was $a", a is Answer.Approximate)
    val hit = (a as Answer.Approximate).result.hits.first()
    assertEquals("FATIMA ZAHRA BENNANI", hit.record.valueOf(MeterField.CUSTOMER))
    assertEquals(MatchKind.APPROXIMATE, hit.matches.single().kind)
    assertTrue(hit.score < 1.0 && hit.score > 0.8)
  }

  @Test fun typoInNameAndAddressTogether() {
    val a = ask("Idrissi hay slam")
    assertEquals(listOf("YOUSSEF EL IDRISSI"), customers(a))
    assertTrue(a is Answer.Approximate)
  }

  @Test fun transposedLettersAreOneEdit() {
    assertEquals(1, NameMatch.distance("alaoui", "alaoiu"))
    assertEquals(0, NameMatch.distance("tazi", "tazi"))
  }

  @Test fun noResultStaysNoResult() {
    val a = ask("Zzzzqq Xxxyyy")
    assertTrue(a is Answer.Records)
    assertEquals(0, (a as Answer.Records).page.total)
  }

  @Test fun identifiersAreNeverFuzzy() {
    // 0001234 exists; 0001239 (one digit off) and 123456 (a prefix of another number) must not produce look-alikes.
    val exact = ask("0001234")
    assertEquals(listOf("MOHAMED ALAOUI"), customers(exact))
    val off = ask("0001239")
    assertTrue("a wrong number must not be answered by a similar one: $off", off !is Answer.Approximate)
    assertEquals(0, (off as Answer.Records).page.total)
  }

  @Test fun shortWordsAreNotMatchedBySimilarity() {
    assertEquals(0, NameMatch.allowedEdits(3))
    assertTrue(NameMatch.similarity("ali", "ala") == 0.0)
    assertTrue(NameMatch.similarity("tazi", "tazy") > 0.0)
    assertTrue(NameMatch.similarity("tazi", "tuzy") == 0.0) // two edits in a four-letter word: a different name
  }

  @Test fun differentNamesAreNotMergedBySimilarity() {
    assertTrue(NameMatch.similarity("alaoui", "alami") == 0.0) // two edits in six letters: another surname
    assertTrue(NameMatch.similarity("idrisi", "idrissi") > 0.8)
  }

  @Test fun everyHitIsLabelledApproximate() {
    val a = ask("Samira Tazzi") as Answer.Approximate
    assertTrue(a.result.hits.all { h -> h.matches.all { it.kind == MatchKind.APPROXIMATE } && h.score < 1.0 })
  }

  @Test fun explainerSeparatesExactNormalizedWholeWordAndPartial() {
    val rec = engine.page(RecordFilter(listOf(Condition(ColumnRef.of(MeterField.CUSTOMER), CondOp.CONTAINS, "alaoui")), emptySet()), emptyList(), 0, 5).rows.single()
    fun kind(c: Condition) = MatchExplainer.explain(rec, c)?.kind
    assertEquals(MatchKind.EXACT, kind(Condition(ColumnRef.of(MeterField.CONTRACT), CondOp.EQUALS, "0001234")))
    assertEquals(MatchKind.NORMALIZED, kind(Condition(ColumnRef.of(MeterField.CONTRACT), CondOp.EQUALS, "1234")))
    assertEquals(MatchKind.EXACT, kind(Condition(ColumnRef.of(MeterField.CUSTOMER), CondOp.EQUALS, "mohamed alaoui")))
    assertEquals(MatchKind.WORD, kind(Condition(ColumnRef.ANY, CondOp.CONTAINS, "alaoui mohamed")))
    assertEquals(MatchKind.PARTIAL, kind(Condition(ColumnRef.ANY, CondOp.CONTAINS, "alao")))
    assertEquals(null, kind(Condition(ColumnRef.of(MeterField.CUSTOMER), CondOp.EQUALS, "someone else")))
  }

  @Test fun diagnosticsClassifyAndSummarise() {
    assertEquals(DiagKind.POLICE, Diagnostics.classify("police 14588 sidi kacem"))
    assertEquals(DiagKind.GPS, Diagnostics.classify("near 34.2,-5.7"))
    assertEquals(DiagKind.ADDRESS, Diagnostics.classify("Saada 407"))
    assertEquals(DiagKind.SEARCH, Diagnostics.classify("0001234"))
    val d = Diagnostics(capacity = 3)
    repeat(5) { i -> d.time<Int>(DiagKind.SEARCH, rows = { it }) { i } }
    assertEquals(3, d.entries().size)
    assertEquals(3, d.summary().single().count)
  }

  @Test fun comparisonReportsRepeatedKeysInsteadOfHidingThem() {
    val dup = File(dir, "dup.csv").apply {
      writeText("Num Cta Abt;Titulaire;Sdm Actu\n9001;A;M-1\n9002;B;M-1\n9003;C;M-3\n")
    }
    val a = store.importCsv(dup, "test://dup-a")
    val b = store.importCsv(File(dir, "b.csv").apply { writeText("Num Cta Abt;Titulaire;Sdm Actu\n9001;A;M-1\n9004;D;M-4\n") }, "test://dup-b")
    val r = store.compare(a.importId, b.importId, MeterField.METER)
    assertEquals(1, r.duplicateKeysFirst)
    assertEquals(0, r.duplicateKeysSecond)
    assertEquals(1, r.onlyInSecond)
  }
}
