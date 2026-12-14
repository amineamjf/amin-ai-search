package ma.amin.aisearch.ui

import android.Manifest
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Map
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import ma.amin.aisearch.R
import ma.amin.aisearch.core.data.Gps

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

@Composable
fun MapButton(vm: AppViewModel) {
  OutlinedButton(onClick = { vm.openMap() }, modifier = Modifier.testTag("map_button")) {
    Icon(Icons.Rounded.Map, contentDescription = null, Modifier.size(18.dp).padding(end = 4.dp))
    Text(stringResource(R.string.map_button))
  }
}

/**
 * The map on the whole screen. Over it: the back button, what needs saying, and one bottom panel with the radius and the
 * list of the closest meters, which opens on demand.
 */
@Composable
fun NearbyScreen(vm: AppViewModel, state: UiState, nearby: NearbyState) {
  val context = LocalContext.current
  val locate = rememberLocate(vm)
  var listOpen by remember { mutableStateOf(false) }
  var panelHeight by remember { mutableIntStateOf(0) }
  val density = LocalDensity.current.density
  BackHandler { if (listOpen) listOpen = false else vm.closeNearby() }
  val browsing = nearby.phase == NearbyPhase.BROWSE
  val ready = nearby.fix != null && nearby.searched && nearby.phase == NearbyPhase.READY
  Surface(Modifier.fillMaxSize()) {
    Box {
      MeterMap(vm, state, nearby, Modifier.fillMaxSize(), bottomPad = (panelHeight / density).toInt())

      Surface(Modifier.align(AbsoluteAlignment.TopLeft).padding(8.dp), shape = CircleShape, shadowElevation = 4.dp) {
        IconButton(onClick = { vm.closeNearby() }) {
          Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.nearby_back))
        }
      }

      val problem = when (nearby.phase) {
        NearbyPhase.DENIED -> R.string.nearby_denied
        NearbyPhase.LOCATION_OFF -> R.string.nearby_off
        NearbyPhase.NO_FIX -> R.string.nearby_no_fix
        NearbyPhase.FAILED -> R.string.nearby_failed
        else -> null
      }
      if (problem != null || nearby.refining || nearby.coarseOnly) {
        Card(Modifier.align(Alignment.TopCenter).padding(start = 12.dp, end = 12.dp, top = 68.dp)) {
          Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
              Text(
                stringResource(if (nearby.fix == null) R.string.nearby_locating else R.string.nearby_refining),
                style = MaterialTheme.typography.bodySmall,
              )
              LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (nearby.coarseOnly && nearby.phase != NearbyPhase.DENIED) {
              Text(stringResource(R.string.nearby_coarse), color = MaterialTheme.colorScheme.error)
            }
          }
        }
      }

      if (!listOpen) {
        Surface(
          Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { panelHeight = it.height },
          shadowElevation = 8.dp,
        ) {
          Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            val summary = when {
              ready && nearby.withCoordinates == 0 -> stringResource(R.string.nearby_no_coordinates)
              ready && nearby.total == 0 -> stringResource(R.string.nearby_none, nearby.radius)
              ready && nearby.beyondRadius -> stringResource(R.string.nearby_closest, nearby.radius)
              ready -> stringResource(R.string.nearby_showing, nearby.results.size, nearby.total, nearby.radius)
              browsing -> state.mapMeters?.let {
                stringResource(if (it.count == 0) R.string.nearby_no_coordinates else R.string.map_count, it.count)
              }
              else -> null
            }
            if (summary != null) Text(summary, style = MaterialTheme.typography.labelLarge)
            if (ready) {
              nearby.fix?.let { Text(stringResource(R.string.nearby_accuracy, it.accuracyMeters), style = MaterialTheme.typography.bodySmall) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
              if (ready && nearby.results.isNotEmpty()) {
                Button(onClick = { listOpen = true }, modifier = Modifier.testTag("list_button")) {
                  Text(stringResource(R.string.map_list, nearby.results.size))
                }
              }
              if (browsing) {
                Button(onClick = locate) { Text(stringResource(R.string.nearby_button)) }
              } else if (!nearby.refining) {
                TextButton(onClick = locate) { Text(stringResource(R.string.nearby_retry)) }
              }
              if (!browsing && nearby.phase != NearbyPhase.DENIED) {
                for (meters in listOf(50, 100, 300, 1000, 5000)) {
                  FilterChip(
                    selected = nearby.radius == meters, onClick = { vm.setNearbyRadius(meters) },
                    label = { Text(stringResource(R.string.nearby_radius, meters)) },
                  )
                }
              }
            }
          }
        }
      } else if (ready) {
        Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.75f), shadowElevation = 12.dp) {
          Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
              Text(stringResource(R.string.nearby_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
              TextButton(onClick = { listOpen = false }, modifier = Modifier.testTag("list_close")) { Text(stringResource(R.string.close)) }
            }
            LazyColumn(
              Modifier.fillMaxSize().testTag("nearby_list"),
              contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              item {
                Text(stringResource(R.string.gps_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
              }
              itemsIndexed(nearby.results, key = { _, n -> n.record.rowId }) { index, n ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  val label = if (n.closeness == Gps.Closeness.PROBABLE) R.string.gps_probable else R.string.gps_nearby
                  Text("${index + 1}.  " + stringResource(label, n.meters.toInt()), fontWeight = FontWeight.Bold)
                  // The card's own Maps button opens this meter in the phone's map app.
                  RecordCard(n.record, emptyList(), state.columns, onClick = { vm.showDetail(n.record) }, maxOther = 2)
                }
              }
            }
          }
        }
      }
    }
  }
}

fun Context.openMapsApp(lat: Double, lon: Double, failure: String) =
  open(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lon?q=$lat,$lon")), failure)

private fun Context.open(intent: Intent, failure: String? = null) {
  try {
    startActivity(intent)
  } catch (e: ActivityNotFoundException) {
    if (failure != null) Toast.makeText(this, failure, Toast.LENGTH_LONG).show()
  }
}
