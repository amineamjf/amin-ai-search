package ma.amin.aisearch.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import ma.amin.aisearch.R
import ma.amin.aisearch.core.data.ColumnRef
import ma.amin.aisearch.core.data.Gps
import ma.amin.aisearch.core.data.MeterField
import kotlin.math.hypot
import kotlin.math.min

private fun Context.granted(permission: String) =
  ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

/** Asks for the location permission only when the person presses a button, then locates. */
@Composable
private fun rememberLocate(vm: AppViewModel): () -> Unit {
  val context = LocalContext.current
  val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
    val fine = context.granted(Manifest.permission.ACCESS_FINE_LOCATION)
    if (fine || context.granted(Manifest.permission.ACCESS_COARSE_LOCATION)) vm.locateNearby(precise = fine) else vm.nearbyDenied()
  }
  return {
    if (context.granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
      vm.locateNearby(precise = true)
    } else {
      launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
  }
}

@Composable
fun NearbyButton(vm: AppViewModel, modifier: Modifier = Modifier) {
  val locate = rememberLocate(vm)
  OutlinedButton(onClick = locate, modifier = modifier.testTag("nearby_button")) {
    Icon(Icons.Rounded.MyLocation, contentDescription = null, Modifier.size(18.dp).padding(end = 4.dp))
    Text(stringResource(R.string.nearby_button))
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NearbyScreen(vm: AppViewModel, state: UiState, nearby: NearbyState) {
  val context = LocalContext.current
  val locate = rememberLocate(vm)
  BackHandler { vm.closeNearby() }
  Surface(Modifier.fillMaxSize()) {
    LazyColumn(
      Modifier.testTag("nearby_list"), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      item {
        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(onClick = { vm.closeNearby() }) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.nearby_back))
          }
          Text(
            stringResource(R.string.nearby_title), Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
          )
          if (!nearby.refining) TextButton(onClick = locate) { Text(stringResource(R.string.nearby_retry)) }
        }
      }
      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          val problem = when (nearby.phase) {
            NearbyPhase.DENIED -> R.string.nearby_denied
            NearbyPhase.LOCATION_OFF -> R.string.nearby_off
            NearbyPhase.NO_FIX -> R.string.nearby_no_fix
            NearbyPhase.FAILED -> R.string.nearby_failed
            else -> null
          }
          if (problem != null) Text(stringResource(problem), color = MaterialTheme.colorScheme.error)
          if (nearby.phase == NearbyPhase.DENIED || nearby.coarseOnly) {
            OutlinedButton(onClick = {
              context.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            }) { Text(stringResource(R.string.nearby_app_settings)) }
          }
          if (nearby.phase == NearbyPhase.LOCATION_OFF) {
            Button(onClick = { context.open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) {
              Text(stringResource(R.string.nearby_location_settings))
            }
          }
          if (nearby.refining) {
            Text(stringResource(if (nearby.fix == null) R.string.nearby_locating else R.string.nearby_refining))
            LinearProgressIndicator(Modifier.fillMaxWidth())
          }
          nearby.fix?.let {
            Text(stringResource(R.string.nearby_accuracy, it.accuracyMeters), style = MaterialTheme.typography.bodySmall)
          }
          if (nearby.coarseOnly && nearby.phase != NearbyPhase.DENIED) {
            Text(stringResource(R.string.nearby_coarse), color = MaterialTheme.colorScheme.error)
          }
          if (nearby.phase != NearbyPhase.DENIED) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              for (meters in listOf(50, 100, 300, 1000)) {
                FilterChip(
                  selected = nearby.radius == meters, onClick = { vm.setNearbyRadius(meters) },
                  label = { Text(stringResource(R.string.nearby_radius, meters)) },
                )
              }
            }
          }
        }
      }
      val center = nearby.fix?.point
      if (center != null && nearby.searched && nearby.phase == NearbyPhase.READY) {
        item {
          when {
            nearby.withCoordinates == 0 -> Text(stringResource(R.string.nearby_no_coordinates), color = MaterialTheme.colorScheme.error)
            nearby.total == 0 -> Text(stringResource(R.string.nearby_none, nearby.radius))
            else -> Column {
              Text(
                stringResource(R.string.nearby_showing, nearby.results.size, nearby.total, nearby.radius),
                style = MaterialTheme.typography.labelLarge,
              )
              Text(stringResource(R.string.gps_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
          }
        }
        // Below the message, so "nothing found" is never pushed off a small screen by the map.
        item { OfflineVectorMapPanel(nearby) { vm.showDetail(it) } }
        itemsIndexed(nearby.results, key = { _, n -> n.record.rowId }) { index, n ->
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val label = if (n.closeness == Gps.Closeness.PROBABLE) R.string.gps_probable else R.string.gps_nearby
            Text("${index + 1}.  " + stringResource(label, n.meters.toInt()), fontWeight = FontWeight.Bold)
            RecordCard(
              n.record, listOf(ColumnRef.of(MeterField.CUSTOMER), ColumnRef.of(MeterField.METER)), state.columns,
              onClick = { vm.showDetail(n.record) }, maxOther = 2,
            )
            Gps.position(n.record)?.let { p ->
              val missing = stringResource(R.string.nearby_no_maps_app)
              TextButton(onClick = {
                val uri = Uri.parse("geo:${p.lat},${p.lon}?q=${p.lat},${p.lon}")
                context.open(Intent(Intent.ACTION_VIEW, uri), missing)
              }) { Text(stringResource(R.string.nearby_open_maps)) }
            }
          }
        }
      }
    }
  }
}

private fun Context.open(intent: Intent, failure: String? = null) {
  try {
    startActivity(intent)
  } catch (e: ActivityNotFoundException) {
    if (failure != null) Toast.makeText(this, failure, Toast.LENGTH_LONG).show()
  }
}

/** Your position in the middle, north up, the searched radius as a ring and each meter as its number in the list. */
@Composable
private fun PositionMap(vm: AppViewModel, center: Gps.Point, nearby: NearbyState) {
  val measurer = rememberTextMeasurer()
  val colors = MaterialTheme.colorScheme
  val points = nearby.results.mapNotNull { n -> Gps.position(n.record)?.let { n to Gps.offsetMeters(center, it) } }
  val radius = nearby.radius.toDouble()
  val ringLabel = stringResource(R.string.nearby_radius, nearby.radius)
  fun place(width: Float, height: Float, offset: Pair<Double, Double>): Offset {
    val scale = (min(width, height) / 2 * 0.9f) / radius.toFloat()
    return Offset(width / 2 + offset.first.toFloat() * scale, height / 2 - offset.second.toFloat() * scale)
  }
  Column {
    Canvas(
      Modifier.fillMaxWidth().height(300.dp).testTag("nearby_map").pointerInput(points) {
        detectTapGestures { tap ->
          points.map { (n, o) ->
            val at = place(size.width.toFloat(), size.height.toFloat(), o)
            n to hypot(at.x - tap.x, at.y - tap.y)
          }.minByOrNull { it.second }?.takeIf { it.second <= 24.dp.toPx() }?.let { vm.showDetail(it.first.record) }
        }
      },
    ) {
      val middle = Offset(size.width / 2, size.height / 2)
      val outer = size.minDimension / 2 * 0.9f
      drawRect(colors.surfaceContainerHigh)
      drawCircle(colors.outline, outer, middle, style = Stroke(1.dp.toPx()))
      drawCircle(colors.outlineVariant, outer / 2, middle, style = Stroke(1.dp.toPx()))
      nearby.fix?.let {
        drawCircle(colors.primary.copy(alpha = 0.15f), min(outer * it.accuracyMeters / radius.toFloat(), outer), middle)
      }
      drawText(measurer, "N ↑", Offset(8.dp.toPx(), 8.dp.toPx()), TextStyle(color = colors.onSurface, fontSize = 13.sp))
      drawText(measurer, ringLabel, Offset(8.dp.toPx(), size.height - 24.dp.toPx()), TextStyle(color = colors.onSurface, fontSize = 13.sp))
      drawCircle(colors.primary, 6.dp.toPx(), middle)
      // Farthest first, so the nearest number stays on top where several share a building.
      for (i in points.indices.reversed()) {
        val at = place(size.width, size.height, points[i].second)
        drawCircle(colors.tertiary, 11.dp.toPx(), at)
        val number = measurer.measure("${i + 1}", TextStyle(color = colors.onTertiary, fontSize = 11.sp, fontWeight = FontWeight.Bold))
        drawText(number, topLeft = Offset(at.x - number.size.width / 2, at.y - number.size.height / 2))
      }
      // Your position last, as a ring: a meter at zero metres keeps its number visible inside it.
      drawCircle(colors.primary, 15.dp.toPx(), middle, style = Stroke(3.dp.toPx()))
    }
    Text(stringResource(R.string.nearby_map_note), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
  }
}
