package ma.amin.aisearch.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ma.amin.aisearch.R
import ma.amin.aisearch.core.data.ColumnView
import ma.amin.aisearch.core.data.MeterText

/** The column choices in force, and how to open the screen that changes them. */
data class ColumnSettings(val view: ColumnView = ColumnView(), val edit: () -> Unit = {})

val LocalColumns = compositionLocalOf { ColumnSettings() }

/** Kept on this phone (column names only, no records), so it survives updates. */
object ColumnViewPrefs {
  private fun prefs(c: Context) = c.getSharedPreferences("column_view", Context.MODE_PRIVATE)

  fun load(c: Context, language: String): ColumnView {
    val p = prefs(c)
    val names = p.getString("names", "").orEmpty().split('\n').mapNotNull { line ->
      val tab = line.indexOf('\t')
      if (tab > 0) line.substring(0, tab) to line.substring(tab + 1) else null
    }.toMap()
    fun set(key: String) = p.getString(key, "").orEmpty().split('\n').filter { it.isNotEmpty() }.toSet()
    return ColumnView(names, set("hidden"), set("not_searched"), language)
  }

  fun save(c: Context, view: ColumnView) {
    prefs(c).edit()
      .putString("names", view.names.entries.joinToString("\n") { "${it.key}\t${it.value}" })
      .putString("hidden", view.hidden.joinToString("\n"))
      .putString("not_searched", view.notSearched.joinToString("\n"))
      .apply()
  }
}

/** Every column of the imported files: its name on screen, whether it is shown, and whether a search looks in it. */
@Composable
fun ColumnSettingsDialog(load: suspend () -> List<String>, view: ColumnView, onDismiss: () -> Unit, onSave: (ColumnView) -> Unit) {
  var headers by remember { mutableStateOf<List<String>>(emptyList()) }
  var names by remember { mutableStateOf(view.names) }
  var hidden by remember { mutableStateOf(view.hidden) }
  var skipped by remember { mutableStateOf(view.notSearched) }
  LaunchedEffect(Unit) { headers = load().filter { MeterText.key(it).isNotEmpty() }.distinctBy { MeterText.key(it) } }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.columns_settings)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.columns_settings_hint), style = MaterialTheme.typography.bodySmall)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          items(headers, key = { MeterText.key(it) }) { header ->
            val key = MeterText.key(header)
            Column(Modifier.fillMaxWidth()) {
              OutlinedTextField(
                value = names[key] ?: view.copy(names = emptyMap()).show(header),
                onValueChange = { names = names + (key to it.replace("\n", " ").replace("\t", " ")) },
                label = { Text(header) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
              )
              Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = key !in hidden, onCheckedChange = { hidden = if (it) hidden - key else hidden + key })
                Text(stringResource(R.string.column_shown), Modifier.weight(1f))
                Checkbox(checked = key !in skipped, onCheckedChange = { skipped = if (it) skipped - key else skipped + key })
                Text(stringResource(R.string.column_searched), Modifier.weight(1f))
              }
              HorizontalDivider()
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = { onSave(view.copy(names = names.filterValues { it.isNotBlank() }, hidden = hidden, notSearched = skipped)) }) {
        Text(stringResource(R.string.apply))
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
  )
}
