package ma.amin.aisearch.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ma.amin.aisearch.R
import ma.amin.aisearch.core.data.Gps
import ma.amin.aisearch.core.data.MeterField
import ma.amin.aisearch.core.data.MeterRowRecord

/** Opens the position dialog for a record. */
val LocalPositionFix = staticCompositionLocalOf<(MeterRowRecord) -> Unit> { {} }

/** Paste the right coordinates of one meter; [suggested] is the last position searched for. */
@Composable
fun PositionDialog(vm: AppViewModel, record: MeterRowRecord, suggested: Gps.Point?, onDismiss: () -> Unit) {
  val context = LocalContext.current
  var text by remember { mutableStateOf(suggested?.let { "${it.lat}, ${it.lon}" }.orEmpty()) }
  var corrected by remember { mutableStateOf(false) }
  LaunchedEffect(record.rowId) { corrected = vm.originalPosition(record.rowId) != null }
  val point = Gps.parse(text)?.center
  val old = Gps.position(record)
  val saved = stringResource(R.string.position_saved)
  val refused = stringResource(R.string.position_refused)
  fun apply(value: Gps.Point?) {
    vm.setPosition(record.rowId, value) { ok -> Toast.makeText(context, if (ok) saved else refused, Toast.LENGTH_LONG).show() }
    onDismiss()
  }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.position_title)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          listOfNotNull(record.valueOf(MeterField.METER), record.valueOf(MeterField.CUSTOMER)).joinToString(" · "),
          style = MaterialTheme.typography.titleSmall,
        )
        Text(old?.let { stringResource(R.string.position_current, "${it.lat}, ${it.lon}") } ?: stringResource(R.string.position_none))
        OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text(stringResource(R.string.position_paste)) })
        if (point != null && old != null) Text(stringResource(R.string.position_distance, Gps.distanceMeters(old, point).toInt()))
        if (corrected) TextButton(onClick = { apply(null) }) { Text(stringResource(R.string.position_undo)) }
      }
    },
    confirmButton = { TextButton(onClick = { apply(point) }, enabled = point != null) { Text(stringResource(R.string.position_save)) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
  )
}
