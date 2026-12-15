package ma.amin.aisearch.data

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import android.util.Xml
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import ma.amin.aisearch.core.data.BuiltinKnowledge
import ma.amin.aisearch.core.data.Gps
import ma.amin.aisearch.core.data.MapData
import ma.amin.aisearch.core.data.Answer
import ma.amin.aisearch.core.data.ColumnInfo
import ma.amin.aisearch.core.data.ColumnView
import ma.amin.aisearch.core.data.PositionFixes
import ma.amin.aisearch.core.data.ColumnRef
import ma.amin.aisearch.core.data.ExportOutcome
import ma.amin.aisearch.core.data.ExportRunner
import ma.amin.aisearch.core.data.ExportSpec
import ma.amin.aisearch.core.data.ExportView
import ma.amin.aisearch.core.data.FileMatchCounts
import ma.amin.aisearch.core.data.ColKind
import ma.amin.aisearch.core.data.ReportColumn
import ma.amin.aisearch.core.data.ReportRow
import ma.amin.aisearch.core.data.ReportSheet
import ma.amin.aisearch.core.data.RemplacementMemory
import ma.amin.aisearch.core.data.ReportXlsx
import ma.amin.aisearch.core.data.toView
import ma.amin.aisearch.core.xlsx.CsvReader
import ma.amin.aisearch.core.xlsx.StructuredXlsxReader
import ma.amin.aisearch.core.xlsx.StructuredXlsxRow
import ma.amin.aisearch.core.data.DuplicateResult
import ma.amin.aisearch.core.data.MeterCompareReport
import ma.amin.aisearch.core.data.MeterExport
import ma.amin.aisearch.core.data.MeterExportLabels
import ma.amin.aisearch.core.data.MeterField
import ma.amin.aisearch.core.data.MeterImportInfo
import ma.amin.aisearch.core.data.MeterImportResult
import ma.amin.aisearch.core.data.MeterRowRecord
import ma.amin.aisearch.core.data.MeterWorkbookStore
import ma.amin.aisearch.core.data.ParsedQuestion
import ma.amin.aisearch.core.data.QuestionAnswerer
import ma.amin.aisearch.core.data.QuestionParser
import ma.amin.aisearch.core.data.RecordFilter
import ma.amin.aisearch.core.data.RecordPage
import ma.amin.aisearch.core.data.RecordQueryEngine
import ma.amin.aisearch.core.data.DiagKind
import ma.amin.aisearch.core.data.Diagnostics
import ma.amin.aisearch.core.data.SearchMemory
import ma.amin.aisearch.core.data.SkillException
import ma.amin.aisearch.core.data.SkillPack
import ma.amin.aisearch.core.data.SkillPackCodec
import ma.amin.aisearch.core.data.SkillPackInfo
import ma.amin.aisearch.core.data.SkillStore
import ma.amin.aisearch.core.data.SkillTestResult
import ma.amin.aisearch.core.data.SkillTests
import ma.amin.aisearch.core.data.SortSpec
import ma.amin.aisearch.core.data.Verdict
import ma.amin.aisearch.core.db.Db
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Why an import was refused before reading (shown with a translated message). */
class ImportRefused(val reason: Reason) : IOException(reason.name) {
  enum class Reason { EMPTY, UNREADABLE, NO_SPACE, UNSUPPORTED }
}

enum class ExportFormat(val mime: String, val extension: String) {
  XLSX("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx"),
  DOCX("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx"),
  PDF("application/pdf", "pdf"),
  CSV("text/csv", "csv"),
}

/** What a saved request produced: the rows written and, for a matched file, the counts. */
data class ExportSaved(val rows: Int, val counts: FileMatchCounts?)

/** What to export: the rows matching [filter] in [sort] order, with [columns] in this order (all columns when empty). */
data class ExportRequest(
  val title: String,
  val filter: RecordFilter,
  val sort: List<SortSpec> = emptyList(),
  val columns: List<ColumnRef> = emptyList(),
  val includeSource: Boolean = true,
  val asCards: Boolean = false,
  /** Rows given explicitly (an answer's records) instead of a filter. */
  val rowIds: List<Long>? = null,
)

/**
 * The app's local database: one SQLite file in noBackupFilesDir (never in a cloud backup), holding copies of the imported
 * workbooks. Originals are read once through the Storage Access Framework and never modified.
 *
 * One connection, used by one coroutine at a time (the mutex), so an import, a search and an export never interleave.
 */
class AminRepository(private val context: Context) {
  init {
    RemplacementMemory.newest = context.getSharedPreferences("report", Context.MODE_PRIVATE).getString("remplacement_newest", "").orEmpty()
  }

  private val mutex = Mutex()
  private var database: Db? = null
  private val databaseFile get() = File(File(context.noBackupFilesDir, "database"), "amin.db")

  /** Imports one XLSX or CSV file. The copy needs free space; the database grows to roughly 10x the file's size. */
  suspend fun import(uri: Uri, onProgress: (rows: Int) -> Unit): MeterImportResult = locked { db ->
    val started = System.nanoTime()
    val name = displayName(uri)
    val job = currentCoroutineContext()
    val kind = formatOf(name, context.contentResolver.getType(uri))
    val temp = File.createTempFile("import-", "." + kind, context.cacheDir)
    try {
      copyToTemp(uri, temp) { job.ensureActive() }
      val store = MeterWorkbookStore(db)
      val result = if (kind == "csv") {
        store.importCsv(temp, sourceKey = uri.toString(), sourceName = name, tick = { job.ensureActive() }, onProgress = onProgress)
      } else {
        store.importXlsx(
          file = temp,
          sourceKey = uri.toString(),
          sourceName = name,
          newParser = { Xml.newPullParser() },
          tick = { job.ensureActive() },
          onProgress = onProgress,
        )
      }
      // Positions corrected in the field are put back on the freshly imported rows.
      runCatching { PositionFixes(db, store).reapply() }
      // One import is one large transaction; fold the write-ahead log back into the database so it does not stay on disk.
      runCatching { db.query("PRAGMA wal_checkpoint(TRUNCATE)") {} }
      diagnostics.add(Diagnostics.Entry(DiagKind.IMPORT, (System.nanoTime() - started) / 1_000_000, result.rowCount, name))
      result
    } finally {
      temp.delete()
    }
  }

  suspend fun imports(): List<MeterImportInfo> = locked { MeterWorkbookStore(it).imports() }

  suspend fun deleteImport(id: Long) = locked {
    MeterWorkbookStore(it).deleteImport(id)
    runCatching { it.query("PRAGMA wal_checkpoint(TRUNCATE)") {} }
    Unit
  }

  /** Every column header of the imported files, for the column settings. */
  suspend fun headers(): List<String> = locked { MeterWorkbookStore(it).columnNames(2000) }

  suspend fun columns(importIds: Set<Long>): List<ColumnInfo> = locked { engine(it).columns(importIds) }

  suspend fun page(filter: RecordFilter, sort: List<SortSpec>, offset: Int, limit: Int): RecordPage =
    locked { engine(it).page(filter, sort, offset, limit) }

  suspend fun rows(ids: List<Long>): List<MeterRowRecord> = locked { MeterWorkbookStore(it).rows(ids) }

  /** Reads a question with the columns of [importIds] and answers it. */
  /** Timings of this session's imports and searches, in memory only (see [Diagnostics]). */
  val diagnostics = Diagnostics()

  suspend fun ask(text: String, importIds: Set<Long>): Answer = locked { db ->
    val started = System.nanoTime()
    val engine = engine(db)
    val columns = engine.columns(importIds)
    val skills = runCatching { SkillStore(db).activeSet() }.getOrNull()
    // The built-in knowledge is always applied, together with the packs the person activated.
    val knowledge = BuiltinKnowledge.skillSet(skills)
    val question = knowledge.parse(text, columns)
    // A question about a term of the glossary is answered from it; anything else searches the records.
    val definition = knowledge.define(text)
    val answer = if (definition != null) Answer.Glossary(question, definition)
    else QuestionAnswerer(engine, SearchMemory(db)).answer(question, importIds)
    val kind = if (answer is Answer.Approximate) DiagKind.FUZZY else Diagnostics.classify(text)
    val rows = when (answer) {
      is Answer.Records -> answer.page.total
      is Answer.Approximate -> answer.result.hits.size
      is Answer.Nearby -> answer.results.size
      is Answer.Count -> answer.count
      else -> 0
    }
    diagnostics.add(Diagnostics.Entry(kind, (System.nanoTime() - started) / 1_000_000, rows))
    answer
  }

  // ---- Map ----
  suspend fun mapMeters(importIds: Set<Long>): MapData.Points = locked { MapData.load(engine(it), importIds) }

  suspend fun record(rowId: Long): MeterRowRecord? = locked { MeterWorkbookStore(it).rows(listOf(rowId)).firstOrNull() }

  // ---- Corrected positions ----
  private fun fixes(db: Db) = PositionFixes(db, MeterWorkbookStore(db))

  suspend fun originalPosition(rowId: Long): PositionFixes.Original? = locked { fixes(it).original(rowId) }

  suspend fun savePosition(rowId: Long, point: Gps.Point): Boolean = locked { fixes(it).save(rowId, point) }

  suspend fun undoPosition(rowId: Long) = locked { fixes(it).undo(rowId) }

  // ---- Nearby meters ----
  /** [withCoordinates] counts every record of the files that has a position, to explain an empty answer. */
  data class NearbyMeters(val found: Gps.Found, val withCoordinates: Int, val beyondRadius: Boolean = false)

  suspend fun nearby(center: Gps.Point, radiusMeters: Double, importIds: Set<Long>): NearbyMeters = locked { db ->
    val engine = engine(db)
    val within = Gps.search(engine, Gps.Query(center, radiusMeters), importIds, limit = 30)
    // Nothing inside the chosen distance: show the closest ones instead of an empty list.
    val beyond = within.total == 0
    NearbyMeters(
      if (beyond) Gps.closest(engine, center, importIds) else within,
      Gps.recordsWithCoordinates(engine, importIds),
      beyond,
    )
  }

  // ---- Skills packs (local terminology) ----
  suspend fun skills(): List<SkillPackInfo> = locked { SkillStore(it).list() }

  /** Reads a JSON/ZIP pack and stores it (inactive until the person activates it). Throws [SkillException] when refused. */
  suspend fun skillImport(uri: Uri): SkillPack = locked { db ->
    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readNBytes(SkillPackCodec.MAX_CHARS + 1) }
      ?: throw SkillException(listOf("cannot read the file"))
    if (bytes.size > SkillPackCodec.MAX_CHARS) throw SkillException(listOf("file too large"))
    val pack = SkillPackCodec.parseAny(bytes)
    SkillStore(db).install(pack)
    pack
  }

  suspend fun skillText(id: String): String? = locked { SkillStore(it).body(id) }

  /** Saves edited pack text (validated first; a refused text changes nothing). */
  suspend fun skillSave(text: String): SkillPack = locked { db ->
    val pack = SkillPackCodec.parse(text)
    val store = SkillStore(db)
    store.install(pack, allowOlder = true)
    MeterField.extraHeaders = BuiltinKnowledge.headerAliases(store.activeSet())
    pack
  }

  suspend fun skillSetActive(id: String, active: Boolean) = locked { db ->
    val store = SkillStore(db)
    store.setActive(id, active)
    MeterField.extraHeaders = BuiltinKnowledge.headerAliases(store.activeSet())
  }

  suspend fun skillDelete(id: String) = locked { db ->
    val store = SkillStore(db)
    store.delete(id)
    MeterField.extraHeaders = BuiltinKnowledge.headerAliases(store.activeSet())
  }

  suspend fun skillTest(id: String, importIds: Set<Long>): List<SkillTestResult> = locked { db ->
    val pack = SkillStore(db).get(id) ?: return@locked emptyList()
    SkillTests.run(pack, engine(db).columns(importIds))
  }

  suspend fun skillExport(id: String, uri: Uri): Boolean = locked { db ->
    val text = SkillStore(db).body(id) ?: return@locked false
    context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } != null
  }

  /** Re-runs an already understood question (for example after the person removed one of its conditions). */
  suspend fun answer(question: ParsedQuestion, importIds: Set<Long>): Answer =
    locked { QuestionAnswerer(engine(it), SearchMemory(it)).answer(question, importIds) }

  /** Remembers, on this phone only, what the person said about [record] for a search; null takes it back. */
  suspend fun remember(memoryKey: String, record: MeterRowRecord, verdict: Verdict?) = locked {
    val memory = SearchMemory(it)
    when (verdict) {
      Verdict.CONFIRMED -> memory.confirm(memoryKey, record)
      Verdict.REJECTED -> memory.reject(memoryKey, record)
      null -> memory.forget(memoryKey, record)
    }
  }

  suspend fun memorySize(): Int = locked { SearchMemory(it).size() }

  suspend fun clearMemory() = locked { SearchMemory(it).clear() }

  suspend fun duplicates(column: ColumnRef, filter: RecordFilter): DuplicateResult = locked { engine(it).duplicates(column, filter) }

  suspend fun compare(first: Long, second: Long, field: MeterField): MeterCompareReport =
    locked { MeterWorkbookStore(it).compare(first, second, field) }

  /** Rows for an export, read in batches so a large export never holds every record in memory at once. */
  private fun exportRows(db: Db, request: ExportRequest, columns: List<ColumnRef>, labels: MeterExportLabels): Pair<Int, Sequence<List<String>>> {
    val engine = engine(db)
    val store = MeterWorkbookStore(db)
    val ids = request.rowIds ?: engine.ids(request.filter, request.sort)
    val rows = sequence {
      for (batch in ids.chunked(500)) {
        for (r in store.rows(batch)) {
          val values = columns.map { engine.valueIn(r, it).orEmpty() }
          yield(if (request.includeSource) listOf(r.sourceName, r.sheetName, r.rowNumber.toString()) + values else values)
        }
      }
    }
    return ids.size to rows
  }

  /** Writes the export to a document the person chose (Storage Access Framework). Returns the number of records written. */
  /**
   * The file is first written completely to a temporary file (the only part that holds the database), then copied to the place the
   * person chose. A failure while building it never touches that destination, and a slow or refused destination never blocks searches.
   */
  suspend fun export(uri: Uri, format: ExportFormat, request: ExportRequest, labels: MeterExportLabels, generatedAt: String): Int {
    val temp = File.createTempFile("export-", "." + format.extension, context.cacheDir)
    try {
      val count = locked { db -> build(db, temp, format, request, labels, generatedAt) }
      deliver(temp, uri)
      return count
    } finally {
      temp.delete()
    }
  }

  /** Copies a finished temporary file to the document the person chose. */
  private suspend fun deliver(temp: File, uri: Uri) = withContext(Dispatchers.IO) {
    val out = try {
      context.contentResolver.openOutputStream(uri, "wt")
    } catch (e: SecurityException) {
      throw IOException("no permission to write to the chosen location", e)
    } catch (e: java.io.FileNotFoundException) {
      throw IOException("the chosen location cannot be written", e)
    } ?: throw IOException("the chosen location cannot be opened for writing")
    out.use { o -> temp.inputStream().use { it.copyTo(o, 1 shl 16) } }
  }

  // ---- Export requests ("export me an Excel with ...") ----

  /** What photos hold: a table (when one has a header naming contracts or meters) or the list of the numbers read on them. */
  class ImageRead(val rows: List<List<String>>, val isTable: Boolean)

  suspend fun readImages(uris: List<Uri>): ImageRead {
    val reader = OcrReader(context)
    val pages = uris.map { reader.read(it) }
    val tables = pages.map { ma.amin.aisearch.core.data.ImageTable.read(it.words) }
    // several photos make one table only when they show the same columns
    if (tables.all { it != null } && tables.map { it!!.first().size }.distinct().size == 1) {
      return ImageRead(listOf(tables.first()!!.first()) + tables.flatMap { it!!.drop(1) }, true)
    }
    val numbers = pages.flatMap { ma.amin.aisearch.core.data.ImageText.candidates(it.lines) }.distinct()
    return ImageRead(ma.amin.aisearch.core.data.ImageText.asTable(numbers), false)
  }

  /** The rows of a file the person attached (its first sheet, or the CSV), as text, for matching its numbers with the database. */
  suspend fun readTable(uri: Uri): List<List<String>> = withContext(Dispatchers.IO) {
    val name = displayName(uri)
    val kind = formatOf(name, context.contentResolver.getType(uri))
    val temp = File.createTempFile("attached-", "." + kind, context.cacheDir)
    try {
      copyToTemp(uri, temp) {}
      val rows = ArrayList<List<String>>()
      fun add(r: StructuredXlsxRow) {
        if (rows.size >= 200_000) return
        val cells = r.cells
        val width = (cells.maxOfOrNull { it.columnIndex } ?: -1) + 1
        val line = MutableList(maxOf(width, cells.size)) { "" }
        cells.forEachIndexed { pos, c -> line[c.columnIndex.takeIf { it >= 0 } ?: pos] = c.value.trim() }
        rows += line
      }
      if (kind == "csv") {
        CsvReader.read(temp) { add(it) }
      } else {
        var first: String? = null
        StructuredXlsxReader.read(
          file = temp, newParser = { Xml.newPullParser() }, maxCells = Int.MAX_VALUE, maxChars = Int.MAX_VALUE, maxTotalChars = Long.MAX_VALUE,
          collectRows = false, limits = StructuredXlsxReader.Limits.LARGE_IMPORT,
          onSheet = { sheet, ordinal -> if (ordinal == 0) first = sheet },
          onRow = { sheet, row -> if (sheet == first) add(row) },
        )
      }
      rows
    } finally {
      temp.delete()
    }
  }

  /** Runs a request far enough to show its preview. Nothing is written. */
  suspend fun prepareExport(spec: ExportSpec, importIds: Set<Long>, attached: List<List<String>>?): ExportView = locked { db ->
    ExportRunner.build(engine(db), MeterWorkbookStore(db), spec, importIds, attached).toView()
  }

  /**
   * Writes the request to the document the person chose, in the format the request named (Excel by default, in the report look).
   * The Excel file is opened again and checked (sheets and rows) before it is handed over.
   */
  suspend fun saveExport(uri: Uri, spec: ExportSpec, importIds: Set<Long>, attached: List<List<String>>?, labels: MeterExportLabels, generatedAt: String): ExportSaved {
    val format = spec.format ?: "xlsx"
    val temp = File.createTempFile("export-", ".$format", context.cacheDir)
    try {
      val saved = locked { db ->
        val outcome = ExportRunner.build(engine(db), MeterWorkbookStore(db), spec, importIds, attached)
        val r = (outcome as? ExportOutcome.Ready)?.result ?: throw IOException("the request cannot be run any more")
        val header = r.plainHeader()
        temp.outputStream().buffered(1 shl 16).use { out ->
          when (format) {
            "csv" -> MeterExport.writeCsvRows(header, r.plainRows(), out)
            "pdf" -> PdfExporter.write(r.title, header, r.rowCount, r.plainRows(), out, labels, generatedAt, header.size > 8)
            "docx" -> MeterExport.writeDocxRows(r.title, header, r.rowCount, r.plainRows(), out, labels, generatedAt, header.size > 7)
            else -> ReportXlsx.write(r.sheets, out)
          }
        }
        if (r.newestDate.isNotEmpty()) {
          RemplacementMemory.newest = r.newestDate
          context.getSharedPreferences("report", Context.MODE_PRIVATE).edit().putString("remplacement_newest", r.newestDate).apply()
        }
        if (format == "xlsx") ReportXlsx.verify(temp, r.sheets) { Xml.newPullParser() }
        ExportSaved(r.rowCount, r.counts)
      }
      deliver(temp, uri)
      return saved
    } finally {
      temp.delete()
    }
  }

  private fun build(db: Db, target: File, format: ExportFormat, request: ExportRequest, labels: MeterExportLabels, generatedAt: String): Int =
    run {
      val engine = engine(db)
      val view = ColumnView.current
      val columns = request.columns.ifEmpty { engine.columns(request.filter.importIds).filter { view.isShown(it.name) }.map { it.ref } }
      val names = columns.map { view.show(it.label.ifBlank { it.field?.key ?: it.nameKey.orEmpty() }) }
      val header = (if (request.includeSource) listOf(labels.file, labels.sheet, labels.row) else emptyList()) + names
      val (count, rows) = exportRows(db, request, columns, labels)
      target.outputStream().buffered(1 shl 16).use { stream ->
        when (format) {
          ExportFormat.XLSX -> ReportXlsx.write(listOf(reportSheet(request.title, header, columns, request.includeSource, count, rows, generatedAt, labels)), stream, labels.rtl)
          ExportFormat.CSV -> MeterExport.writeCsvRows(header, rows, stream)
          ExportFormat.DOCX -> MeterExport.writeDocxRows(request.title, header, count, rows, stream, labels, generatedAt, request.asCards || header.size > 7)
          ExportFormat.PDF -> PdfExporter.write(request.title, header, count, rows, stream, labels, generatedAt, request.asCards || header.size > 8)
        }
      }
      count
    }

  /** The person's own selection of records in the same report look as the files made from a written request. */
  private fun reportSheet(
    title: String, header: List<String>, columns: List<ColumnRef>, includeSource: Boolean, count: Int,
    rows: Sequence<List<String>>, generatedAt: String, labels: MeterExportLabels,
  ): ReportSheet {
    val refs = (if (includeSource) listOf<ColumnRef?>(null, null, null) else emptyList()) + columns
    val report = header.mapIndexed { i, name ->
      val field = refs.getOrNull(i)?.field
      when (field) {
        MeterField.LATITUDE, MeterField.LONGITUDE -> ReportColumn(name, ColKind.COORD, 14, true)
        MeterField.CUSTOMER -> ReportColumn(name, ColKind.TEXT, 28, false)
        MeterField.ADDRESS -> ReportColumn(name, ColKind.TEXT, 38, false)
        else -> ReportColumn(name, ColKind.TEXT, (name.length + 6).coerceIn(14, 30), false)
      }
    }
    return ReportSheet(title, title, report, count, rows.map { ReportRow(it) }, subtitle = "$count ${labels.records}   |   $generatedAt")
  }

  /** A complete copy of the local database (imported copies, learning memory, everything) in the document the person chose. Returns its size in bytes. */
  suspend fun backup(uri: Uri): Long = locked { db ->
    val temp = File(context.cacheDir, "backup-${System.nanoTime()}.db")
    try {
      db.exec("VACUUM INTO '" + temp.absolutePath.replace("'", "''") + "'")
      val out: OutputStream = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("no output stream")
      out.buffered(1 shl 16).use { o -> temp.inputStream().use { it.copyTo(o, 1 shl 16) } }
      temp.length()
    } finally {
      temp.delete()
    }
  }

  /** Final check of the restored database. Only an instrumented test replaces it, to prove the old database comes back when it fails. */
  internal var restoredDatabaseCheck: (Db) -> Boolean = { it.text("PRAGMA quick_check") == "ok" }

  /**
   * Replaces the local database with a backup made by [backup]. The file is checked first (same schema, intact); the current
   * database is kept as `amin.db.before-restore` and put back if anything fails. Returns the number of imported files restored.
   */
  suspend fun restore(uri: Uri): Int = locked { db ->
    val temp = File(context.cacheDir, "restore-${System.nanoTime()}.db")
    try {
      val input = context.contentResolver.openInputStream(uri) ?: throw ImportRefused(ImportRefused.Reason.UNREADABLE)
      input.use { i -> FileOutputStream(temp).use { o -> i.copyTo(o, 1 shl 16) } }
      val check = Db(BundledSQLiteDriver().open(temp.absolutePath))
      val files = try {
        val tables = check.long("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'meter_imports'") ?: 0L
        if (check.long("PRAGMA user_version") != MeterWorkbookStore.SCHEMA_VERSION.toLong() || tables != 1L || check.text("PRAGMA quick_check") != "ok") {
          throw ImportRefused(ImportRefused.Reason.UNSUPPORTED)
        }
        (check.long("SELECT COUNT(*) FROM meter_imports") ?: 0L).toInt()
      } finally {
        check.close()
      }
      // Checkpoint and close before copying: the main DB file must contain every committed WAL page.
      db.exec("PRAGMA wal_checkpoint(TRUNCATE)")
      val file = databaseFile
      val parent = file.parentFile ?: throw IOException("database directory is unavailable")
      parent.mkdirs()
      val rollback = File(parent, "amin.db.before-restore")
      val rollbackTemp = File(parent, "amin.db.before-restore.tmp")
      val staged = File(parent, "amin.db.restore.tmp")
      db.close()
      database = null
      var rollbackReady = false
      try {
        // Never overwrite the last known-good rollback until a fresh copy has completed.
        rollbackTemp.delete()
        file.copyTo(rollbackTemp, overwrite = true)
        if (!rollbackTemp.renameTo(rollback)) {
          rollbackTemp.copyTo(rollback, overwrite = true)
          rollbackTemp.delete()
        }
        rollbackReady = rollback.isFile && rollback.length() > 0L

        File(file.path + "-wal").delete()
        File(file.path + "-shm").delete()

        // Stage beside the live DB so the final rename stays on the same filesystem.
        FileOutputStream(staged).use { output ->
          temp.inputStream().use { input -> input.copyTo(output, 1 shl 16) }
          output.fd.sync()
        }
        if (!staged.renameTo(file)) {
          staged.copyTo(file, overwrite = true)
          staged.delete()
        }

        val restored = openDatabase()
        if (!restoredDatabaseCheck(restored)) {
          throw ImportRefused(ImportRefused.Reason.UNSUPPORTED)
        }
      } catch (failure: Throwable) {
        // A failure while opening/initialising the restored DB is just as important as a copy failure.
        runCatching { database?.close() }
        database = null
        File(file.path + "-wal").delete()
        File(file.path + "-shm").delete()
        try {
          if (rollbackReady) rollback.copyTo(file, overwrite = true)
          openDatabase()
        } catch (recovery: Throwable) {
          failure.addSuppressed(recovery)
        }
        throw failure
      } finally {
        rollbackTemp.delete()
        staged.delete()
      }
      files
    } finally {
      temp.delete()
    }
  }

  /** Free bytes where the database lives. */
  fun freeBytes(): Long = runCatching { StatFs(context.noBackupFilesDir.path).availableBytes }.getOrDefault(Long.MAX_VALUE)

  private fun engine(db: Db) = RecordQueryEngine(db, MeterWorkbookStore(db), ColumnView.current.notSearched)

  private suspend fun <T> locked(block: suspend (Db) -> T): T = withContext(Dispatchers.IO) {
    mutex.withLock { block(openDatabase()) }
  }

  private fun openDatabase(): Db {
    database?.let { return it }
    val file = databaseFile
    file.parentFile?.mkdirs()
    val db = Db(BundledSQLiteDriver().open(file.absolutePath))
    // WAL: searches stay fast and a crash mid-import rolls back cleanly. NORMAL sync is safe with WAL and much faster.
    runCatching { db.query("PRAGMA journal_mode=WAL") {} }
    runCatching { db.exec("PRAGMA synchronous=NORMAL") }
    runCatching { db.exec("PRAGMA cache_size=-16000") }
    runCatching { db.exec("PRAGMA temp_store=FILE") }
    MeterWorkbookStore(db).ensureSchema()
    runCatching {
      val skills = SkillStore(db)
      skills.ensure()
      MeterField.extraHeaders = BuiltinKnowledge.headerAliases(skills.activeSet())
    }
    database = db
    return db
  }

  private fun formatOf(name: String, mime: String?): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return when {
      ext in setOf("csv", "tsv", "txt") -> "csv"
      ext in setOf("xlsx", "xlsm") -> "xlsx"
      mime != null && (mime.contains("csv") || mime.startsWith("text/")) -> "csv"
      ext == "xls" -> throw ImportRefused(ImportRefused.Reason.UNSUPPORTED)
      else -> "xlsx"
    }
  }

  private fun displayName(uri: Uri): String {
    val projection = arrayOf(OpenableColumns.DISPLAY_NAME)
    return runCatching {
      context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
      }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "workbook.xlsx"
  }

  private fun sizeOf(uri: Uri): Long? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
      if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
    }
  }.getOrNull()

  private fun copyToTemp(uri: Uri, destination: File, tick: () -> Unit) {
    // The copy plus the database it becomes need room: refuse early instead of filling the phone halfway through.
    val size = sizeOf(uri)
    if (size != null && size > 0 && freeBytes() < size * 12 + 64L * 1024 * 1024) throw ImportRefused(ImportRefused.Reason.NO_SPACE)
    val input = try {
      context.contentResolver.openInputStream(uri)
    } catch (e: Exception) {
      null
    } ?: throw ImportRefused(ImportRefused.Reason.UNREADABLE)
    input.use { source ->
      FileOutputStream(destination).use { output ->
        val buffer = ByteArray(256 * 1024)
        while (true) {
          val count = source.read(buffer)
          if (count < 0) break
          try {
            output.write(buffer, 0, count)
          } catch (e: IOException) {
            throw ImportRefused(ImportRefused.Reason.NO_SPACE)
          }
          tick()
        }
      }
    }
    if (destination.length() == 0L) throw ImportRefused(ImportRefused.Reason.EMPTY)
  }
}
