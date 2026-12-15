package ma.amin.aisearch.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.print.PrintAttributes
import android.print.PrintManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ma.amin.aisearch.R
import ma.amin.aisearch.core.data.ColumnInfo
import ma.amin.aisearch.core.data.ColumnRef
import ma.amin.aisearch.core.data.CondOp
import ma.amin.aisearch.core.data.Condition
import ma.amin.aisearch.core.data.MeterExportLabels
import ma.amin.aisearch.core.data.MeterField
import ma.amin.aisearch.core.data.MeterRowRecord
import ma.amin.aisearch.core.data.MeterText
import ma.amin.aisearch.data.ExportFormat
import ma.amin.aisearch.data.ExportRequest
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

/** The value of [ref] in this record (the first non-blank cell of that column). */
fun MeterRowRecord.valueFor(ref: ColumnRef): String? = cells.firstOrNull { cell ->
  cell.value.isNotBlank() && when {
    ref.field != null -> cell.field == ref.field
    !ref.nameKey.isNullOrEmpty() -> MeterText.key(cell.columnName) == ref.nameKey
    else -> true
  }
}?.value

@Composable
fun fieldLabel(field: MeterField): String = stringResource(
  when (field) {
    MeterField.METER -> R.string.field_meter
    MeterField.CONTRACT -> R.string.field_contract
    MeterField.CUSTOMER -> R.string.field_customer
    MeterField.PHONE -> R.string.field_phone
    MeterField.ID_NUMBER -> R.string.field_id
    MeterField.ADDRESS -> R.string.field_address
    MeterField.REGION -> R.string.field_region
    MeterField.METER_TYPE -> R.string.field_type
    MeterField.LATITUDE -> R.string.field_latitude
    MeterField.LONGITUDE -> R.string.field_longitude
  },
)

/** The column's own header when it is known, else the field's name. */
@Composable
fun columnLabel(ref: ColumnRef, columns: List<ColumnInfo>): String {
  if (ref.isAny) return stringResource(R.string.any_column)
  val info = columns.firstOrNull { it.ref == ref }
  return info?.name?.let { LocalColumns.current.view.show(it) } ?: ref.label.ifBlank { ref.field?.let { fieldLabel(it) } ?: ref.nameKey.orEmpty() }
}

@Composable
fun describe(c: Condition, columns: List<ColumnInfo>): String {
  val column = columnLabel(c.column, columns)
  val values = c.values.joinToString(" ${stringResource(R.string.or)} ")
  return when (c.op) {
    CondOp.EQUALS -> stringResource(R.string.cond_equals, column, c.value)
    CondOp.NOT_EQUALS -> stringResource(R.string.cond_not_equals, column, c.value)
    CondOp.CONTAINS -> stringResource(R.string.cond_contains, column, c.value)
    CondOp.NOT_CONTAINS -> stringResource(R.string.cond_not_contains, column, c.value)
    CondOp.STARTS_WITH -> stringResource(R.string.cond_starts, column, c.value)
    CondOp.ENDS_WITH -> stringResource(R.string.cond_ends, column, c.value)
    CondOp.GREATER -> stringResource(R.string.cond_greater, column, c.value)
    CondOp.GREATER_OR_EQUAL -> stringResource(R.string.cond_greater_eq, column, c.value)
    CondOp.LESS -> stringResource(R.string.cond_less, column, c.value)
    CondOp.LESS_OR_EQUAL -> stringResource(R.string.cond_less_eq, column, c.value)
    CondOp.BETWEEN -> stringResource(R.string.cond_between, column, c.value, c.value2)
    CondOp.EMPTY -> stringResource(R.string.cond_empty, column)
    CondOp.NOT_EMPTY -> stringResource(R.string.cond_not_empty, column)
    CondOp.ANY_OF -> stringResource(R.string.cond_equals, column, values)
    CondOp.CONTAINS_WORD -> stringResource(R.string.cond_contains, column, c.value)
    CondOp.CONTAINS_ANY -> stringResource(R.string.cond_contains, column, values)
  }
}

private fun matches(cell: ma.amin.aisearch.core.data.MeterRowCell, ref: ColumnRef) =
  if (ref.field != null) cell.field == ref.field else MeterText.key(cell.columnName) == ref.nameKey

@Composable
private fun CardAction(label: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
  TextButton(onClick = onClick, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(4.dp))
    Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
  }
}

/**
 * One record as a card. A question that asked for particular columns gets exactly those, large. Otherwise the meter number
 * is on top, then the fields the person chose (or the first ones). The buttons copy, share and send what the card shows.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun RecordCard(
  record: MeterRowRecord,
  highlight: List<ColumnRef>,
  columns: List<ColumnInfo>,
  onClick: () -> Unit,
  maxOther: Int = 6,
) {
  val context = LocalContext.current
  val setup = LocalCardSetup.current
  val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
  val asked = highlight.filterNot { it.isAny }
  val report = LocalReportSettings.current
  val view = LocalColumns.current.view
  val every = record.cells.filter { it.value.isNotBlank() }
  // Hidden columns stay out of the card unless the question asked for them.
  val filled = every.filter { view.isShown(it.columnName) }

  // What the card shows: the big block(s) on top, then the rows under them.
  val top: List<Pair<String, String>>
  val rows: List<Pair<String, String>>
  var hidden = 0
  if (asked.isNotEmpty()) {
    top = asked.map { ref ->
      val cell = every.firstOrNull { matches(it, ref) }
      (cell?.columnName?.let { view.show(it) } ?: columnLabel(ref, columns)) to (cell?.value ?: "—")
    }
    rows = emptyList()
  } else {
    val head = listOf(MeterField.METER, MeterField.CONTRACT, MeterField.CUSTOMER)
      .firstNotNullOfOrNull { f -> filled.firstOrNull { it.field == f } } ?: filled.firstOrNull()
    top = listOfNotNull(head?.let { view.show(it.columnName) to it.value })
    // The customer and the address come first among the rest, whatever the file's column order.
    val others = filled.filter { it.columnIndex != head?.columnIndex }
      .sortedBy { if (it.field == MeterField.CUSTOMER) 0 else if (it.field == MeterField.ADDRESS) 1 else 2 }
    val chosen = setup.fields.mapNotNull { ref -> others.firstOrNull { matches(it, ref) } }.distinctBy { it.columnIndex }
    val shown = if (chosen.isNotEmpty()) chosen else others.take(maxOther)
    rows = shown.map { view.show(it.columnName) to it.value }
    hidden = others.size - shown.size
  }
  val source = stringResource(R.string.source_line, record.sourceName, record.sheetName, record.rowNumber)
  // One asked value is copied alone, ready to paste.
  val text = if (asked.size == 1) top.first().second else (top + rows).joinToString("\n") { "${it.first}: ${it.second}" }
  val copied = stringResource(R.string.copied)

  Card(
    modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column {
      for ((label, value) in top) {
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primary).padding(horizontal = 14.dp, vertical = 8.dp)) {
          Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f))
          Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimary)
        }
      }
      androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        CardAction(R.string.copy, Icons.Rounded.ContentCopy) {
          context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("record", text))
          android.widget.Toast.makeText(context, copied, android.widget.Toast.LENGTH_SHORT).show()
        }
        CardAction(R.string.share, Icons.Rounded.Share) {
          context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
        }
        CardAction(R.string.share_image, Icons.Rounded.Image) {
          // The picture follows the settings; a question that asked for particular values keeps exactly those.
          val chosen = if (asked.isEmpty()) recordCardContent(record, report, view, cardWords(context), source) else null
          val head = top.firstOrNull() ?: ("" to "")
          val content = chosen ?: CardContent(
            head.first, head.second, blocks = (top.drop(1) + rows).map { CardBlock.Line(it.first, it.second) },
            source = source, scale = report.cardSize.scale, theme = report.theme,
          )
          shareCardImage(context, content, rtl)
        }
        ma.amin.aisearch.core.data.Gps.position(record)?.let { at ->
          val noApp = stringResource(R.string.nearby_no_maps_app)
          CardAction(R.string.card_maps, Icons.Rounded.Place) { context.openMapsApp(at.lat, at.lon, noApp) }
        }
        val fix = LocalPositionFix.current
        CardAction(R.string.position_edit, Icons.Rounded.Place) { fix(record) }
        record.valueOf(MeterField.PHONE)?.trim()?.takeIf { p -> p.count { it.isDigit() } >= 8 }?.let { phone ->
          // Opens the dialer with the number; the person presses call. No permission needed.
          CardAction(R.string.card_call, Icons.Rounded.Call) {
            runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, android.net.Uri.fromParts("tel", phone, null))) }
          }
        }
      }
      Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((label, value) in rows) {
          Row(Modifier.fillMaxWidth()) {
            Text(
              label, modifier = Modifier.width(120.dp), style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
          }
        }
        if (asked.isNotEmpty()) {
          // A faint line to tell several answers apart.
          val who = listOf(MeterField.METER, MeterField.CUSTOMER).filter { f -> asked.none { it.field == f } }
            .mapNotNull { record.valueOf(it)?.takeIf { v -> v.isNotBlank() } }
          if (who.isNotEmpty()) Text(who.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Text(
            if (asked.isNotEmpty()) stringResource(R.string.all_fields) else if (hidden > 0) stringResource(R.string.more_fields, hidden) else "",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f),
          )
          if (asked.isEmpty()) {
            Text(
              stringResource(R.string.card_fields), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.clickable(onClick = setup.choose).padding(vertical = 6.dp, horizontal = 4.dp),
            )
          }
        }
        Text(source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
      }
    }
  }
}

/** Why a record matched, in plain words. Only an EXACT line says "exact"; approximate ones say so. */
@Composable
fun MatchLine(infos: List<ma.amin.aisearch.core.data.MatchInfo>) {
  for (m in infos.take(3)) {
    val column = m.column?.let { LocalColumns.current.view.show(it) }.orEmpty()
    val value = m.value.orEmpty()
    val text = when (m.kind) {
      ma.amin.aisearch.core.data.MatchKind.EXACT -> stringResource(R.string.match_exact, column, value)
      ma.amin.aisearch.core.data.MatchKind.NORMALIZED -> stringResource(R.string.match_normalized, column, value)
      ma.amin.aisearch.core.data.MatchKind.EDGE -> stringResource(R.string.match_edge, column, value)
      ma.amin.aisearch.core.data.MatchKind.WORD -> stringResource(R.string.match_word, column)
      ma.amin.aisearch.core.data.MatchKind.PARTIAL -> stringResource(R.string.match_partial, column)
      ma.amin.aisearch.core.data.MatchKind.POLICE -> stringResource(R.string.match_police, m.query.orEmpty(), value, m.detail.orEmpty())
      ma.amin.aisearch.core.data.MatchKind.APPROXIMATE -> stringResource(R.string.match_approx, ((m.score ?: 0.0) * 100).toInt().toString() + "%", column, value)
      ma.amin.aisearch.core.data.MatchKind.GPS -> stringResource(R.string.gps_nearby, (m.meters ?: 0.0).toInt())
    }
    val approximate = m.kind == ma.amin.aisearch.core.data.MatchKind.APPROXIMATE || m.kind == ma.amin.aisearch.core.data.MatchKind.PARTIAL
    Text(
      text, style = MaterialTheme.typography.labelSmall,
      color = if (approximate) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
    )
  }
}

/** Every field of one record, selectable, with copy and share. */
@Composable
fun RecordDetailDialog(record: MeterRowRecord, onDismiss: () -> Unit) {
  val context = LocalContext.current
  val view = LocalColumns.current.view
  val cells = record.cells.filter { it.value.isNotBlank() && view.isShown(it.columnName) }
  val text = cells.joinToString("\n") { "${view.show(it.columnName)}: ${it.value}" }
  val sourceLine = stringResource(R.string.source_line, record.sourceName, record.sheetName, record.rowNumber)
  val copied = stringResource(R.string.copied)
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.record_details)) },
    text = {
      Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(sourceLine, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        SelectionContainer {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (cell in cells) {
              Column {
                Text(
                  view.show(cell.columnName), style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(cell.value, style = MaterialTheme.typography.bodyLarge)
              }
              HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
          }
        }
      }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    dismissButton = {
      Row {
        IconButton(onClick = {
          val cm = context.getSystemService(ClipboardManager::class.java)
          cm.setPrimaryClip(ClipData.newPlainText("record", "$text\n$sourceLine"))
          android.widget.Toast.makeText(context, copied, android.widget.Toast.LENGTH_SHORT).show()
        }) { Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.copy)) }
        IconButton(onClick = {
          val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "$text\n$sourceLine")
          context.startActivity(Intent.createChooser(send, null))
        }) { Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.share)) }
      }
    },
  )
}

@Composable
fun exportLabels(): MeterExportLabels = MeterExportLabels(
  file = stringResource(R.string.col_file),
  sheet = stringResource(R.string.col_sheet),
  row = stringResource(R.string.col_row),
  generated = stringResource(R.string.generated),
  records = stringResource(R.string.records),
  rtl = LocalLayoutDirection.current == LayoutDirection.Rtl,
)

/**
 * An "Export" button with a menu: Excel, Word, PDF, CSV (each asks where to save) and Print. [request] is built when the
 * person picks a format, so it always matches what is on screen.
 */
@Composable
fun ExportButton(vm: AppViewModel, title: String, exporting: Boolean, request: () -> ExportRequest) {
  var open by remember { mutableStateOf(false) }
  var pending by remember { mutableStateOf<Pair<ExportFormat, ExportRequest>?>(null) }
  val labels = exportLabels()
  val generatedAt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date()) }
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  // The format picked, waiting for the person to choose the columns. Null format value = print.
  var choosing by remember { mutableStateOf<Pair<ExportFormat?, ExportRequest>?>(null) }
  val launchers = ExportFormat.entries.associateWith { format ->
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(format.mime)) { uri ->
      val p = pending
      pending = null
      if (uri != null && p != null) vm.export(uri, p.first, p.second, labels, generatedAt)
    }
  }
  val safeTitle = title.map { if (it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_') it else ' ' }.joinToString("").trim().ifEmpty { "export" }
  Box {
    OutlinedButton(onClick = { open = true }, enabled = !exporting) {
      if (exporting) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
      else Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(6.dp))
      Text(stringResource(R.string.export))
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
      val items = listOf(
        Triple(ExportFormat.XLSX, R.string.export_excel, Icons.Rounded.GridOn),
        Triple(ExportFormat.DOCX, R.string.export_word, Icons.Rounded.Description),
        Triple(ExportFormat.PDF, R.string.export_pdf, Icons.Rounded.PictureAsPdf),
        Triple(ExportFormat.CSV, R.string.export_csv, Icons.Rounded.TableChart),
      )
      for ((format, label, icon) in items) {
        DropdownMenuItem(
          text = { Text(stringResource(label)) },
          leadingIcon = { Icon(icon, contentDescription = null) },
          onClick = {
            open = false
            choosing = format to request()
          },
        )
      }
      DropdownMenuItem(
        text = { Text(stringResource(R.string.print)) },
        leadingIcon = { Icon(Icons.Rounded.Print, contentDescription = null) },
        onClick = {
          open = false
          choosing = null to request()
        },
      )
    }
  }
  choosing?.let { (format, base) ->
    val columns = vm.state.value.columns
    val view = LocalColumns.current.view
    val all = (base.columns + columns.map { it.ref }).distinct().mapNotNull { r -> columns.firstOrNull { it.ref == r }?.ref }
    val saved = remember(choosing) { ColumnPrefs.load(context, ColumnPrefs.EXPORT).mapNotNull { r -> all.firstOrNull { it == r } } }
    var source by remember(choosing) { mutableStateOf(base.includeSource) }
    ColumnsDialog(
      columns = columns, initial = saved.ifEmpty { all.filter { r -> columns.firstOrNull { it.ref == r }?.let { view.isShown(it.name) } != false } }, title = stringResource(R.string.export_columns),
      apply = stringResource(R.string.export), onDismiss = { choosing = null },
      extra = {
        Row(verticalAlignment = Alignment.CenterVertically) {
          androidx.compose.material3.Checkbox(checked = source, onCheckedChange = { source = it })
          Text(stringResource(R.string.export_source_columns))
        }
      },
    ) { chosen ->
      choosing = null
      // All columns in their own order is the default and is not stored, so new columns of new files appear too.
      ColumnPrefs.save(context, ColumnPrefs.EXPORT, if (chosen == all) emptyList() else chosen)
      val r = base.copy(columns = chosen, includeSource = source)
      if (format != null) {
        pending = format to r
        launchers.getValue(format).launch("$safeTitle.${format.extension}")
      } else {
        scope.launch {
          val file = File(context.cacheDir, "print.pdf")
          runCatching { vm.exportToFile(file, r, labels, generatedAt) }.onSuccess { printPdf(context, file, safeTitle) }
        }
      }
    }
  }
}

/** Hands a PDF file to Android's print dialog (a printer, or "Save as PDF"). */
fun printPdf(context: Context, file: File, title: String) {
  val manager = context.getSystemService(PrintManager::class.java) ?: return
  manager.print(title, PdfFilePrintAdapter(file, title), PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
}

/** Empty-state box with an icon-less message, centered. */
@Composable
fun EmptyMessage(text: String, modifier: Modifier = Modifier) {
  Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}
