package ma.amin.aisearch.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ma.amin.aisearch.R
import ma.amin.aisearch.core.data.ExportPreview
import ma.amin.aisearch.core.data.ReportColors
import ma.amin.aisearch.core.data.ReviewRow

private fun color(hex: String) = Color(0xFF000000 or hex.toLong(16))

/**
 * Every line of an attached table's result, with the colours the Excel file will have. A value that came from the person's table can
 * be tapped and retyped; the line is then looked up again. Nothing is changed in the database.
 */
@Composable
fun ReviewDialog(vm: AppViewModel, entryId: Long, card: ExportCard, preview: ExportPreview, onClose: () -> Unit) {
  var onlyAttention by rememberSaveable { mutableStateOf(false) }
  var editing by remember { mutableStateOf<Pair<ReviewRow, Int>?>(null) }
  val attention = preview.review.count { it.needsAttention }
  val shown = if (onlyAttention) preview.review.filter { it.needsAttention } else preview.review

  Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
    Surface(Modifier.fillMaxSize()) {
      Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          FilterChip(selected = !onlyAttention, onClick = { onlyAttention = false }, label = { Text(stringResource(R.string.review_all, preview.review.size)) })
          FilterChip(selected = onlyAttention, onClick = { onlyAttention = true }, label = { Text(stringResource(R.string.review_attention, attention)) })
          if (card.saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
          TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        }
        Text(stringResource(R.string.review_hint), style = MaterialTheme.typography.bodySmall)
        if (preview.rowCount > preview.review.size) Text(stringResource(R.string.review_first_rows, preview.review.size), style = MaterialTheme.typography.bodySmall)
        LazyColumn(Modifier.fillMaxSize().testTag("review_list"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          items(shown, key = { it.source }) { row ->
            Card(Modifier.fillMaxWidth()) {
              val tint = when (row.tone) { 1 -> color(ReportColors.VERIFY.first); 2 -> color(ReportColors.PROBLEM.first); else -> null }
              Column((if (tint != null) Modifier.background(tint) else Modifier).fillMaxWidth().padding(10.dp)) {
                for ((c, label) in preview.header.withIndex()) {
                  val value = row.cells.getOrNull(c).orEmpty()
                  val observation = c == preview.header.lastIndex
                  if (observation && value.isEmpty()) continue
                  val fill = row.fills[c]?.let(::color) ?: if (value.isEmpty()) color(ReportColors.YELLOW) else tint
                  val editable = preview.editable.getOrNull(c) != null && !card.saving
                  val text = if (fill != null) Color(0xFF1B1B1B) else Color.Unspecified
                  Row(
                    (if (fill != null) Modifier.background(fill) else Modifier).fillMaxWidth()
                      .clickable(enabled = editable) { editing = row to c }.padding(vertical = if (editable) 6.dp else 2.dp),
                  ) {
                    Text(label, Modifier.weight(0.38f), color = text, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                    Text(value.ifEmpty { "—" } + if (editable) "  ✎" else "", Modifier.weight(0.62f), color = text, style = MaterialTheme.typography.bodyMedium)
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  editing?.let { (row, c) ->
    var value by remember(row, c) { mutableStateOf(row.cells.getOrNull(c).orEmpty()) }
    AlertDialog(
      onDismissRequest = { editing = null },
      title = { Text(preview.header[c]) },
      text = { OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth().testTag("cell_value"), singleLine = true) },
      confirmButton = { TextButton(onClick = { vm.editCell(entryId, row.source, c, value); editing = null }) { Text(stringResource(R.string.review_apply)) } },
      dismissButton = { TextButton(onClick = { editing = null }) { Text(stringResource(R.string.cancel)) } },
    )
  }
}
