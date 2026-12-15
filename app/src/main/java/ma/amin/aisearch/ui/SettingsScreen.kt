package ma.amin.aisearch.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ma.amin.aisearch.R
import ma.amin.aisearch.core.data.ColumnView
import ma.amin.aisearch.core.data.ExportColumn
import ma.amin.aisearch.core.data.ExportLook
import ma.amin.aisearch.core.data.ExportPlanner
import ma.amin.aisearch.core.data.MeterText
import ma.amin.aisearch.core.data.ReportTheme

/** The name on screen of a report column: the person's name for the database column that holds it, else the report's name. */
fun columnName(column: ExportColumn, headers: List<String>, view: ColumnView): String {
  val key = ExportPlanner.resolve(column, headers)?.nameKey
  val header = headers.firstOrNull { MeterText.key(it) == key }
  return header?.let { view.show(it) } ?: ExportLook.label(column)
}

private fun <T> List<T>.moved(item: T, by: Int): List<T> {
  val at = indexOf(item)
  val to = (at + by).coerceIn(0, size - 1)
  return toMutableList().apply { removeAt(at); add(to, item) }
}

/** Everything that changes the look of the files and of the card picture, in one place. Each change is kept at once. */
@Composable
fun SettingsScreen(
  settings: ReportSettings,
  view: ColumnView,
  load: suspend () -> List<String>,
  onColumnNames: () -> Unit,
  onChange: (ReportSettings) -> Unit,
  onDismiss: () -> Unit,
) {
  var headers by remember { mutableStateOf<List<String>>(emptyList()) }
  var preview by remember { mutableStateOf(false) }
  LaunchedEffect(view) { headers = load() }
  val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

  // With no file imported yet every column is offered; afterwards only those the files have.
  val available = ExportColumn.entries.filter { it != ExportColumn.MAPS_LINK && (headers.isEmpty() || ExportPlanner.resolve(it, headers) != null) }
  val chosen = settings.excelColumns.filter { it in available }
  val excel = chosen + available.filter { it !in chosen }

  Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    Surface(Modifier.fillMaxSize()) {
      LazyColumn(Modifier.systemBarsPadding().testTag("settings_list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.settings_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("settings_close")) { Text(stringResource(R.string.close)) }
          }
        }
        item { Section(R.string.settings_names) }
        item { OutlinedButton(onClick = onColumnNames) { Text(stringResource(R.string.columns_settings)) } }

        item { Section(R.string.settings_excel) }
        item {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.settings_excel_color), Modifier.weight(1f))
            for (theme in ReportTheme.entries) {
              Box(
                Modifier.size(36.dp).testTag("theme_${theme.name}")
                  .border(3.dp, if (theme == settings.theme) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape)
                  .padding(5.dp).background(Color(android.graphics.Color.parseColor("#" + theme.title)), CircleShape)
                  .clickable { onChange(settings.copy(theme = theme)) },
              )
            }
          }
        }
        item { Text(stringResource(R.string.settings_excel_hint), style = MaterialTheme.typography.bodySmall) }
        itemsIndexed(excel, key = { _, c -> "x" + c.name }) { _, column ->
          val on = column in chosen
          ItemRow(
            columnName(column, headers, view), on,
            onToggle = { checked -> onChange(settings.copy(excelColumns = if (checked) chosen + column else (chosen - column).ifEmpty { chosen })) },
            onMove = if (on) { by -> onChange(settings.copy(excelColumns = chosen.moved(column, by))) } else null,
          )
        }

        item { Section(R.string.settings_image) }
        itemsIndexed(settings.cardOrder, key = { _, i -> "c" + i.name }) { _, item ->
          val fixed = item == CardItem.NAME || item == CardItem.METER
          ItemRow(
            cardItemName(item, headers, view), item !in settings.cardOff,
            onToggle = { checked -> onChange(settings.copy(cardOff = if (checked) settings.cardOff - item else settings.cardOff + item)) },
            onMove = if (fixed) null else { by -> onChange(settings.copy(cardOrder = settings.cardOrder.moved(item, by))) },
          )
        }
        item {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.settings_size), Modifier.weight(1f))
            for ((size, label) in listOf(CardSize.SMALL to R.string.size_small, CardSize.MEDIUM to R.string.size_medium, CardSize.LARGE to R.string.size_large)) {
              FilterChip(selected = size == settings.cardSize, onClick = { onChange(settings.copy(cardSize = size)) }, label = { Text(stringResource(label)) })
            }
          }
        }
        item { OutlinedButton(onClick = { preview = !preview }, modifier = Modifier.testTag("settings_preview")) { Text(stringResource(R.string.settings_preview)) } }
        if (preview) {
          item {
            val content = sampleCard(settings, headers, view)
            val bitmap = remember(content) { renderCard(content, rtl).asImageBitmap() }
            Image(bitmap, contentDescription = stringResource(R.string.settings_preview), modifier = Modifier.fillMaxWidth())
          }
        }
      }
    }
  }
}

@Composable
private fun Section(title: Int) {
  Column(Modifier.padding(top = 14.dp, bottom = 6.dp)) {
    HorizontalDivider()
    Text(stringResource(title), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
  }
}

@Composable
private fun ItemRow(label: String, on: Boolean, onToggle: (Boolean) -> Unit, onMove: ((Int) -> Unit)?) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f))
    if (onMove != null) {
      IconButton(onClick = { onMove(-1) }) { Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.move_up)) }
      IconButton(onClick = { onMove(1) }) { Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.move_down)) }
    }
    Switch(checked = on, onCheckedChange = onToggle)
  }
}
