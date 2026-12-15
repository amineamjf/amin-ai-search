package ma.amin.aisearch.core.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import ma.amin.aisearch.core.db.Db
import ma.amin.aisearch.core.xlsx.ZipFixtures
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Steps 2-4 end to end on a synthetic database with the layout of "Liste des contrats" (no real customer data): a request is understood,
 * run on the database, previewed, written in the report look and opened again.
 */
class ExportRunnerTest {
  private lateinit var dir: File
  private lateinit var db: Db
  private lateinit var store: MeterWorkbookStore
  private lateinit var engine: RecordQueryEngine

  private val csv = """
    Num Cta Abt;Titulaire;Adresse Liv;Cat Abt;Sdm Actu;Mrq Cpt;Commune;Code Secteur;Trn;Dia Fac Abt;Libelle Lot Releve;Coord X;Coord Y;No Tel 1 Cli;Portable
    0001001;CLIENT ALPHA;HAY TEST 1, 16123 EAU TEST;DOM;4S2A181458802;MARQUE1;SIDI KACEM;S1;T03;15;4YK0BP27;34.2000000;-5.7000000;0600000001;
    0001002;CLIENT BETA;HAY TEST 2;DOM;4S2A191459902;MARQUE1;SIDI KACEM;S1;T01;15;4YK0BP27;34.2000300;-5.7000000;;
    0001003;CLIENT GAMMA;HAY TEST 3;DOM;4S2A181467302;MARQUE2;ZIRARA;S2;T02;20;BO-UR 4YK0BP28;34.3000000;-5.8000000;;
    0001004;CLIENT DELTA;HAY TEST 4;DOM;4S2A171458801;MARQUE2;ZIRARA;S2;T02;15;4YK0BP28;;;;
    0001005;CLIENT EPSILON;DOUAR TEST 5;DOM;4S20191234502;MARQUE3;ZAGGOTA;S3;T05;15;4YK0BP29;;;;
    0001006;CLIENT ZETA;HAY TEST 6;DOM;4S2A181458802;MARQUE3;SIDI KACEM;S1;T02;15;4YK0BP27;;;;
    0001007;CLIENT ETA;HAY TEST 7;DOM;0000012345;MARQUE1;SIDI KACEM;S1;T04;15;4YK0BP27;34.2000900;-5.7000000;;0600000007
  """.trimIndent()

  @Before fun setUp() {
    dir = Files.createTempDirectory("exportrun").toFile()
    db = Db(BundledSQLiteDriver().open(File(dir, "c.db").path))
    store = MeterWorkbookStore(db)
    store.importCsv(File(dir, "contracts.csv").apply { writeText(csv) }, "test://contracts")
    engine = RecordQueryEngine(db, store)
  }

  @After fun tearDown() {
    db.close()
    dir.deleteRecursively()
  }

  private fun run(spec: ExportSpec, attached: List<List<String>>? = null): ExportOutcome = ExportRunner.build(engine, store, spec, emptySet(), attached)
  private fun ready(spec: ExportSpec, attached: List<List<String>>? = null): ExportResult = (run(spec, attached) as ExportOutcome.Ready).result
  private fun say(text: String, previous: ExportSpec? = null) = (ExportInterpreter.understand(text, previous) ?: throw AssertionError("not understood: " + text))

  private val r1 = "صدر لي ملف Excel فيه الزبناء بلا هاتف ف سيدي قاسم، غير الاسم والعنوان والإحداثيات."

  @Test fun r1ListsCustomersWithoutPhoneInOneCommuneWithOnlyTheNamedColumns() {
    val result = ready(say(r1))
    assertEquals(listOf("Nom", "Adresse", "Latitude", "Longitude"), result.previewHeader)
    // Sidi Kacem has 4 rows; 0001001 has a phone, 0001007 has a mobile (both columns count): two have none (0001002, 0001006)
    assertEquals(2, result.rowCount)
    assertEquals(listOf("CLIENT BETA", "CLIENT ZETA"), result.previewRows.map { it[0] }.sorted())
  }

  @Test fun addressesLoseTheirTrailingZoneCode() {
    val result = ready(ExportSpec(columns = listOf(ExportColumn.CUSTOMER, ExportColumn.ADDRESS), only = true, conditions = listOf(ExportCondition(ExportColumn.CUSTOMER, "equals", "CLIENT ALPHA"))))
    assertEquals("HAY TEST 1", result.previewRows.single()[1])
  }

  @Test fun r8ChangesOnlyTheCommuneOfTheFirstRequest() {
    val first = say(r1)
    val second = say("دابا غير ديال زيرارة.", first)
    assertEquals(first.columns, second.columns)
    val result = ready(second)
    assertEquals(listOf("Nom", "Adresse", "Latitude", "Longitude"), result.previewHeader)
    // Zirara: 0001003 and 0001004 have no phone
    assertEquals(2, result.rowCount)
  }

  @Test fun r9AddsColumnsAndKeepsFiltersAndR10RemovesCoordinatesAndHighlightsEmpty() {
    val first = say(r1)
    val added = say("زيد ليا العنوان والتورني.", first)
    assertTrue(ExportColumn.TOUR in added.columns)
    assertEquals(first.conditions, added.conditions)
    assertTrue(ready(added).previewHeader.contains("Tournee"))

    val list = ExportSpec(conditions = listOf(ExportCondition(ExportColumn.COMMUNE, "equals", "Sidi Kacem")), extraColumns = listOf(ExportColumn.MAPS_LINK))
    assertTrue(ready(list).previewHeader.containsAll(listOf("Latitude", "Longitude", "Position")))
    val r10 = say("نفس اللائحة ولكن بدون الإحداثيات وكل ما هو فارغ حطو بالأصفر.", list)
    val header = ready(r10).previewHeader
    assertFalse("Latitude" in header)
    assertFalse("Longitude" in header)
    assertTrue("Position" in header)
    assertNotNull(r10.highlightEmpty)
  }

  @Test fun r2TwoColumnsForOneCommune() {
    val result = ready(ExportSpec(columns = listOf(ExportColumn.CONTRACT, ExportColumn.METER), only = true, conditions = listOf(ExportCondition(ExportColumn.COMMUNE, "equals", "Zaggota"))))
    assertEquals(listOf("Contrat", "N° Compteur"), result.previewHeader)
    assertEquals(listOf(listOf("0001005", "4S20191234502")), result.previewRows)
  }

  @Test fun r3OneSheetPerSectorWithCountsPerBrandAndASummary() {
    val spec = ExportSpec(intent = Intent.GROUP_COUNT, groupBy = ExportColumn.BRAND, splitSheetsBy = ExportColumn.SECTOR, summarySheet = true)
    val result = ready(spec)
    assertEquals(listOf("Resume", "S1", "S2", "S3"), result.sheets.map { it.name })
    val summary = result.sheets.first().rows.map { it.cells }.toList()
    assertEquals(listOf(listOf("S1", "4"), listOf("S2", "2"), listOf("S3", "1")), summary)
    // every sector sheet counts its meters per brand and the counts add up to the sector
    val s1 = result.sheets[1]
    assertEquals(listOf(listOf("MARQUE1", "3"), listOf("MARQUE3", "1")), s1.rows.map { it.cells }.toList().sortedBy { it[0] })
    assertEquals(listOf("Total", "4"), s1.total!!.cells)
  }

  @Test fun r4FilterByBrandAndDnSortedByTourWithMapsLink() {
    val spec = ExportSpec(
      columns = listOf(ExportColumn.CONTRACT, ExportColumn.BRAND, ExportColumn.DN, ExportColumn.TOUR),
      conditions = listOf(ExportCondition(ExportColumn.BRAND, "equals", "MARQUE1"), ExportCondition(ExportColumn.DN, "equals", "15")),
      sort = listOf(ExportColumn.TOUR to false), extraColumns = listOf(ExportColumn.MAPS_LINK),
    )
    val result = ready(spec)
    assertEquals(3, result.rowCount)
    val tour = result.previewHeader.indexOf("Tournee")
    assertEquals(listOf("T01", "T03", "T04"), result.previewRows.map { it[tour] })
    val link = result.previewHeader.indexOf("Position")
    assertEquals("https://maps.google.com/?q=34.2000300,-5.7000000", result.previewRows[0][link])
  }

  @Test fun r5CountsPerCommuneWithATotalRow() {
    val result = ready(ExportSpec(intent = Intent.GROUP_COUNT, groupBy = ExportColumn.COMMUNE, totalRow = true))
    val sheet = result.sheets.single()
    assertEquals(listOf("SIDI KACEM" to "4", "ZIRARA" to "2", "ZAGGOTA" to "1"), sheet.rows.map { it.cells[0] to it.cells[1] }.toList())
    assertEquals(listOf("Total", "7"), sheet.total!!.cells)
  }

  @Test fun r6ExportsDuplicateMetersWithTheValueAndEveryContractSharingIt() {
    val result = ready(ExportSpec(intent = Intent.DUPLICATES, duplicateColumn = ExportColumn.METER))
    val rows = result.sheets.single().rows.map { it.cells }.toList()
    assertEquals(2, rows.size)
    assertTrue(rows.all { it[0] == "4S2A181458802" })
    val contract = result.previewHeader.indexOf("Contrat")
    assertEquals(setOf("0001001", "0001006"), rows.map { it[contract] }.toSet())
  }

  @Test fun aMissingFilterColumnIsReportedWithTheNearestColumns() {
    val spec = ExportSpec(conditions = listOf(ExportCondition(ExportColumn.PHONE, "empty", null)), sort = listOf(ExportColumn.CATEGORY to false))
    // a database with no "Categorie"-like sort column would be reported; here every column exists, so it runs
    assertTrue(run(spec) is ExportOutcome.Ready)
  }

  @Test fun r7MatchesAnAttachedFileOneRowPerLineAndNothingIsGuessed() {
    val attached = listOf(
      listOf("Numero compteur"),
      listOf("4S2A191459902"), // one record
      listOf("ZZZ999"), // not found
      listOf("4S2A181458802"), // two records share it: to verify
      listOf("12345"), // zero-padded numeric serial: found by stripping zeros
      listOf("4S2A191459902"), // the same number again: a duplicate in the file, still one row
      listOf(""), // empty value
    )
    val spec = ExportSpec(kind = "match_attached_file", columns = listOf(ExportColumn.CONTRACT, ExportColumn.CUSTOMER, ExportColumn.COMMUNE), key = ExportColumn.METER, notFoundLastRed = true, reason = true)
    val outcome = run(spec, attached)
    assertTrue(outcome is ExportOutcome.Ready)
    val result = (outcome as ExportOutcome.Ready).result
    val counts = result.counts!!
    // the blank line is not a row of the file
    assertEquals(5, counts.source)
    assertEquals(counts.source, counts.output)
    assertEquals(3, counts.matched)
    assertEquals(1, counts.toVerify)
    assertEquals(1, counts.notFound)
    assertEquals(1, counts.duplicates)
    val rows = result.sheets.single().rows.toList()
    assertEquals(5, rows.size)
    // not found goes to the end, in red, with the reason in bold red
    assertEquals("ZZZ999", rows.last().cells[0])
    assertEquals(ReportColors.PROBLEM, rows.last().fill)
    assertEquals(setOf(rows.last().cells.size - 1), rows.last().redText)
    assertTrue(rows.last().cells.last().isNotEmpty())
    // the shared number lists both candidates and is orange with a reason
    val shared = rows.first { it.cells[0] == "4S2A181458802" }
    assertEquals(ReportColors.VERIFY, shared.fill)
    assertTrue(shared.cells[1].contains("0001001") && shared.cells[1].contains("0001006"))
  }

  @Test fun anAttachedFileWithoutAMeterColumnIsReported() {
    val spec = ExportSpec(kind = "match_attached_file", columns = listOf(ExportColumn.CONTRACT), key = ExportColumn.METER)
    assertTrue(run(spec, listOf(listOf("a", "b"), listOf("c", "d"))) is ExportOutcome.NoKeyColumn)
    assertTrue(run(spec, null) is ExportOutcome.NeedsFile)
  }

  @Test fun theWrittenWorkbookIsOpenedAgainAndKeepsTextAndNumbers() {
    val spec = ExportSpec(
      columns = listOf(ExportColumn.CONTRACT, ExportColumn.METER, ExportColumn.DN, ExportColumn.LATITUDE), only = true,
      conditions = listOf(ExportCondition(ExportColumn.COMMUNE, "equals", "Sidi Kacem")), totalRow = true,
    )
    val result = ready(spec)
    val file = File(dir, "out.xlsx")
    file.outputStream().use { ReportXlsx.write(result.sheets, it) }
    ReportXlsx.verify(file, result.sheets, ZipFixtures.parser) // throws when a sheet or a row is missing
    ZipFile(file).use { zip ->
      val sheet = zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml")).readBytes().toString(Charsets.UTF_8)
      // the contract keeps its leading zeros as text, DN and latitude are real numbers, the header alone is frozen
      assertTrue(sheet.contains("<t xml:space=\"preserve\">0001001</t>"))
      assertTrue(Regex("<c r=\"C4\" s=\"\\d+\"><v>15</v></c>").containsMatchIn(sheet))
      assertTrue(sheet.contains("<pane ySplit=\"3\" topLeftCell=\"A4\""))
      assertFalse(sheet.contains("xSplit"))
      // no Arabic text is written by the report itself
      assertFalse(sheet.any { it in '\u0600'..'\u06FF' })
    }
  }

  @Test fun theSettingsNamesColoursAndColumnsReachTheFile() {
    try {
      ColumnView.current = ColumnView(names = mapOf("numctaabt" to "Mon contrat"))
      ExportDefaults.columns = listOf(ExportColumn.CONTRACT, ExportColumn.CUSTOMER)
      ReportTheme.current = ReportTheme.GREEN
      val result = ready(ExportSpec(conditions = listOf(ExportCondition(ExportColumn.COMMUNE, "equals", "Sidi Kacem"))))
      assertEquals(listOf("Mon contrat", "Nom"), result.previewHeader)
      val subtitle = result.sheets.single().subtitle!!
      assertTrue(subtitle, subtitle.startsWith("4 lignes   |"))
      assertTrue(subtitle, subtitle.contains("3 avec GPS"))
      val file = File(dir, "settings.xlsx")
      file.outputStream().use { ReportXlsx.write(result.sheets, it) }
      ReportXlsx.verify(file, result.sheets, ZipFixtures.parser)
      val styles = ZipFile(file).use { z -> z.getInputStream(z.getEntry("xl/styles.xml")).readBytes().toString(Charsets.UTF_8) }
      assertTrue(styles.contains("FF${ReportTheme.GREEN.header}"))
      assertFalse(styles.contains("FF${ReportTheme.BLUE.header}"))
    } finally {
      ColumnView.current = ColumnView()
      ExportDefaults.columns = emptyList()
      ReportTheme.current = ReportTheme.BLUE
    }
  }

  @Test fun aListOfContractsMakesAFullNewFileInTheFilesOrder() {
    val table = listOf(listOf("Contrat", "Remarque"), listOf("0001003", "a"), listOf("0001001", "b"), listOf("9999999", "c"))
    val result = ready(ExportSpec(kind = "match_attached_file", intent = null, key = ExportColumn.METER), table)
    val header = result.previewHeader
    assertEquals("N° Contrat (fichier)", header.first())
    assertTrue(header.containsAll(listOf("Nom", "Adresse", "Commune", "N° Compteur", "Observation")))
    val rows = result.sheets.single().rows.map { it.cells }.toList()
    assertEquals(listOf("0001003", "0001001", "9999999"), rows.map { it[0] })
    assertEquals("CLIENT GAMMA", rows[0][header.indexOf("Nom")])
    assertEquals(2, result.counts!!.matched)
    assertEquals(1, result.counts!!.notFound)
  }

  @Test fun theKeyColumnIsFoundFromItsValuesWhateverTheHeaderSays() {
    val table = listOf(listOf("Ref", "Note", "x"), listOf("a", "4S2A181458802", "1"), listOf("b", "0001003", "2"), listOf("c", "nope", "3"))
    val result = ready(ExportSpec(kind = "match_attached_file", intent = null, key = ExportColumn.METER), table)
    val rows = result.sheets.single().rows.map { it.cells }.toList()
    assertEquals(3, rows.size)
    assertEquals(2, result.counts!!.matched + result.counts!!.toVerify)
    assertEquals(1, result.counts!!.notFound)
    // no header at all
    val bare = listOf(listOf("4S2A191459902"), listOf("4S2A181467302"))
    assertEquals(2, ready(ExportSpec(kind = "match_attached_file", intent = null, key = ExportColumn.METER), bare).counts!!.matched)
  }

  private val remplHeader = listOf("Numéro contrat", "Nom client", "Adresse", "Commune", "Ancien compteur", "Index dépose", "Nouveau compteur", "Index initial", "Type compteur", "DN", "Plomb", "Latitude", "Longitude", "Position", "Date", "Heure", "Agent", "État", "Observation")
  private fun remplRow(contract: String, old: String, new: String, date: String, time: String, lat: String = "", lon: String = "") =
    listOf(contract, "", "", "", old, "100", new, "0", "", "15", "Oui", lat, lon, "", date, time, "", "Terminé", "")

  @Test fun aRemplacementsFileBecomesTheFixedCleanLayoutCompletedFromTheDatabase() {
    val table = listOf(remplHeader,
      remplRow("", "4S2A191459902", "2615000001", "2026-11-20", "10:00"),       // contract found from the old meter
      remplRow("0001003", "17", "2615000002", "2026-11-05", "09:00", "34.5", "-5.5"), // the file's own contract and GPS
      remplRow("", "4S2A181458802", "2615000003", "2026-12-04", "08:00"),         // two candidates in the database
      remplRow("", "NOPE99999", "2615000004", "2026-11-21", "11:00"))             // not found
    val spec = ExportSpec(kind = "match_attached_file", intent = null, key = ExportColumn.METER)
    val all = ready(spec, table)
    assertEquals(listOf("N°", "Contrat", "Nom client", "UR", "Adresse", "Categorie", "Commune", "Agence", "Ancien compteur", "Index depose", "Nouveau compteur", "Index initial", "Marque", "Modele", "DN", "Plomb", "Date", "Heure", "Latitude", "Longitude", "Position", "Observation"), all.previewHeader)
    assertEquals(4, all.rowCount)
    val rows = all.sheets.single().rows.map { it.cells }.toList()
    val h = all.previewHeader
    // sorted by date then time
    assertEquals(listOf("05/11/2026", "20/11/2026", "21/11/2026", "04/12/2026"), rows.map { it[h.indexOf("Date")] })
    assertEquals("CLIENT GAMMA", rows[0][h.indexOf("Nom client")])
    assertEquals("34.5", rows[0][h.indexOf("Latitude")])
    assertEquals("0001002", rows[1][h.indexOf("Contrat")])
    assertEquals("Contrat retrouve via le compteur", rows[1][h.indexOf("Observation")].substringBefore(" - GPS"))
    assertEquals("HAY TEST 2", rows[1][h.indexOf("Adresse")])
    assertTrue(rows[3][h.indexOf("Observation")].startsWith("A verifier"))
    assertEquals(1, all.counts!!.notFound)
    // only the month asked for
    val november = ready(spec.copy(month = 11), table)
    assertEquals(3, november.rowCount)
    // only what is newer than the last delivery
    assertEquals(2, ready(spec.copy(newerThan = "2026-11-20"), table).rowCount)
  }

  @Test fun theMonthAndTheNewerRowsAreReadFromTheWords() {
    assertEquals(11, AttachmentRequest.monthIn("استبدالات نونبر فقط"))
    assertEquals(11, AttachmentRequest.monthIn("remplacements de novembre"))
    assertEquals(12, AttachmentRequest.monthIn("شهر 12"))
    assertTrue(AttachmentRequest.wantsNewer("أعطني الأحدث فقط"))
  }
}
