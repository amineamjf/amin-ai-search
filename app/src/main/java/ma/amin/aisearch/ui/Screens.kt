package ma.amin.aisearch.ui

import android.content.ActivityNotFoundException
import android.net.Uri
import android.widget.Toast
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.core.content.FileProvider
import java.io.File
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.rounded.Settings
import ma.amin.aisearch.R
import ma.amin.aisearch.core.data.Answer
import ma.amin.aisearch.core.data.ColumnInfo
import ma.amin.aisearch.core.data.ColumnRef
import ma.amin.aisearch.core.data.MeterField
import ma.amin.aisearch.core.data.MeterRowRecord
import ma.amin.aisearch.core.data.Verdict
import ma.amin.aisearch.data.ImportRefused
import java.text.DateFormat
import java.util.Date

@Composable
fun AminRoot(vm: AppViewModel) {
  val state by vm.state.collectAsStateWithLifecycle()
  val imports by vm.imports.collectAsStateWithLifecycle()
  val snackbar = remember { SnackbarHostState() }
  val context = LocalContext.current
  val message = state.message
  LaunchedEffect(message?.id) {
    if (message != null) {
      // A text that cannot be formatted must never close the app: fall back to the bare arguments.
      val text = runCatching { context.getString(message.res, *message.args.toTypedArray()) }
        .getOrElse { message.args.joinToString(" ").ifBlank { context.getString(R.string.error_generic, "") } }
      snackbar.showSnackbar(text)
      vm.consumeMessage()
    }
  }
  var choosingFields by remember { mutableStateOf(false) }
  var cardFields by remember { mutableStateOf(ColumnPrefs.load(context, ColumnPrefs.CARD)) }
  val language = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
  var columnView by remember(language) {
    mutableStateOf(ColumnViewPrefs.load(context, language).also { ma.amin.aisearch.core.data.ColumnView.current = it })
  }
  var editingColumns by remember { mutableStateOf(false) }
  var report by remember { mutableStateOf(ReportPrefs.load(context).also { it.apply() }) }
  var settingsOpen by remember { mutableStateOf(false) }
  var positioning by remember { mutableStateOf<ma.amin.aisearch.core.data.MeterRowRecord?>(null) }
  androidx.compose.runtime.CompositionLocalProvider(
    LocalCardSetup provides CardSetup(cardFields) { choosingFields = true },
    LocalColumns provides ColumnSettings(columnView) { editingColumns = true },
    LocalPositionFix provides { positioning = it },
    LocalReportSettings provides report,
  ) {
  Scaffold(
    snackbarHost = { SnackbarHost(snackbar) },
    topBar = {
      if (state.nearby == null) Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(stringResource(R.string.app_name), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        TextButton(onClick = { settingsOpen = true }, modifier = Modifier.testTag("settings_button")) {
          Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(20.dp))
          Spacer(Modifier.width(6.dp))
          Text(stringResource(R.string.settings_title))
        }
      }
    },
    bottomBar = {
      // The map takes the whole screen.
      if (state.nearby == null) NavigationBar {
        for ((tab, label, icon) in listOf(
          Triple(Tab.ASK, R.string.tab_ask, Icons.AutoMirrored.Rounded.Send),
          Triple(Tab.DATA, R.string.tab_data, Icons.Rounded.ViewList),
          Triple(Tab.FILES, R.string.tab_files, Icons.Rounded.Folder),
          Triple(Tab.TOOLS, R.string.tab_tools, Icons.Rounded.Tune),
        )) {
          NavigationBarItem(
            selected = state.tab == tab, onClick = { vm.showTab(tab) },
            icon = { Icon(icon, contentDescription = null) }, label = { Text(stringResource(label)) },
          )
        }
      }
    },
  ) { padding ->
    Box(Modifier.padding(padding).fillMaxSize()) {
      when (state.tab) {
        Tab.ASK -> AskScreen(vm, state)
        Tab.DATA -> DataScreen(vm, state)
        Tab.FILES -> FilesScreen(vm, state, imports)
        Tab.TOOLS -> ToolsScreen(vm, state)
      }
      // Drawn over the Ask tab, which stays as it was underneath (typed text and position in the list).
      state.nearby?.let { NearbyScreen(vm, state, it) }
    }
  }
  state.detail?.let { RecordDetailDialog(it) { vm.showDetail(null) } }
  positioning?.let { record ->
    val searched = state.chat.asReversed().firstNotNullOfOrNull { (it.answer as? ma.amin.aisearch.core.data.Answer.Nearby)?.center }
    PositionDialog(vm, record, searched) { positioning = null }
  }
  if (settingsOpen) {
    SettingsScreen(
      report, columnView, { vm.headers() }, onColumnNames = { editingColumns = true },
      onChange = { report = it; it.apply(); ReportPrefs.save(context, it) }, onDismiss = { settingsOpen = false },
    )
  }
  if (editingColumns) {
    ColumnSettingsDialog({ vm.headers() }, columnView, onDismiss = { editingColumns = false }) { chosen ->
      columnView = chosen
      ma.amin.aisearch.core.data.ColumnView.current = chosen
      ColumnViewPrefs.save(context, chosen)
      editingColumns = false
    }
  }
  if (choosingFields) {
    ColumnsDialog(
      state.columns, cardFields.mapNotNull { r -> state.columns.firstOrNull { it.ref == r }?.ref },
      stringResource(R.string.card_fields), stringResource(R.string.apply),
      onDismiss = { choosingFields = false }, allowNone = true,
    ) { chosen ->
      cardFields = chosen
      ColumnPrefs.save(context, ColumnPrefs.CARD, chosen)
      choosingFields = false
    }
  }
  }
}

// ---------------------------------------------------------------- Ask

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AskScreen(vm: AppViewModel, state: UiState) {
  var text by rememberSaveable { mutableStateOf("") }
  val list = rememberLazyListState()
  LaunchedEffect(state.chat.size) { if (state.chat.isNotEmpty()) list.animateScrollToItem(state.chat.lastIndex) }
  val photoLabel = stringResource(R.string.photo_label)
  val tableLabel = stringResource(R.string.table_label)
  var choosing by remember { mutableStateOf(false) }
  fun send() {
    if (vm.pending.isNotEmpty()) {
      vm.sendAttachment(text, if (vm.pending.first().photo) photoLabel else tableLabel)
    } else {
      if (text.isBlank()) return
      vm.ask(text)
    }
    text = ""
  }
  Column(Modifier.fillMaxSize()) {
    Header(stringResource(R.string.app_name), state)
    if (state.imports.isEmpty()) {
      EmptyMessage(stringResource(R.string.no_files_hint), Modifier.weight(1f))
    } else if (state.chat.isEmpty()) {
      Column(Modifier.weight(1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.ask_intro), style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          for (ex in listOf(R.string.example_1, R.string.example_2, R.string.example_3, R.string.example_4)) {
            val s = stringResource(ex)
            AssistChip(onClick = { vm.ask(s) }, label = { Text(s) })
          }
        }
      }
    } else {
      LazyColumn(
        Modifier.weight(1f), state = list, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        items(state.chat, key = { it.id }) { entry -> ChatItem(vm, state, entry) }
      }
    }
    if (state.imports.isNotEmpty()) {
      Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NearbyButton(vm, Modifier.weight(1f))
        MapButton(vm)
      }
    }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris -> vm.attachPhotos(uris) }
    val tables = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.attachTable(uri) }
    if (vm.pending.isNotEmpty()) {
      Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("pending_file")) {
        val first = vm.pending.first()
        Text(
          "📎 " + (if (first.photo) "$photoLabel (${vm.pending.size})" else tableLabel),
          style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        )
        Text(stringResource(R.string.attach_hint), style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          TextButton(onClick = { choosing = true }) {
            Text(stringResource(R.string.attach_columns) + if (vm.pickedColumns.isEmpty()) "" else " (${vm.pickedColumns.size})")
          }
          TextButton(onClick = { vm.clearPending() }) { Text(stringResource(R.string.attach_remove)) }
        }
      }
    }
    if (choosing) {
      ColumnsDialog(
        state.columns, vm.pickedColumns, stringResource(R.string.attach_columns), stringResource(R.string.apply),
        onDismiss = { choosing = false }, allowNone = true,
      ) { vm.pickedColumns = it; choosing = false }
    }
    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
      IconButton(onClick = { tables.launch(arrayOf("*/*")) }, enabled = state.imports.isNotEmpty()) {
        Icon(Icons.Rounded.AttachFile, contentDescription = stringResource(R.string.table_attach), tint = MaterialTheme.colorScheme.primary)
      }
      PhotoButton(enabled = state.imports.isNotEmpty(), onChoose = { photos.launch("image/*") }, onTaken = { vm.attachPhotos(listOf(it)) })
      OutlinedTextField(
        value = text, onValueChange = { text = it }, modifier = Modifier.weight(1f),
        placeholder = { Text(stringResource(R.string.ask_hint)) }, maxLines = 3,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
        enabled = state.imports.isNotEmpty(),
      )
      IconButton(onClick = { send() }, enabled = text.isNotBlank() || vm.pending.isNotEmpty()) {
        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = stringResource(R.string.send), tint = MaterialTheme.colorScheme.primary)
      }
    }
  }
}

/** Photos of bills, meters or tables: taken now with the phone's camera app, or chosen from the gallery. */
@Composable
private fun PhotoButton(enabled: Boolean, onChoose: () -> Unit, onTaken: (Uri) -> Unit) {
  val context = LocalContext.current
  var open by remember { mutableStateOf(false) }
  // one fixed file of the cache, so the answer is still found if Android rebuilt the screen while the camera was open
  fun photo(): Uri {
    val file = File(File(context.cacheDir, "photos").apply { mkdirs() }, "photo.jpg")
    return FileProvider.getUriForFile(context, context.packageName + ".share", file)
  }
  val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken -> if (taken) onTaken(photo()) }
  val noCamera = stringResource(R.string.photo_no_camera)
  Box {
    IconButton(onClick = { open = true }, enabled = enabled) {
      Icon(Icons.Rounded.PhotoCamera, contentDescription = stringResource(R.string.photo_read), tint = MaterialTheme.colorScheme.primary)
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
      DropdownMenuItem(
        text = { Text(stringResource(R.string.photo_take)) },
        onClick = {
          open = false
          try {
            camera.launch(photo())
          } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, noCamera, Toast.LENGTH_LONG).show()
          }
        },
      )
      DropdownMenuItem(text = { Text(stringResource(R.string.photo_choose)) }, onClick = { open = false; onChoose() })
    }
  }
}

@Composable
private fun Header(title: String, state: UiState) {
  Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
      if (state.imports.isNotEmpty()) {
        val rows = state.imports.filter { state.selected.isEmpty() || it.id in state.selected }.sumOf { it.rowCount }
        Text(
          stringResource(R.string.header_summary, state.imports.size, rows), style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
private fun ChatItem(vm: AppViewModel, state: UiState, entry: ChatEntry) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
      Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Text(entry.text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = MaterialTheme.colorScheme.onPrimaryContainer)
      }
    }
    val answer = entry.answer
    when {
      entry.export != null -> ExportCardView(vm, entry.id, entry.export)
      entry.loading && answer == null -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
      entry.failed && answer == null -> Text(entry.problem?.let { stringResource(it) } ?: stringResource(R.string.error_generic, ""), color = MaterialTheme.colorScheme.error)
      answer != null -> AnswerView(vm, state, entry, answer)
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnswerView(vm: AppViewModel, state: UiState, entry: ChatEntry, answer: Answer) {
  val q = answer.question
  val columns = state.columns
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (q.conditions.isNotEmpty()) {
      Text(stringResource(R.string.understood), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (c in q.conditions) {
          AssistChip(
            onClick = { vm.dropCondition(entry.id, c) }, label = { Text(describe(c, columns)) },
            trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.remove), Modifier.size(16.dp)) },
          )
        }
      }
    }
    val relaxed = (answer as? Answer.Records)?.relaxed == true || (answer as? Answer.Count)?.relaxed == true
    if (relaxed) Text(stringResource(R.string.relaxed_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
    when (answer) {
      is Answer.Glossary -> {
        val g = answer.definition.entry
        Text(g.term, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(g.definition)
        if (g.equivalents.isNotEmpty()) Text(g.equivalents.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        Text(answer.definition.packName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      is Answer.Count -> BigNumber(answer.count.toString(), stringResource(R.string.records))
      is Answer.Aggregate -> BigNumber(
        answer.result.value?.let { formatNumber(it) } ?: "—",
        stringResource(if (answer.result.fn.name == "AVG") R.string.average_of else R.string.sum_of, columnLabel(answer.result.column, columns)),
      )
      is Answer.Groups -> {
        Text(stringResource(R.string.groups_summary, answer.report.totalGroups, answer.report.totalRows), style = MaterialTheme.typography.labelLarge)
        val max = answer.report.groups.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1
        for (g in answer.report.groups.take(30)) {
          Column {
            Row {
              Text(g.value, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
              Text(g.count.toString(), fontWeight = FontWeight.Bold)
            }
            LinearProgressIndicator(progress = { g.count.toFloat() / max }, Modifier.fillMaxWidth())
          }
        }
        if (answer.report.groups.size > 30) Text(stringResource(R.string.and_more, answer.report.groups.size - 30), style = MaterialTheme.typography.bodySmall)
      }
      is Answer.Duplicates -> {
        Text(stringResource(R.string.dups_summary, answer.result.totalGroups, answer.result.totalRows), style = MaterialTheme.typography.labelLarge)
        for (g in answer.result.groups.take(20)) DuplicateGroupCard(g, state)
      }
      is Answer.Nearby -> {
        Text(stringResource(R.string.gps_summary, answer.results.size, answer.radiusMeters.toInt()), style = MaterialTheme.typography.labelLarge)
        if (answer.results.isEmpty()) Text(stringResource(R.string.no_matches), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else Text(stringResource(R.string.gps_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
        for (n in answer.results.take(10)) {
          Text(
            stringResource(
              if (n.closeness == ma.amin.aisearch.core.data.Gps.Closeness.PROBABLE) R.string.gps_probable else R.string.gps_nearby,
              n.meters.toInt(),
            ),
            fontWeight = FontWeight.Bold,
          )
          RecordCard(n.record, q.show, columns, onClick = { vm.showDetail(n.record) })
          Judgement(vm, entry, answer.memoryKey, n.record)
        }
      }
      is Answer.Approximate -> {
        Text(stringResource(R.string.approx_title, answer.result.hits.size), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
        if (answer.result.truncated) Text(stringResource(R.string.approx_truncated), style = MaterialTheme.typography.bodySmall)
        for (h in answer.result.hits.take(10)) {
          RecordCard(h.record, q.show, columns, onClick = { vm.showDetail(h.record) })
          MatchLine(h.matches)
        }
        if (answer.result.hits.size > 10) Text(stringResource(R.string.and_more, answer.result.hits.size - 10), style = MaterialTheme.typography.bodySmall)
        ExportButton(vm, entry.text, state.exporting) { vm.approximateExport(entry.text, answer) }
      }
      is Answer.Records -> {
        Text(
          if (q.limit != null) stringResource(R.string.showing_n, answer.page.rows.size)
          else stringResource(R.string.matches_total, answer.page.total),
          style = MaterialTheme.typography.labelLarge,
        )
        if (answer.page.total == 0) Text(stringResource(R.string.no_matches), color = MaterialTheme.colorScheme.onSurfaceVariant)
        // "and N more" opens the rest of the first page here, so a record further down can be confirmed too.
        var all by rememberSaveable(entry.id) { mutableStateOf(false) }
        val shown = if (all) answer.page.rows else answer.page.rows.take(5)
        for (r in shown) {
          RecordCard(r, q.show, columns, onClick = { vm.showDetail(r) })
          MatchLine(answer.matchOverride[r.rowId] ?: ma.amin.aisearch.core.data.MatchExplainer.explain(r, q.conditions))
          Judgement(vm, entry, answer.memoryKey, r)
        }
        if (answer.page.total > shown.size) {
          val more = stringResource(R.string.and_more, answer.page.total - shown.size)
          if (shown.size < answer.page.rows.size) TextButton(onClick = { all = true }) { Text(more) }
          else Text(more, style = MaterialTheme.typography.bodySmall)
        }
        if (answer.page.total > 0) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.openInTable(q) }) { Text(stringResource(R.string.open_table)) }
            ExportButton(vm, entry.text, state.exporting) { vm.answerExport(entry.text, answer) }
          }
        }
      }
    }
  }
}

/** "Correct" / "Not this one" under a result: what the learning memory is taught by. */
@Composable
private fun Judgement(vm: AppViewModel, entry: ChatEntry, memoryKey: String?, record: MeterRowRecord) {
  if (memoryKey == null) return
  val verdict = entry.verdicts[record.rowId]
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    for ((choice, label) in listOf(Verdict.CONFIRMED to R.string.memory_correct, Verdict.REJECTED to R.string.memory_wrong)) {
      FilterChip(
        selected = verdict == choice,
        onClick = { vm.judge(entry.id, memoryKey, record, choice) },
        label = { Text(stringResource(label)) },
        leadingIcon = {
          Icon(if (choice == Verdict.CONFIRMED) Icons.Rounded.Check else Icons.Rounded.Close, contentDescription = null, Modifier.size(16.dp))
        },
      )
    }
  }
}

/** What the learning memory holds, and the way to erase it. */
@Composable
private fun MemorySection(vm: AppViewModel, state: UiState) {
  var confirm by remember { mutableStateOf(false) }
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(stringResource(R.string.memory_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.memory_explain), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(stringResource(R.string.memory_count, state.memorySize), style = MaterialTheme.typography.labelLarge)
    OutlinedButton(onClick = { confirm = true }, enabled = state.memorySize > 0) { Text(stringResource(R.string.memory_forget)) }
  }
  if (confirm) {
    AlertDialog(
      onDismissRequest = { confirm = false }, title = { Text(stringResource(R.string.memory_forget)) },
      text = { Text(stringResource(R.string.memory_forget_message)) },
      confirmButton = { TextButton(onClick = { vm.clearMemory(); confirm = false }) { Text(stringResource(R.string.delete)) } },
      dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
    )
  }
}

@Composable
private fun BigNumber(value: String, label: String) {
  Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
      Text(value, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onTertiaryContainer)
      Text(label, color = MaterialTheme.colorScheme.onTertiaryContainer)
    }
  }
}

@Composable
private fun DuplicateGroupCard(g: ma.amin.aisearch.core.data.DuplicateGroup, state: UiState) {
  Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text("${g.value}  ×${g.count}", fontWeight = FontWeight.Bold)
      if (g.differingColumns.isNotEmpty()) {
        Text(stringResource(R.string.differs_in, g.differingColumns.joinToString("، ")), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
      }
      for (r in g.rows.take(5)) {
        Text(
          stringResource(R.string.source_line, r.sourceName, r.sheetName, r.rowNumber), style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.outline,
        )
        Text(r.cells.filter { it.value.isNotBlank() }.take(4).joinToString(" · ") { it.value }, style = MaterialTheme.typography.bodySmall)
      }
    }
  }
}

fun formatNumber(v: Double): String = if (v == Math.floor(v) && Math.abs(v) < 1e15) v.toLong().toString() else "%.2f".format(v)

// ---------------------------------------------------------------- Data

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DataScreen(vm: AppViewModel, state: UiState) {
  var text by rememberSaveable { mutableStateOf("") }
  var showColumns by remember { mutableStateOf(false) }
  var showFilter by remember { mutableStateOf(false) }
  val d = state.data
  val list = rememberLazyListState()
  val atEnd = remember { androidx.compose.runtime.derivedStateOf { val l = list.layoutInfo; l.visibleItemsInfo.lastOrNull()?.index?.let { it >= l.totalItemsCount - 5 } == true } }
  LaunchedEffect(atEnd.value) { if (atEnd.value) vm.loadMore() }
  Column(Modifier.fillMaxSize()) {
    if (state.imports.isNotEmpty()) NearbyButton(vm, Modifier.fillMaxWidth().padding(horizontal = 10.dp))
    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
      OutlinedTextField(
        value = text, onValueChange = { text = it }, modifier = Modifier.weight(1f), singleLine = true,
        placeholder = { Text(stringResource(R.string.data_search_hint)) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { text = ""; vm.searchData("") }) { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.clear)) } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { vm.searchData(text) }),
      )
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
      Text(stringResource(R.string.matches_total, d.total), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
      IconButton(onClick = { vm.setMode(if (d.mode == ViewMode.TABLE) ViewMode.CARDS else ViewMode.TABLE) }) {
        Icon(if (d.mode == ViewMode.TABLE) Icons.Rounded.ViewAgenda else Icons.Rounded.ViewList, contentDescription = stringResource(R.string.toggle_view))
      }
      IconButton(onClick = { showColumns = true }) { Icon(Icons.Rounded.Tune, contentDescription = stringResource(R.string.choose_columns)) }
      TextButton(onClick = { showFilter = true }) { Icon(Icons.Rounded.Add, null); Text(stringResource(R.string.add_filter)) }
      ExportButton(vm, stringResource(R.string.tab_data), state.exporting) { vm.dataExport("data") }
    }
    if (d.conditions.isNotEmpty()) {
      FlowRow(Modifier.padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (c in d.conditions) AssistChip(
          onClick = { vm.removeCondition(c) }, label = { Text(describe(c, state.columns)) },
          trailingIcon = { Icon(Icons.Rounded.Close, null, Modifier.size(16.dp)) },
        )
      }
    }
    if (state.imports.isEmpty()) {
      EmptyMessage(stringResource(R.string.no_files_hint))
    } else if (d.mode == ViewMode.TABLE) {
      TableView(vm, state, list)
    } else {
      LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(d.rows, key = { it.rowId }) { r -> RecordCard(r, state.data.understood?.show.orEmpty(), state.columns, onClick = { vm.showDetail(r) }) }
        if (d.loading) item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
      }
    }
  }
  if (showColumns) {
    ColumnsDialog(
      state.columns, state.shownColumns.map { it.ref }, stringResource(R.string.choose_columns), stringResource(R.string.apply),
      onDismiss = { showColumns = false },
    ) { vm.setVisibleColumns(it); showColumns = false }
  }
  if (showFilter) FilterDialog(state.columns, onDismiss = { showFilter = false }, onAdd = { vm.addCondition(it); showFilter = false })
}

@Composable
private fun TableView(vm: AppViewModel, state: UiState, list: androidx.compose.foundation.lazy.LazyListState) {
  val cols = state.shownColumns
  val scroll = rememberScrollState()
  val d = state.data
  val colWidth = 150.dp
  Column(Modifier.fillMaxSize()) {
    Row(Modifier.horizontalScroll(scroll).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
      for (c in cols) {
        val sort = d.sort.firstOrNull()?.takeIf { it.column == c.ref }
        Row(Modifier.width(colWidth).clickable { vm.sortBy(c.ref) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
          Text(LocalColumns.current.view.show(c.name), Modifier.weight(1f, false), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
          if (sort != null) Icon(if (sort.descending) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward, null, Modifier.size(14.dp))
        }
      }
    }
    LazyColumn(Modifier.fillMaxSize(), state = list) {
      items(d.rows, key = { it.rowId }) { r ->
        Row(Modifier.horizontalScroll(scroll).clickable { vm.showDetail(r) }) {
          for (c in cols) Text(r.valueFor(c.ref).orEmpty(), Modifier.width(colWidth).padding(10.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
      }
      if (d.loading) item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
    }
  }
}

/** Which columns, in which order: ticked ones first with arrows to move them, the others under them. */
@Composable
internal fun ColumnsDialog(
  columns: List<ColumnInfo>,
  initial: List<ColumnRef>,
  title: String,
  apply: String,
  onDismiss: () -> Unit,
  extra: (@Composable () -> Unit)? = null,
  allowNone: Boolean = false,
  onApply: (List<ColumnRef>) -> Unit,
) {
  var order by remember { mutableStateOf(initial) }
  val hidden = columns.filter { it.ref !in order }
  AlertDialog(
    onDismissRequest = onDismiss, title = { Text(title) },
    text = {
      Column {
        Row {
          TextButton(onClick = { order = order + hidden.map { it.ref } }) { Text(stringResource(R.string.select_all)) }
          TextButton(onClick = { order = emptyList() }) { Text(stringResource(R.string.select_none)) }
        }
        extra?.invoke()
        LazyColumn(Modifier.testTag("column_list")) {
          itemsIndexed2(order) { i, ref ->
            Row(verticalAlignment = Alignment.CenterVertically) {
              Checkbox(checked = true, onCheckedChange = { order = order - ref })
              Text(columnLabel(ref, columns), Modifier.weight(1f))
              IconButton(onClick = { if (i > 0) order = order.toMutableList().also { it.add(i - 1, it.removeAt(i)) } }) { Icon(Icons.Rounded.ArrowUpward, stringResource(R.string.move_up)) }
              IconButton(onClick = { if (i < order.lastIndex) order = order.toMutableList().also { it.add(i + 1, it.removeAt(i)) } }) { Icon(Icons.Rounded.ArrowDownward, stringResource(R.string.move_down)) }
            }
          }
          items(hidden) { c ->
            Row(verticalAlignment = Alignment.CenterVertically) {
              Checkbox(checked = false, onCheckedChange = { order = order + c.ref })
              Text(LocalColumns.current.view.show(c.name), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
          }
        }
      }
    },
    confirmButton = { TextButton(onClick = { onApply(order) }, enabled = allowNone || order.isNotEmpty()) { Text(apply) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
  )
}

private inline fun <T> androidx.compose.foundation.lazy.LazyListScope.itemsIndexed2(list: List<T>, crossinline content: @Composable (Int, T) -> Unit) {
  items(list.size) { content(it, list[it]) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterDialog(columns: List<ColumnInfo>, onDismiss: () -> Unit, onAdd: (ma.amin.aisearch.core.data.Condition) -> Unit) {
  var column by remember { mutableStateOf<ColumnRef>(ColumnRef.ANY) }
  var op by remember { mutableStateOf(ma.amin.aisearch.core.data.CondOp.CONTAINS) }
  var value by remember { mutableStateOf("") }
  var value2 by remember { mutableStateOf("") }
  val ops = ma.amin.aisearch.core.data.CondOp.entries.filter { it != ma.amin.aisearch.core.data.CondOp.ANY_OF && it != ma.amin.aisearch.core.data.CondOp.CONTAINS_ANY && it != ma.amin.aisearch.core.data.CondOp.CONTAINS_WORD }
  val needsValue = op != ma.amin.aisearch.core.data.CondOp.EMPTY && op != ma.amin.aisearch.core.data.CondOp.NOT_EMPTY
  AlertDialog(
    onDismissRequest = onDismiss, title = { Text(stringResource(R.string.add_filter)) },
    text = {
      Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.column), style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          FilterChip(selected = column.isAny, onClick = { column = ColumnRef.ANY }, label = { Text(stringResource(R.string.any_column)) })
          for (c in columns) FilterChip(selected = column == c.ref, onClick = { column = c.ref }, label = { Text(LocalColumns.current.view.show(c.name)) })
        }
        Text(stringResource(R.string.condition), style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          for (o in ops) FilterChip(selected = op == o, onClick = { op = o }, label = { Text(stringResource(opLabel(o))) })
        }
        if (needsValue) OutlinedTextField(value, { value = it }, label = { Text(stringResource(R.string.value)) }, singleLine = true)
        if (op == ma.amin.aisearch.core.data.CondOp.BETWEEN) OutlinedTextField(value2, { value2 = it }, label = { Text(stringResource(R.string.value_to)) }, singleLine = true)
      }
    },
    confirmButton = {
      TextButton(
        onClick = { onAdd(ma.amin.aisearch.core.data.Condition(column, op, value.trim(), value2.trim())) },
        enabled = !needsValue || value.isNotBlank(),
      ) { Text(stringResource(R.string.apply)) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
  )
}

private fun opLabel(o: ma.amin.aisearch.core.data.CondOp): Int = when (o) {
  ma.amin.aisearch.core.data.CondOp.EQUALS -> R.string.op_equals
  ma.amin.aisearch.core.data.CondOp.NOT_EQUALS -> R.string.op_not_equals
  ma.amin.aisearch.core.data.CondOp.CONTAINS -> R.string.op_contains
  ma.amin.aisearch.core.data.CondOp.NOT_CONTAINS -> R.string.op_not_contains
  ma.amin.aisearch.core.data.CondOp.STARTS_WITH -> R.string.op_starts
  ma.amin.aisearch.core.data.CondOp.ENDS_WITH -> R.string.op_ends
  ma.amin.aisearch.core.data.CondOp.GREATER -> R.string.op_greater
  ma.amin.aisearch.core.data.CondOp.GREATER_OR_EQUAL -> R.string.op_greater_eq
  ma.amin.aisearch.core.data.CondOp.LESS -> R.string.op_less
  ma.amin.aisearch.core.data.CondOp.LESS_OR_EQUAL -> R.string.op_less_eq
  ma.amin.aisearch.core.data.CondOp.BETWEEN -> R.string.op_between
  ma.amin.aisearch.core.data.CondOp.EMPTY -> R.string.op_empty
  ma.amin.aisearch.core.data.CondOp.NOT_EMPTY -> R.string.op_not_empty
  else -> R.string.op_equals
}

// ---------------------------------------------------------------- Files

@Composable
fun FilesScreen(vm: AppViewModel, state: UiState, imports: ma.amin.aisearch.data.ImportState) {
  val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> vm.importFiles(uris) }
  var deleting by remember { mutableStateOf<ma.amin.aisearch.core.data.MeterImportInfo?>(null) }
  val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
  LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    item {
      Text(stringResource(R.string.tab_files), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
      Text(stringResource(R.string.files_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    item {
      val running = imports.running
      if (running == null) {
        Button(
          onClick = { picker.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "text/csv", "text/comma-separated-values", "text/plain", "application/octet-stream")) },
          Modifier.fillMaxWidth(),
        ) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.add_files)) }
      } else {
        Card(Modifier.fillMaxWidth()) {
          Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.importing), fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.import_progress, running.fileIndex, running.fileCount, running.rows))
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(R.string.import_background), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { vm.cancelImport() }) { Text(stringResource(R.string.cancel)) }
          }
        }
      }
    }
    imports.error?.let { e ->
      item {
        val msg = when ((e as? ImportRefused)?.reason) {
          ImportRefused.Reason.NO_SPACE -> stringResource(R.string.error_no_space)
          ImportRefused.Reason.EMPTY -> stringResource(R.string.error_empty)
          ImportRefused.Reason.UNSUPPORTED -> stringResource(R.string.error_xls)
          ImportRefused.Reason.UNREADABLE -> stringResource(R.string.error_unreadable)
          null -> stringResource(R.string.error_import, e.message.orEmpty())
        }
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
          Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(msg, Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer)
            IconButton(onClick = { vm.clearImportMessages() }) { Icon(Icons.Rounded.Close, stringResource(R.string.dismiss)) }
          }
        }
      }
    }
    for (r in imports.finished.takeLast(3)) item {
      Text(
        stringResource(if (r.complete) R.string.import_done else R.string.import_partial, r.sourceName, r.rowCount),
        color = if (r.complete) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
      )
    }
    if (state.imports.isNotEmpty()) item {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.search_in), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        TextButton(onClick = { vm.selectAll() }, enabled = state.selected.isNotEmpty()) { Text(stringResource(R.string.all_files)) }
      }
    }
    items(state.imports, key = { it.id }) { f ->
      val selected = f.id in state.selected
      Card(
        colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      ) {
        Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = selected, onCheckedChange = { vm.toggleSelected(f.id) })
          Column(Modifier.weight(1f)) {
            Text(f.sourceName, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.file_summary, f.sheetCount, f.rowCount), style = MaterialTheme.typography.bodySmall)
            Text(fmt.format(Date(f.importedAtMs)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            if (!f.complete) Text(stringResource(R.string.file_partial), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
          }
          IconButton(onClick = { deleting = f }) { Icon(Icons.Rounded.Delete, stringResource(R.string.delete)) }
        }
      }
    }
    if (state.columns.isNotEmpty()) item {
      Text(stringResource(R.string.columns_found), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
      @OptIn(ExperimentalLayoutApi::class)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (c in state.columns) AssistChip(onClick = {}, label = { val shown = LocalColumns.current.view.show(c.name)
          Text(if (c.field != null) "$shown ✓" else shown) })
      }
    }
  }
  deleting?.let { f ->
    AlertDialog(
      onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.delete_title)) },
      text = { Text(stringResource(R.string.delete_message, f.sourceName)) },
      confirmButton = { TextButton(onClick = { vm.deleteImport(f.id); deleting = null }) { Text(stringResource(R.string.delete)) } },
      dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
    )
  }
}

// ---------------------------------------------------------------- Tools

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ToolsScreen(vm: AppViewModel, state: UiState) {
  var dupColumn by remember { mutableStateOf<ColumnRef>(ColumnRef.of(MeterField.METER)) }
  var first by remember { mutableStateOf<Long?>(null) }
  var second by remember { mutableStateOf<Long?>(null) }
  var cmpField by remember { mutableStateOf(MeterField.METER) }
  LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    item { Text(stringResource(R.string.tab_tools), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
    item { LanguagePicker() }
    item {
      val columns = LocalColumns.current
      OutlinedButton(onClick = columns.edit) { Text(stringResource(R.string.columns_settings)) }
    }
    item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
    item { MemorySection(vm, state) }
    item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
    item { SkillsSection(vm, state) }
  item { BackupSection(vm, state) }
    item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
    item { Text(stringResource(R.string.duplicates_title), style = MaterialTheme.typography.titleMedium) }
    item {
      FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (c in state.columns) FilterChip(selected = dupColumn == c.ref, onClick = { dupColumn = c.ref }, label = { Text(LocalColumns.current.view.show(c.name)) })
      }
    }
    item { Button(onClick = { vm.findDuplicates(dupColumn) }, enabled = !state.toolBusy && state.columns.isNotEmpty()) { Text(stringResource(R.string.find_duplicates)) } }
    state.duplicates?.let { d ->
      item { Text(stringResource(R.string.dups_summary, d.totalGroups, d.totalRows), style = MaterialTheme.typography.labelLarge) }
      items(d.groups.take(50)) { DuplicateGroupCard(it, state) }
    }
    item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
    item { Text(stringResource(R.string.compare_title), style = MaterialTheme.typography.titleMedium) }
    if (state.imports.size < 2) item { Text(stringResource(R.string.compare_need_two), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    else {
      item { Text(stringResource(R.string.compare_first), style = MaterialTheme.typography.labelMedium) }
      item { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (f in state.imports) FilterChip(first == f.id, { first = f.id }, { Text(f.sourceName) }) } }
      item { Text(stringResource(R.string.compare_second), style = MaterialTheme.typography.labelMedium) }
      item { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (f in state.imports) FilterChip(second == f.id, { second = f.id }, { Text(f.sourceName) }) } }
      item { Text(stringResource(R.string.compare_by), style = MaterialTheme.typography.labelMedium) }
      item {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          for (f in listOf(MeterField.METER, MeterField.CONTRACT, MeterField.CUSTOMER, MeterField.PHONE)) FilterChip(cmpField == f, { cmpField = f }, { Text(fieldLabel(f)) })
        }
      }
      item {
        Button(onClick = { vm.compare(first!!, second!!, cmpField) }, enabled = !state.toolBusy && first != null && second != null && first != second) {
          Text(stringResource(R.string.compare_action))
        }
      }
    }
    if (state.toolBusy) item { CircularProgressIndicator() }
    state.comparison?.let { c ->
      item {
        Card {
          Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.compare_only_first, c.onlyInFirst))
            Text(stringResource(R.string.compare_only_second, c.onlyInSecond))
            Text(stringResource(R.string.compare_changed, c.changed))
            Text(stringResource(R.string.compare_same, c.unchanged))
          }
        }
      }
      items(c.changedSamples.take(30)) { ch ->
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
          Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(ch.value, fontWeight = FontWeight.Bold)
            for (f in ch.fields) Text("${fieldLabel(f)}: ${ch.before.valueOf(f).orEmpty()}  →  ${ch.after.valueOf(f).orEmpty()}", style = MaterialTheme.typography.bodySmall)
          }
        }
      }
      if (c.duplicateKeysFirst > 0 || c.duplicateKeysSecond > 0) {
        item { Text(stringResource(R.string.compare_repeated, c.duplicateKeysFirst, c.duplicateKeysSecond), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }
      }
      item { Text(stringResource(R.string.compare_scope), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
      if (c.onlyInFirstSamples.isNotEmpty()) item { Text(stringResource(R.string.compare_removed_title, c.onlyInFirst), style = MaterialTheme.typography.titleSmall) }
      items(c.onlyInFirstSamples.take(10)) { RecordCard(it, emptyList(), state.columns, { vm.showDetail(it) }, 4) }
      if (c.onlyInSecondSamples.isNotEmpty()) item { Text(stringResource(R.string.compare_added_title, c.onlyInSecond), style = MaterialTheme.typography.titleSmall) }
      items(c.onlyInSecondSamples.take(10)) { RecordCard(it, emptyList(), state.columns, { vm.showDetail(it) }, 4) }
    }
    item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
    item { DiagnosticsSection(vm) }
  }
}

/** Timings of this session (memory only) and the phone's own Arabic-Latin transliteration check. Nothing is sent anywhere. */
@Composable
private fun DiagnosticsSection(vm: AppViewModel) {
  var tick by remember { mutableStateOf(0) }
  var icu by remember { mutableStateOf<List<ma.amin.aisearch.IcuCheck.Line>?>(null) }
  val summary = remember(tick) { vm.diagnostics.summary() }
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(stringResource(R.string.diag_title), style = MaterialTheme.typography.titleMedium)
    if (summary.isEmpty()) Text(stringResource(R.string.diag_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
    for (s in summary) {
      val kind = stringResource(
        when (s.kind) {
          ma.amin.aisearch.core.data.DiagKind.IMPORT -> R.string.diag_kind_import
          ma.amin.aisearch.core.data.DiagKind.SEARCH -> R.string.diag_kind_search
          ma.amin.aisearch.core.data.DiagKind.ADDRESS -> R.string.diag_kind_address
          ma.amin.aisearch.core.data.DiagKind.POLICE -> R.string.diag_kind_police
          ma.amin.aisearch.core.data.DiagKind.GPS -> R.string.diag_kind_gps
          ma.amin.aisearch.core.data.DiagKind.FUZZY -> R.string.diag_kind_fuzzy
        },
      )
      Text(stringResource(R.string.diag_row, kind, s.count, s.lastMs, s.medianMs, s.maxMs), style = MaterialTheme.typography.bodyMedium)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      OutlinedButton(onClick = { tick++ }) { Text(stringResource(R.string.diag_refresh)) }
      OutlinedButton(onClick = { vm.diagnostics.clear(); tick++ }) { Text(stringResource(R.string.diag_clear)) }
    }
    Text(stringResource(R.string.icu_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
    Text(stringResource(R.string.icu_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedButton(onClick = { icu = ma.amin.aisearch.IcuCheck.run() }) { Text(stringResource(R.string.icu_run)) }
    icu?.let { lines -> for (l in lines) SelectionContainer { Text("${l.label}: ${l.result}", style = MaterialTheme.typography.bodySmall) } }
  }
}

/** System default / Arabic / French / English. Saving the choice recreates the screen so every text and the layout direction follow it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanguagePicker() {
  val context = LocalContext.current
  val current = remember { ma.amin.aisearch.AppLanguage.stored(context) }
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(stringResource(R.string.language_title), style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      for (code in ma.amin.aisearch.AppLanguage.choices) {
        val label = when (code) {
          ma.amin.aisearch.AppLanguage.ARABIC -> stringResource(R.string.lang_name_ar)
          ma.amin.aisearch.AppLanguage.FRENCH -> stringResource(R.string.lang_name_fr)
          ma.amin.aisearch.AppLanguage.ENGLISH -> stringResource(R.string.lang_name_en)
          else -> stringResource(R.string.language_system)
        }
        FilterChip(
          selected = code == current,
          onClick = {
            if (code != current) {
              ma.amin.aisearch.AppLanguage.save(context, code)
              (context as? android.app.Activity)?.recreate()
            }
          },
          label = { Text(label) },
        )
      }
    }
  }
}

/** Backup and restore of everything the app stores. Restoring asks first: it replaces the current data (a rollback copy is kept). */
@Composable
private fun BackupSection(vm: AppViewModel, state: UiState) {
  var pending by remember { mutableStateOf<android.net.Uri?>(null) }
  val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> if (uri != null) vm.backup(uri) }
  val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) pending = uri }
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(stringResource(R.string.backup_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.backup_explain), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Button(onClick = { save.launch("amin-ai-search-backup-" + java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.ROOT).format(java.util.Date()) + ".db") }, enabled = !state.toolBusy) {
        Text(stringResource(R.string.backup_save))
      }
      OutlinedButton(onClick = { pick.launch(arrayOf("*/*")) }, enabled = !state.toolBusy) { Text(stringResource(R.string.backup_restore)) }
    }
  }
  pending?.let { uri ->
    androidx.compose.material3.AlertDialog(
      onDismissRequest = { pending = null },
      title = { Text(stringResource(R.string.restore_confirm_title)) },
      text = { Text(stringResource(R.string.restore_confirm_message)) },
      confirmButton = { androidx.compose.material3.TextButton(onClick = { vm.restore(uri); pending = null }) { Text(stringResource(R.string.restore_confirm_action)) } },
      dismissButton = { androidx.compose.material3.TextButton(onClick = { pending = null }) { Text(stringResource(R.string.cancel)) } },
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SkillsSection(vm: AppViewModel, state: UiState) {
  var deleting by remember { mutableStateOf<String?>(null) }
  var exporting by remember { mutableStateOf<String?>(null) }
  val importer = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) vm.skillImport(uri)
  }
  val saver = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri ->
    val id = exporting
    exporting = null
    if (uri != null && id != null) vm.skillExport(id, uri)
  }
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(stringResource(R.string.skills_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.skills_explain), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val context = LocalContext.current
    val copiedPrompt = stringResource(R.string.skills_prompt_copied)
    val nothing = stringResource(R.string.skills_paste_empty)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      OutlinedButton(onClick = {
        // Column titles only: no record ever leaves through this text.
        val prompt = ma.amin.aisearch.core.data.SkillPrompt.build(state.columns.map { it.name })
        context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("training", prompt))
        android.widget.Toast.makeText(context, copiedPrompt, android.widget.Toast.LENGTH_LONG).show()
      }) { Text(stringResource(R.string.skills_copy_prompt)) }
      OutlinedButton(onClick = {
        val clip = context.getSystemService(android.content.ClipboardManager::class.java).primaryClip
        val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(context).toString() else ""
        if (text.contains('{')) vm.skillPaste(text) else android.widget.Toast.makeText(context, nothing, android.widget.Toast.LENGTH_LONG).show()
      }) { Text(stringResource(R.string.skills_paste)) }
      OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "application/zip", "application/octet-stream", "text/plain")) }) { Text(stringResource(R.string.skills_import)) }
    }
    if (state.skills.isEmpty()) Text(stringResource(R.string.skills_none), style = MaterialTheme.typography.bodySmall)
    for (p in state.skills) {
      Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("${p.name}  ·  ${p.version}", fontWeight = FontWeight.Bold)
          if (p.description.isNotEmpty()) Text(p.description, style = MaterialTheme.typography.bodySmall)
          Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Switch(checked = p.active, onCheckedChange = { vm.skillSetActive(p.id, it) })
            Spacer(Modifier.width(8.dp))
            Text(stringResource(if (p.active) R.string.skills_active else R.string.skills_inactive))
          }
          Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { vm.skillTest(p.id) }) { Text(stringResource(R.string.skills_test)) }
            TextButton(onClick = { vm.skillEdit(p.id) }) { Text(stringResource(R.string.skills_edit)) }
            TextButton(onClick = { exporting = p.id; saver.launch(p.id + ".skills.json") }) { Text(stringResource(R.string.skills_export)) }
            TextButton(onClick = { deleting = p.id }) { Text(stringResource(R.string.delete)) }
          }
        }
      }
    }
  }
  state.skillReport?.let { report ->
    AlertDialog(
      onDismissRequest = { vm.dismissSkillReport() }, title = { Text(stringResource(R.string.skills_report)) },
      text = { Text(report, style = MaterialTheme.typography.bodySmall) },
      confirmButton = { TextButton(onClick = { vm.dismissSkillReport() }) { Text(stringResource(R.string.close)) } },
    )
  }
  state.skillEdit?.let { (id, text) ->
    var draft by remember(id) { mutableStateOf(text) }
    AlertDialog(
      onDismissRequest = { vm.skillEdit(null) }, title = { Text(stringResource(R.string.skills_edit)) },
      text = { androidx.compose.material3.OutlinedTextField(value = draft, onValueChange = { draft = it }, modifier = Modifier.fillMaxWidth().then(Modifier.height(320.dp)), textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)) },
      confirmButton = { TextButton(onClick = { vm.skillSave(draft) }) { Text(stringResource(R.string.skills_save)) } },
      dismissButton = { TextButton(onClick = { vm.skillEdit(null) }) { Text(stringResource(R.string.cancel)) } },
    )
  }
  deleting?.let { id ->
    AlertDialog(
      onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.skills_delete_title)) },
      text = { Text(stringResource(R.string.skills_delete_message)) },
      confirmButton = { TextButton(onClick = { vm.skillDelete(id); deleting = null }) { Text(stringResource(R.string.delete)) } },
      dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
    )
  }
}
