package ma.amin.aisearch.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ma.amin.aisearch.R
import ma.amin.aisearch.core.data.ExportPreview
import ma.amin.aisearch.core.data.ExportView
import ma.amin.aisearch.data.ExportFormat
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The answer to an export request: what the person's words became (the title of the file says it), the first rows and the counts, and
 * the button that writes the file. Nothing is saved before the person taps it; a message that follows ("now only Zirara") changes it.
 */
@Composable
fun ExportCardView(vm: AppViewModel, entryId: Long, card: ExportCard) {
  val labels = exportLabels()
  val generatedAt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date()) }
  val stamp = remember { SimpleDateFormat("yyyyMMdd", Locale.US).format(Date()) }
  val savers = ExportFormat.entries.associateWith { format ->
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(format.mime)) { uri ->
      if (uri != null) vm.saveExportCard(entryId, uri, labels, generatedAt)
    }
  }
  val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) vm.attachExportFile(entryId, uri)
  }

  var reviewing by rememberSaveable(entryId) { mutableStateOf(false) }
  val reviewed = (card.view as? ExportView.Ready)?.preview
  if (reviewing && reviewed != null) ReviewDialog(vm, entryId, card, reviewed) { reviewing = false }

  Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text(stringResource(R.string.export_card_title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
      if (card.undone) Text(stringResource(R.string.export_undone), style = MaterialTheme.typography.bodySmall)
      when (val view = card.view) {
        null -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        is ExportView.NeedsFile -> {
          Text(stringResource(R.string.export_needs_file))
          Button(onClick = { picker.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.export_attach)) }
        }
        is ExportView.NoKey -> {
          Text(stringResource(R.string.export_no_key), color = MaterialTheme.colorScheme.error)
          OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.export_attach)) }
        }
        is ExportView.Missing ->
          Text(stringResource(R.string.export_missing, view.columns.joinToString(", "), view.nearest.joinToString(", ")), color = MaterialTheme.colorScheme.error)
        is ExportView.TooManySheets -> Text(stringResource(R.string.export_too_many, view.count), color = MaterialTheme.colorScheme.error)
        is ExportView.Ready -> {
          val p = view.preview
          Preview(p)
          if (p.review.isNotEmpty()) {
            OutlinedButton(onClick = { reviewing = true }) { Text(stringResource(R.string.review_open, p.review.size)) }
          }
          val format = ExportFormat.entries.firstOrNull { it.extension == p.format } ?: ExportFormat.XLSX
          if (p.rowCount == 0) {
            Text(stringResource(R.string.export_empty))
          } else if (card.savedRows != null) {
            Text(stringResource(R.string.export_saved_rows, card.savedRows), fontWeight = FontWeight.Medium)
          }
          if (p.rowCount > 0) {
            Button(
              onClick = { savers.getValue(format).launch("${p.fileBase}_$stamp.${format.extension}") },
              enabled = !card.saving,
            ) {
              if (card.saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
              else Text(stringResource(R.string.export_save, formatName(format)))
            }
          }
          if (p.counts != null && card.fileLines != null) {
            if (card.spec.kind == "match_attached_file") {
              OutlinedButton(onClick = { vm.completeCard(entryId, false) }) { Text(stringResource(R.string.table_complete)) }
            } else if (!card.spec.correct && p.counts!!.differences > 0) {
              OutlinedButton(onClick = { vm.completeCard(entryId, true) }) { Text(stringResource(R.string.table_correct)) }
            }
          }
          if (p.counts != null && card.fileLines != null) OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.export_attach)) }
          Text(stringResource(R.string.export_tip), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
    }
  }
}

private fun formatName(f: ExportFormat) = when (f) {
  ExportFormat.XLSX -> "Excel"
  ExportFormat.DOCX -> "Word"
  ExportFormat.PDF -> "PDF"
  ExportFormat.CSV -> "CSV"
}

@Composable
private fun Preview(p: ExportPreview) {
  Text(p.title, fontWeight = FontWeight.Medium)
  val counts = p.counts
  if (p.diagnosis.isNotEmpty()) androidx.compose.foundation.text.selection.SelectionContainer { Text(p.diagnosis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline) }
  if (counts != null) {
    Text(stringResource(R.string.export_counts, counts.source, counts.output, counts.matched, counts.toVerify, counts.notFound, counts.duplicates))
    if (counts.filled > 0 || counts.differences > 0) {
      Text(stringResource(R.string.table_counts, counts.filled, counts.differences), style = MaterialTheme.typography.bodySmall)
    }
  } else {
    val rows = stringResource(R.string.export_rows, p.rowCount)
    val sheets = if (p.sheetCount > 1) " · " + stringResource(R.string.export_sheets_n, p.sheetCount) else ""
    val selected = if (p.selectedRows != p.rowCount) " · " + stringResource(R.string.export_selected, p.selectedRows) else ""
    Text(rows + sheets + selected, style = MaterialTheme.typography.bodySmall)
  }
  if (p.skipped.isNotEmpty()) Text(stringResource(R.string.export_skipped, p.skipped.joinToString(", ")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
  if (p.truncatedGroups > 0) Text(stringResource(R.string.export_truncated, p.truncatedGroups), style = MaterialTheme.typography.bodySmall)
  if (p.rows.isNotEmpty()) {
    // A small table: the file's own column names and its first rows (the same text the file will hold).
    Column(Modifier.horizontalScroll(rememberScrollState())) {
      Row { p.header.forEach { Cell(it, bold = true) } }
      HorizontalDivider()
      p.rows.forEach { row -> Row { p.header.indices.forEach { i -> Cell(row.getOrNull(i).orEmpty(), bold = false) } } }
    }
  }
}

@Composable
private fun Cell(text: String, bold: Boolean) {
  Text(
    text, Modifier.width(104.dp).padding(end = 8.dp, top = 2.dp, bottom = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
    style = MaterialTheme.typography.bodySmall, fontWeight = if (bold) FontWeight.Bold else null,
  )
}
