package ma.amin.aisearch.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ma.amin.aisearch.core.data.AttachmentRequest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import ma.amin.aisearch.AminApp
import ma.amin.aisearch.R
import ma.amin.aisearch.core.data.Gps
import ma.amin.aisearch.core.data.MapData
import ma.amin.aisearch.data.LocationFinder
import ma.amin.aisearch.data.LocationFix
import ma.amin.aisearch.core.data.SkillException
import ma.amin.aisearch.core.data.SkillPackInfo
import ma.amin.aisearch.core.data.Answer
import ma.amin.aisearch.core.data.ColumnInfo
import ma.amin.aisearch.core.data.ColumnRef
import ma.amin.aisearch.core.data.CondOp
import ma.amin.aisearch.core.data.Condition
import ma.amin.aisearch.core.data.DuplicateResult
import ma.amin.aisearch.core.data.ExportInterpreter
import ma.amin.aisearch.core.data.ExportColumn
import ma.amin.aisearch.core.data.ExportSpec
import ma.amin.aisearch.core.data.ExportView
import ma.amin.aisearch.core.data.MeterCompareReport
import ma.amin.aisearch.core.data.MeterExportLabels
import ma.amin.aisearch.core.data.MeterField
import ma.amin.aisearch.core.data.MeterImportInfo
import ma.amin.aisearch.core.data.MeterRowRecord
import ma.amin.aisearch.core.data.ParsedQuestion
import ma.amin.aisearch.core.data.RecordFilter
import ma.amin.aisearch.core.data.SortSpec
import ma.amin.aisearch.core.data.Verdict
import ma.amin.aisearch.data.ExportFormat
import ma.amin.aisearch.data.ExportRequest
import ma.amin.aisearch.data.ImportState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Tab { ASK, DATA, FILES, TOOLS }

enum class ViewMode { TABLE, CARDS }

/** One question and its answer in the Ask tab. */
data class ChatEntry(
  val id: Long,
  val text: String,
  val answer: Answer? = null,
  val loading: Boolean = true,
  val failed: Boolean = false,
  /** What the person said about this answer's records, by row id. */
  val verdicts: Map<Long, Verdict> = emptyMap(),
  /** Set when the message was an export request: what was understood, its preview, and what happened when saving. */
  val export: ExportCard? = null,
  /** Why a photo or file gave nothing (a string resource). */
  val problem: Int? = null,
)

/** An export request in the chat. [view] is null while the preview is being prepared. */
data class ExportCard(
  val spec: ExportSpec,
  val view: ExportView? = null,
  /** The message went back to the previous version of the request ("annule"). */
  val undone: Boolean = false,
  val saving: Boolean = false,
  val savedRows: Int? = null,
  /** The attached table of this card (with the person's corrections): what is previewed and saved. */
  val rows: List<List<String>>? = null,
  /** The attached file had this many lines (a request about a file the person attaches). */
  val fileLines: Int? = null,
)

data class DataView(
  val conditions: List<Condition> = emptyList(),
  val sort: List<SortSpec> = emptyList(),
  /** Visible columns in order; empty = all columns of the selected files. */
  val visible: List<ColumnRef> = emptyList(),
  val rows: List<MeterRowRecord> = emptyList(),
  val total: Int = 0,
  val loading: Boolean = false,
  val mode: ViewMode = ViewMode.TABLE,
  /** The question typed in the data tab's search box, as understood. */
  val understood: ParsedQuestion? = null,
)

/** A short message for the snackbar: a string resource plus arguments. */
data class UiMessage(val res: Int, val args: List<Any> = emptyList(), val id: Long = System.nanoTime())

enum class NearbyPhase { BROWSE, LOCATING, READY, DENIED, LOCATION_OFF, NO_FIX, FAILED }

/** The "nearby meters" screen. The position stays in memory only; it is never written anywhere. */
data class NearbyState(
  val phase: NearbyPhase = NearbyPhase.LOCATING,
  val fix: LocationFix? = null,
  /** True while a better position may still arrive. */
  val refining: Boolean = false,
  /** The person allowed only the approximate location. */
  val coarseOnly: Boolean = false,
  val radius: Int = 100,
  /** Nothing was inside the radius: [results] are the closest ones, farther away. */
  val beyondRadius: Boolean = false,
  val results: List<Gps.Nearby> = emptyList(),
  val total: Int = 0,
  val withCoordinates: Int = 0,
  /** False until the database has answered for this position and radius. */
  val searched: Boolean = false,
)

data class UiState(
  val tab: Tab = Tab.ASK,
  val imports: List<MeterImportInfo> = emptyList(),
  /** Files the questions and tables look at; empty = all. */
  val selected: Set<Long> = emptySet(),
  val columns: List<ColumnInfo> = emptyList(),
  val chat: List<ChatEntry> = emptyList(),
  val data: DataView = DataView(),
  val detail: MeterRowRecord? = null,
  val duplicates: DuplicateResult? = null,
  val comparison: MeterCompareReport? = null,
  val toolBusy: Boolean = false,
  val exporting: Boolean = false,
  val message: UiMessage? = null,
  /** Number of choices in the learning memory. */
  val memorySize: Int = 0,
  val skills: List<SkillPackInfo> = emptyList(),
  /** Plain-text result of the last skills action (import problems, test results). */
  val skillReport: String? = null,
  /** Pack being edited: id and its JSON text. */
  val skillEdit: Pair<String, String>? = null,
  val nearby: NearbyState? = null,
  /** The meters drawn on the map, loaded when the map opens. [mapVersion] changes with them. */
  val mapMeters: MapData.Points? = null,
  val mapVersion: Int = 0,
) {
  val filter: RecordFilter get() = RecordFilter(data.conditions, selected)

  /** The columns the table shows, in order. */
  val shownColumns: List<ColumnInfo>
    get() = if (data.visible.isEmpty()) columns else data.visible.mapNotNull { v -> columns.firstOrNull { it.ref == v } }
}

class AppViewModel(application: Application) : AndroidViewModel(application) {
  private val app = application as AminApp
  private val repository = app.repository
  val imports: StateFlow<ImportState> = app.imports.state
  private val _state = MutableStateFlow(UiState())
  val state: StateFlow<UiState> = _state
  private var pageJob: Job? = null
  private var chatId = 0L
  private val prefs = application.getSharedPreferences("view", Context.MODE_PRIVATE)

  companion object {
    const val PAGE = 100
  }

  init {
    viewModelScope.launch {
      // Reload files and columns after every import or deletion.
      app.imports.state.distinctUntilChangedBy { it.generation }.collect { reload() }
    }
    viewModelScope.launch { refreshMemorySize() }
    viewModelScope.launch { refreshSkills() }
  }

  val diagnostics get() = repository.diagnostics

  fun showTab(tab: Tab) {
    closeNearby()
    _state.update { it.copy(tab = tab) }
  }
  fun consumeMessage() = _state.update { it.copy(message = null) }
  fun showDetail(record: MeterRowRecord?) = _state.update { it.copy(detail = record) }
  fun setMode(mode: ViewMode) = _state.update { it.copy(data = it.data.copy(mode = mode)) }

  private suspend fun reload() {
    runCatching {
      val imports = repository.imports()
      val selected = _state.value.selected.filter { id -> imports.any { it.id == id } }.toSet()
      val columns = repository.columns(selected)
      _state.update { s ->
        s.copy(imports = imports, selected = selected, columns = columns, data = s.data.copy(visible = savedColumns(columns)))
      }
      loadPage(reset = true)
    }
  }

  // --- Files ---

  fun importFiles(uris: List<Uri>) = app.imports.start(uris)
  fun cancelImport() = app.imports.cancel()
  fun clearImportMessages() = app.imports.clearMessages()

  fun toggleSelected(id: Long) {
    _state.update { s -> s.copy(selected = if (id in s.selected) s.selected - id else s.selected + id) }
    viewModelScope.launch { reload() }
  }

  fun selectAll() {
    _state.update { it.copy(selected = emptySet()) }
    viewModelScope.launch { reload() }
  }

  fun deleteImport(id: Long) = viewModelScope.launch {
    runCatching { repository.deleteImport(id) }.onFailure { message(R_ERROR_GENERIC, it) }
    app.imports.changed()
  }

  // --- Ask ---

  fun ask(text: String) {
    val q = text.trim()
    if (q.isEmpty()) return
    val id = ++chatId
    _state.update { it.copy(chat = it.chat + ChatEntry(id, q)) }
    // "all the information", "only the name" right after a file change what that file returns.
    val file = lastExport?.takeIf { attachedRows != null && it.kind != "export" }
    if (file == null) {
      answerText(id, q)
      return
    }
    viewModelScope.launch {
      val refined = runCatching {
        val headers = repository.headers()
        val view = ma.amin.aisearch.core.data.ColumnView.current
        AttachmentRequest.followUp(q, headers, view, file) ?: run {
          // Whatever the person writes next while a file is waiting is about THAT file, never "the whole database": unless the
          // words name rows of their own (a place, a count, duplicates, a split), the message is a request on the file.
          val own = ExportInterpreter.understand(q, null)
          val aboutDatabase = own != null && own.kind == "export" &&
            (own.conditions.isNotEmpty() || own.groupBy != null || own.duplicateColumn != null || own.splitSheetsBy != null)
          if (aboutDatabase) null
          else AttachmentRequest.spec(q, emptyList(), headers, view, file.kind == "complete_attached_file")
            .copy(kind = file.kind, key = file.key, keep = file.keep, correct = file.correct || q.contains("صحح"))
        }
      }.getOrNull()
      if (refined == null) {
        answerText(id, q)
      } else {
        lastExport = refined
        exportHistory.addLast(file)
        startExport(id, refined, undone = false)
      }
    }
  }

  private fun answerText(id: Long, q: String) {
    val current = lastExport
    // "annule" / "rajje3 kif kan": the last export goes back to how it was before the last change
    if (current != null && exportHistory.isNotEmpty() && ExportInterpreter.isUndo(q)) {
      val back = exportHistory.removeLast()
      lastExport = back
      startExport(id, back, undone = true)
      return
    }
    // Only the message right after an export can be a follow-up ("now only Zirara", "add the address"), never a later question.
    val spec = ExportInterpreter.understand(q, current)
    // An export that names no rows at all would be the whole database (tens of thousands of lines, nothing chosen): never done
    // silently. The person is told to attach a file or name the rows.
    // Numbers typed in the request itself ("a file for these meters: A, B, C"): looked up exactly like an attached file's numbers.
    if (spec != null && spec.kind == "export" && spec.conditions.isEmpty() && spec.groupBy == null && spec.duplicateColumn == null) {
      val typed = ma.amin.aisearch.core.data.TypedNumbers.extract(q)
      if (typed.isNotEmpty()) {
        attachedRows = ma.amin.aisearch.core.data.TypedNumbers.asRows(typed)
        exportHistory.clear()
        viewModelScope.launch {
          try {
            val fileSpec = AttachmentRequest.spec(q, emptyList(), repository.headers(), ma.amin.aisearch.core.data.ColumnView.current, false)
            lastExport = fileSpec
            startExport(id, fileSpec, undone = false)
          } catch (c: CancellationException) {
            throw c
          } catch (t: Throwable) {
            updateChat(id) { it.copy(loading = false, failed = true) }
          }
        }
        return
      }
    }
    if (spec != null && spec.kind == "export" && current == null && spec.conditions.isEmpty() && spec.groupBy == null &&
      spec.duplicateColumn == null && spec.splitSheetsBy == null) {
      updateChat(id) { it.copy(loading = false, failed = true, problem = R.string.export_needs_rows) }
      return
    }
    if (spec != null) {
      if (current != null && current != spec) exportHistory.addLast(current)
      if (spec.kind != "export" && (current == null || current.kind == "export")) attachedRows = null
      lastExport = spec
      startExport(id, spec, undone = false)
      return
    }
    lastExport = null
    exportHistory.clear()
    viewModelScope.launch {
      try {
        val answer = repository.ask(q, _state.value.selected)
        updateChat(id) { it.copy(answer = answer, loading = false, verdicts = verdictsOf(answer)) }
      } catch (c: CancellationException) {
        throw c
      } catch (t: Throwable) {
        updateChat(id) { it.copy(loading = false, failed = true) }
      }
    }
  }

  /** A file or photo waiting for the person to write what they want, and the columns they ticked for it. */
  data class Attachment(val uri: Uri, val photo: Boolean)

  val pending = androidx.compose.runtime.mutableStateListOf<Attachment>()
  var pickedColumns by androidx.compose.runtime.mutableStateOf<List<ColumnRef>>(emptyList())

  fun attachPhotos(uris: List<Uri>) {
    if (uris.isEmpty()) return
    pending.removeAll { !it.photo || it.uri in uris }
    pending.addAll(uris.map { Attachment(it, true) })
  }

  /** One table at a time: it replaces what was waiting. */
  fun attachTable(uri: Uri) {
    pending.clear()
    pending.add(Attachment(uri, false))
  }

  fun clearPending() {
    pending.clear()
    pickedColumns = emptyList()
  }

  /** Sends the waiting file with what was written and ticked: photos are read, a table is completed, numbers are looked up. */
  fun sendAttachment(text: String, fileLabel: String) {
    val files = pending.toList()
    if (files.isEmpty()) return
    val picked = pickedColumns.mapNotNull { ref -> _state.value.columns.firstOrNull { it.ref == ref }?.name }
    clearPending()
    val label = if (text.isBlank()) fileLabel else "${text.trim()}\n($fileLabel)"
    val photos = files.filter { it.photo }.map { it.uri }
    fromFile(label, if (photos.isEmpty()) R.string.table_nothing else R.string.photo_nothing) {
      val rows: List<List<String>>
      val isTable: Boolean
      if (photos.isEmpty()) {
        rows = repository.readTable(files.first().uri)
        isTable = true
      } else {
        val read = repository.readImages(photos)
        rows = read.rows.takeIf { it.size > 1 }.orEmpty()
        isTable = read.isTable
      }
      if (rows.isEmpty()) null
      else rows to AttachmentRequest.spec(text, picked, repository.headers(), ma.amin.aisearch.core.data.ColumnView.current, isTable)
    }
  }

  private fun fromFile(label: String, nothing: Int, read: suspend () -> Pair<List<List<String>>, ExportSpec>?) {
    val id = ++chatId
    _state.update { it.copy(chat = it.chat + ChatEntry(id, label)) }
    viewModelScope.launch {
      try {
        val found = read()
        if (found == null) {
          updateChat(id) { it.copy(loading = false, failed = true, problem = nothing) }
          return@launch
        }
        attachedRows = found.first
        lastExport = found.second
        exportHistory.clear()
        startExport(id, found.second, undone = false)
      } catch (c: CancellationException) {
        throw c
      } catch (t: Throwable) {
        updateChat(id) { it.copy(loading = false, failed = true) }
      }
    }
  }

  /** The buttons of a card about a file: complete the table, or also correct what differs from the database. */
  fun completeCard(entryId: Long, correct: Boolean) {
    val card = _state.value.chat.firstOrNull { it.id == entryId }?.export ?: return
    val spec = card.spec.copy(kind = "complete_attached_file", key = null, correct = correct)
    attachedRows = card.rows
    lastExport?.let { exportHistory.addLast(it) }
    lastExport = spec
    startExport(entryId, spec, undone = false)
  }

  /** The person typed the right value of a cell (a number the photo misread...): the table is looked up again. */
  fun editCell(entryId: Long, source: Int, column: Int, value: String) {
    val card = _state.value.chat.firstOrNull { it.id == entryId }?.export ?: return
    val at = (card.view as? ExportView.Ready)?.preview?.editable?.getOrNull(column) ?: return
    val rows = card.rows?.toMutableList() ?: return
    val line = rows.getOrNull(source)?.toMutableList() ?: return
    while (line.size <= at) line.add("")
    line[at] = value.trim()
    rows[source] = line
    // a completed table keeps the output columns of the attached one in place, so (line, column) names the typed cell
    val spec = card.spec.copy(keep = card.spec.keep + (source to at))
    attachedRows = rows
    lastExport = spec
    // the old preview stays on screen while the new one is computed
    updateChat(entryId) { it.copy(export = card.copy(spec = spec, rows = rows, savedRows = null, saving = true)) }
    viewModelScope.launch {
      try {
        val view = repository.prepareExport(spec, _state.value.selected, rows)
        updateChat(entryId) { it.copy(export = it.export?.copy(view = view, saving = false)) }
      } catch (c: CancellationException) {
        throw c
      } catch (t: Throwable) {
        updateChat(entryId) { it.copy(export = it.export?.copy(saving = false)) }
        message(R_ERROR_EXPORT, t)
      }
    }
  }

  fun clearChat() {
    lastExport = null
    exportHistory.clear()
    attachedRows = null
    _state.update { it.copy(chat = emptyList()) }
  }

  // --- Export requests in the chat ---

  private var lastExport: ExportSpec? = null
  private val exportHistory = ArrayDeque<ExportSpec>()
  /** The lines of the file attached to the last request about a file (kept for the follow-ups of that request). */
  private var attachedRows: List<List<String>>? = null

  /** Builds the preview of [spec] (nothing is written) and shows it in the entry [id]. */
  private fun startExport(id: Long, spec: ExportSpec, undone: Boolean) {
    val rows = attachedRows.takeIf { spec.kind != "export" }
    updateChat(id) { it.copy(loading = false, export = ExportCard(spec, undone = undone, rows = rows, fileLines = rows?.size)) }
    viewModelScope.launch {
      try {
        val view = repository.prepareExport(spec, _state.value.selected, rows)
        updateChat(id) { it.copy(export = it.export?.copy(view = view)) }
      } catch (c: CancellationException) {
        throw c
      } catch (t: Throwable) {
        updateChat(id) { it.copy(export = null, failed = true) }
      }
    }
  }

  /** The person picked the file a request about "this file" is about. */
  fun attachExportFile(entryId: Long, uri: Uri) {
    val card = _state.value.chat.firstOrNull { it.id == entryId }?.export ?: return
    updateChat(entryId) { it.copy(export = card.copy(view = null)) }
    viewModelScope.launch {
      try {
        val rows = repository.readTable(uri)
        attachedRows = rows
        val view = repository.prepareExport(card.spec, _state.value.selected, rows)
        updateChat(entryId) { it.copy(export = card.copy(view = view, rows = rows, fileLines = rows.size)) }
      } catch (c: CancellationException) {
        throw c
      } catch (t: Throwable) {
        updateChat(entryId) { it.copy(export = card.copy(view = ExportView.NoKey)) }
        message(R_ERROR_EXPORT, t)
      }
    }
  }

  /** Writes the previewed request to the document the person chose. */
  fun saveExportCard(entryId: Long, uri: Uri, labels: MeterExportLabels, generatedAt: String) {
    val card = _state.value.chat.firstOrNull { it.id == entryId }?.export ?: return
    updateChat(entryId) { it.copy(export = card.copy(saving = true)) }
    viewModelScope.launch {
      try {
        val saved = repository.saveExport(uri, card.spec, _state.value.selected, card.rows, labels, generatedAt)
        updateChat(entryId) { it.copy(export = card.copy(saving = false, savedRows = saved.rows)) }
        _state.update { it.copy(message = UiMessage(R_EXPORTED, listOf(saved.rows))) }
      } catch (c: CancellationException) {
        throw c
      } catch (t: Throwable) {
        updateChat(entryId) { it.copy(export = card.copy(saving = false)) }
        android.util.Log.w("AminExport", "export card not saved", t)
        message(R_ERROR_EXPORT, t)
      }
    }
  }

  /** Re-asks a question without one of its conditions (the person tapped ✕ on it). */
  fun dropCondition(entryId: Long, condition: Condition) {
    val entry = _state.value.chat.firstOrNull { it.id == entryId } ?: return
    val question = entry.answer?.question ?: return
    val changed = question.copy(conditions = question.conditions - condition)
    updateChat(entryId) { it.copy(loading = true) }
    viewModelScope.launch {
      val answer = runCatching { repository.answer(changed, _state.value.selected) }.getOrNull()
      updateChat(entryId) {
        it.copy(answer = answer ?: it.answer, loading = false, failed = answer == null, verdicts = answer?.let(::verdictsOf) ?: it.verdicts)
      }
    }
  }

  // --- Nearby meters ---

  private var locateJob: Job? = null
  private var nearbyJob: Job? = null

  /** The map of all meters, without asking for the position. */
  fun openMap() {
    closeNearby()
    _state.update { it.copy(nearby = NearbyState(phase = NearbyPhase.BROWSE)) }
    loadMapMeters()
  }

  private fun loadMapMeters() {
    viewModelScope.launch {
      try {
        val points = repository.mapMeters(_state.value.selected)
        _state.update { it.copy(mapMeters = points, mapVersion = it.mapVersion + 1) }
      } catch (c: CancellationException) {
        throw c
      } catch (t: Throwable) {
        message(R_ERROR_GENERIC, t)
      }
    }
  }

  /** A meter chosen on the map opens the same record details as everywhere else. */
  fun showRecord(rowId: Long) {
    viewModelScope.launch { runCatching { repository.record(rowId) }.getOrNull()?.let { showDetail(it) } }
  }

  /** Called once the permission is known to be granted. */
  fun locateNearby(precise: Boolean) {
    locateJob?.cancel()
    nearbyJob?.cancel()
    val radius = _state.value.nearby?.radius ?: 100
    loadMapMeters()
    _state.update { it.copy(nearby = NearbyState(radius = radius, coarseOnly = !precise, refining = true)) }
    if (!LocationFinder.isEnabled(app)) {
      updateNearby { it.copy(phase = NearbyPhase.LOCATION_OFF, refining = false) }
      return
    }
    locateJob = viewModelScope.launch {
      try {
        LocationFinder.fixes(app).collect { fix ->
          updateNearby { it.copy(fix = fix) }
          searchNearby()
        }
        updateNearby { it.copy(refining = false, phase = if (it.fix == null) NearbyPhase.NO_FIX else it.phase) }
      } catch (c: CancellationException) {
        throw c
      } catch (t: Throwable) {
        updateNearby { it.copy(refining = false, phase = NearbyPhase.FAILED) }
      }
    }
  }

  fun nearbyDenied() {
    locateJob?.cancel()
    nearbyJob?.cancel()
    loadMapMeters()
    _state.update { it.copy(nearby = NearbyState(phase = NearbyPhase.DENIED)) }
  }

  fun setNearbyRadius(meters: Int) {
    updateNearby { it.copy(radius = meters, searched = false) }
    searchNearby()
  }

  fun closeNearby() {
    locateJob?.cancel()
    nearbyJob?.cancel()
    _state.update { it.copy(nearby = null, mapMeters = null) }
  }

  private fun searchNearby() {
    val current = _state.value.nearby ?: return
    val fix = current.fix ?: return
    nearbyJob?.cancel()
    nearbyJob = viewModelScope.launch {
      try {
        val answer = repository.nearby(fix.point, current.radius.toDouble(), _state.value.selected)
        updateNearby {
          it.copy(
            phase = NearbyPhase.READY, searched = true, results = answer.found.results, total = answer.found.total,
            withCoordinates = answer.withCoordinates, beyondRadius = answer.beyondRadius,
          )
        }
      } catch (c: CancellationException) {
        throw c
      } catch (t: Throwable) {
        updateNearby { it.copy(phase = NearbyPhase.FAILED) }
      }
    }
  }

  private fun updateNearby(change: (NearbyState) -> NearbyState) = _state.update { s -> s.copy(nearby = s.nearby?.let(change)) }

  // --- Learning memory ---

  /** The person tapped "correct" or "not this one" on a result; tapping the same one again takes it back. */
  fun judge(entryId: Long, memoryKey: String, record: MeterRowRecord, verdict: Verdict) {
    val entry = _state.value.chat.firstOrNull { it.id == entryId } ?: return
    val next = verdict.takeIf { entry.verdicts[record.rowId] != it }
    viewModelScope.launch {
      // The shown order is left alone (cards must not move under the finger); the next search uses the choice.
      runCatching { repository.remember(memoryKey, record, next) }
        .onSuccess {
          updateChat(entryId) { it.copy(verdicts = if (next == null) it.verdicts - record.rowId else it.verdicts + (record.rowId to next)) }
          refreshMemorySize()
        }
        .onFailure { message(R_ERROR_GENERIC, it) }
    }
  }

  fun clearMemory() {
    viewModelScope.launch {
      runCatching { repository.clearMemory() }
        .onSuccess { _state.update { s -> s.copy(chat = s.chat.map { it.copy(verdicts = emptyMap()) }) } }
        .onFailure { message(R_ERROR_GENERIC, it) }
      refreshMemorySize()
    }
  }

  private suspend fun refreshMemorySize() {
    runCatching { repository.memorySize() }.onSuccess { n -> _state.update { it.copy(memorySize = n) } }
  }

  private fun verdictsOf(answer: Answer): Map<Long, Verdict> = when (answer) {
    is Answer.Records -> answer.verdicts
    is Answer.Nearby -> answer.verdicts
    else -> emptyMap()
  }

  /** Opens an answer's records in the data tab, where they can be sorted, filtered further and exported. */
  fun openInTable(question: ParsedQuestion) {
    val shown = question.show
    _state.update { s ->
      val visible = if (shown.isEmpty()) s.data.visible else (shown + s.shownColumns.map { it.ref }).distinct()
      s.copy(tab = Tab.DATA, data = s.data.copy(conditions = question.conditions, sort = question.sort, visible = visible, understood = question))
    }
    loadPage(reset = true)
  }

  private fun updateChat(id: Long, change: (ChatEntry) -> ChatEntry) =
    _state.update { s -> s.copy(chat = s.chat.map { if (it.id == id) change(it) else it }) }

  // --- Data tab ---

  /** The data tab's search box: a plain value or a whole question; its conditions replace the current ones. */
  fun searchData(text: String) {
    val q = text.trim()
    if (q.isEmpty()) {
      _state.update { it.copy(data = it.data.copy(conditions = emptyList(), understood = null)) }
      loadPage(reset = true)
      return
    }
    viewModelScope.launch {
      val answer = runCatching { repository.ask(q, _state.value.selected) }.getOrNull() ?: return@launch
      val question = answer.question
      _state.update { s ->
        s.copy(data = s.data.copy(conditions = question.conditions, sort = question.sort.ifEmpty { s.data.sort }, understood = question))
      }
      loadPage(reset = true)
    }
  }

  fun addCondition(c: Condition) {
    _state.update { it.copy(data = it.data.copy(conditions = it.data.conditions + c)) }
    loadPage(reset = true)
  }

  fun removeCondition(c: Condition) {
    _state.update { it.copy(data = it.data.copy(conditions = it.data.conditions - c)) }
    loadPage(reset = true)
  }

  fun clearConditions() {
    _state.update { it.copy(data = it.data.copy(conditions = emptyList(), understood = null)) }
    loadPage(reset = true)
  }

  fun sortBy(column: ColumnRef) {
    _state.update { s ->
      val current = s.data.sort.firstOrNull()
      val sort = when {
        current?.column == column && !current.descending -> listOf(SortSpec(column, true))
        current?.column == column -> emptyList()
        else -> listOf(SortSpec(column, false))
      }
      s.copy(data = s.data.copy(sort = sort))
    }
    loadPage(reset = true)
  }

  suspend fun headers(): List<String> = repository.headers()

  suspend fun originalPosition(rowId: Long) = repository.originalPosition(rowId)

  /** Saves ([point]) or undoes (null) the corrected position of a record. */
  fun setPosition(rowId: Long, point: ma.amin.aisearch.core.data.Gps.Point?, done: (Boolean) -> Unit) {
    viewModelScope.launch {
      val ok = runCatching {
        if (point == null) { repository.undoPosition(rowId); true } else repository.savePosition(rowId, point)
      }.getOrDefault(false)
      // The map reads the positions again the next time it opens.
      _state.update { it.copy(mapMeters = null) }
      done(ok)
    }
  }

  fun setVisibleColumns(columns: List<ColumnRef>) {
    _state.update { it.copy(data = it.data.copy(visible = columns)) }
    prefs.edit().putString("columns", columns.joinToString("\n") { id(it) }).apply()
  }

  private fun savedColumns(columns: List<ColumnInfo>): List<ColumnRef> {
    val saved = prefs.getString("columns", null)?.split("\n")?.filter { it.isNotEmpty() } ?: return emptyList()
    return saved.mapNotNull { key -> columns.firstOrNull { id(it.ref) == key }?.ref }
  }

  private fun id(ref: ColumnRef) = ref.field?.key?.let { "field:$it" } ?: "col:${ref.nameKey}"

  fun loadMore() {
    val d = _state.value.data
    if (d.loading || d.rows.size >= d.total) return
    loadPage(reset = false)
  }

  private fun loadPage(reset: Boolean) {
    pageJob?.cancel()
    pageJob = viewModelScope.launch {
      val s = _state.value
      val offset = if (reset) 0 else s.data.rows.size
      _state.update { it.copy(data = it.data.copy(loading = true)) }
      try {
        val page = repository.page(s.filter, s.data.sort, offset, PAGE)
        _state.update { st ->
          st.copy(data = st.data.copy(rows = if (reset) page.rows else st.data.rows + page.rows, total = page.total, loading = false))
        }
      } catch (c: CancellationException) {
        throw c
      } catch (t: Throwable) {
        _state.update { it.copy(data = it.data.copy(loading = false)) }
      }
    }
  }

  // --- Tools ---

  fun findDuplicates(column: ColumnRef) {
    _state.update { it.copy(toolBusy = true, duplicates = null) }
    viewModelScope.launch {
      val result = runCatching { repository.duplicates(column, RecordFilter(emptyList(), _state.value.selected)) }.getOrNull()
      _state.update { it.copy(toolBusy = false, duplicates = result) }
    }
  }

  fun compare(first: Long, second: Long, field: MeterField) {
    _state.update { it.copy(toolBusy = true, comparison = null) }
    viewModelScope.launch {
      val result = runCatching { repository.compare(first, second, field) }.getOrNull()
      _state.update { it.copy(toolBusy = false, comparison = result) }
    }
  }

  // --- Skills packs ---

  private suspend fun refreshSkills() {
    val list = runCatching { repository.skills() }.getOrDefault(emptyList())
    _state.update { it.copy(skills = list) }
  }

  private fun skillProblem(t: Throwable): String = if (t is SkillException) t.problems.joinToString("\n") { "• $it" } else (t.message ?: t.toString())

  /** A pack pasted from Claude or ChatGPT: the same checks and the same inactive start as a file. */
  fun skillPaste(text: String) {
    val file = java.io.File(getApplication<Application>().cacheDir, "pasted.skills.json")
    runCatching { file.writeText(ma.amin.aisearch.core.data.SkillPackCodec.extract(text)) }
      .onSuccess { skillImport(Uri.fromFile(file)) }
      .onFailure { message(R_ERROR_GENERIC, it) }
  }

  fun skillImport(uri: Uri) {
    viewModelScope.launch {
      try {
        val p = repository.skillImport(uri)
        refreshSkills()
        _state.update { it.copy(skillReport = null, message = UiMessage(ma.amin.aisearch.R.string.skills_imported, listOf(p.name, p.version))) }
      } catch (c: CancellationException) {
        throw c
      } catch (t: Throwable) {
        _state.update { it.copy(skillReport = skillProblem(t)) }
      }
    }
  }

  fun skillSetActive(id: String, active: Boolean) {
    viewModelScope.launch { runCatching { repository.skillSetActive(id, active) }.onFailure { message(R_ERROR_GENERIC, it) }; refreshSkills() }
  }

  fun skillDelete(id: String) {
    viewModelScope.launch { runCatching { repository.skillDelete(id) }.onFailure { message(R_ERROR_GENERIC, it) }; refreshSkills() }
  }

  fun skillTest(id: String) {
    viewModelScope.launch {
      val results = runCatching { repository.skillTest(id, _state.value.selected) }.getOrElse { _state.update { s -> s.copy(skillReport = skillProblem(it)) }; return@launch }
      val failed = results.filter { !it.passed }
      val text = buildString {
        append(results.size - failed.size).append(" / ").append(results.size).append('\n')
        for (f in failed) append("✗ ").append(f.example.question).append(" — ").append(f.problems.joinToString("; ")).append('\n')
      }
      _state.update { it.copy(skillReport = text.trim()) }
    }
  }

  fun skillEdit(id: String?) {
    if (id == null) { _state.update { it.copy(skillEdit = null) }; return }
    viewModelScope.launch {
      val text = runCatching { repository.skillText(id) }.getOrNull() ?: return@launch
      _state.update { it.copy(skillEdit = id to text) }
    }
  }

  fun skillSave(text: String) {
    viewModelScope.launch {
      try {
        repository.skillSave(text)
        refreshSkills()
        _state.update { it.copy(skillEdit = null, skillReport = null) }
      } catch (c: CancellationException) {
        throw c
      } catch (t: Throwable) {
        _state.update { it.copy(skillReport = skillProblem(t)) }
      }
    }
  }

  fun skillExport(id: String, uri: Uri) {
    viewModelScope.launch { runCatching { repository.skillExport(id, uri) }.onFailure { message(R_ERROR_GENERIC, it) } }
  }

  fun dismissSkillReport() { _state.update { it.copy(skillReport = null) } }

  // --- Backup ---

  fun backup(uri: Uri) {
    _state.update { it.copy(toolBusy = true) }
    viewModelScope.launch {
      try {
        val bytes = repository.backup(uri)
        _state.update { it.copy(toolBusy = false, message = UiMessage(ma.amin.aisearch.R.string.backup_done, listOf(((bytes + 1_048_575) / 1_048_576).toInt()))) }
      } catch (c: CancellationException) {
        throw c
      } catch (t: Throwable) {
        _state.update { it.copy(toolBusy = false) }
        message(R_ERROR_GENERIC, t)
      }
    }
  }

  fun restore(uri: Uri) {
    _state.update { it.copy(toolBusy = true) }
    viewModelScope.launch {
      try {
        val files = repository.restore(uri)
        app.imports.changed()
        _state.update { it.copy(toolBusy = false, message = UiMessage(ma.amin.aisearch.R.string.restore_done, listOf(files))) }
      } catch (c: CancellationException) {
        throw c
      } catch (t: Throwable) {
        _state.update { it.copy(toolBusy = false) }
        if (t is ma.amin.aisearch.data.ImportRefused) _state.update { it.copy(message = UiMessage(ma.amin.aisearch.R.string.restore_invalid)) }
        else message(R_ERROR_GENERIC, t)
      }
    }
  }

  // --- Export ---

  /** The export of what the data tab shows: all matching rows (not only the loaded ones), visible columns in order. */
  fun dataExport(title: String): ExportRequest {
    val s = _state.value
    return ExportRequest(title, s.filter, s.data.sort, s.shownColumns.map { it.ref }, asCards = s.data.mode == ViewMode.CARDS)
  }

  /** The export of an answer: its records (all of them, or the first N it asked for), asked-for columns first. */
  fun answerExport(title: String, answer: Answer.Records): ExportRequest {
    val s = _state.value
    val q = answer.question
    val columns = (q.show + s.columns.map { it.ref }).distinct()
    // What is on screen is exactly what is exported whenever the screen holds every match (or the question asked for the first N): the
    // listed rows, in the listed order. Only when more matches exist than were loaded are all of them exported, from the same conditions.
    val complete = answer.page.rows.size >= answer.page.total
    val ids = if (q.limit != null || complete || answer.matchOverride.isNotEmpty()) answer.page.rows.map { it.rowId } else null
    return ExportRequest(title, RecordFilter(q.conditions, s.selected), q.sort, columns, rowIds = ids)
  }

  /** The export of approximate matches: exactly the records listed, in the order listed. */
  fun approximateExport(title: String, answer: Answer.Approximate): ExportRequest {
    val s = _state.value
    val columns = (answer.question.show + s.columns.map { it.ref }).distinct()
    return ExportRequest(title, RecordFilter(emptyList(), s.selected), emptyList(), columns, rowIds = answer.result.hits.map { it.record.rowId })
  }

  fun export(uri: Uri, format: ExportFormat, request: ExportRequest, labels: MeterExportLabels, generatedAt: String) {
    _state.update { it.copy(exporting = true) }
    viewModelScope.launch {
      try {
        val n = repository.export(uri, format, request, labels, generatedAt)
        _state.update { it.copy(exporting = false, message = UiMessage(R_EXPORTED, listOf(n))) }
      } catch (c: CancellationException) {
        throw c
      } catch (t: Throwable) {
        _state.update { it.copy(exporting = false) }
        message(R_ERROR_EXPORT, t)
      }
    }
  }

  /** Writes a PDF to [file] (for printing). */
  suspend fun exportToFile(file: java.io.File, request: ExportRequest, labels: MeterExportLabels, generatedAt: String): Int {
    _state.update { it.copy(exporting = true) }
    try {
      return repository.export(Uri.fromFile(file), ExportFormat.PDF, request, labels, generatedAt)
    } finally {
      _state.update { it.copy(exporting = false) }
    }
  }

  private fun message(res: Int, t: Throwable? = null) = _state.update { it.copy(message = UiMessage(res, listOf(describe(t)))) }

  /**
   * Always one argument for the "%1$s" of the error texts. An exception without a message used to give none, and the missing
   * argument made formatting the text itself crash the app. Falls back to the cause, then to the exception's name.
   */
  private fun describe(t: Throwable?): String {
    var e: Throwable? = t
    while (e != null) {
      e.message?.takeIf { it.isNotBlank() }?.let { return it }
      e = e.cause
    }
    return t?.javaClass?.simpleName.orEmpty()
  }
}

// Resource ids are looked up here so the view model stays free of Compose.
private val R_EXPORTED get() = ma.amin.aisearch.R.string.exported_records
private val R_ERROR_EXPORT get() = ma.amin.aisearch.R.string.error_export
private val R_ERROR_GENERIC get() = ma.amin.aisearch.R.string.error_generic
