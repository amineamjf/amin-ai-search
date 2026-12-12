package ma.amin.aisearch.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ma.amin.aisearch.core.data.Gps
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private data class MapCoordinate(val lon: Double, val lat: Double)
private data class OfflineVectorMap(val lines: List<List<MapCoordinate>>, val name: String) {
  val coordinates: List<MapCoordinate> get() = lines.flatten()
}

private const val OFFLINE_MAP_LIMIT = 35L * 1024L * 1024L
private fun offlineMapFile(context: Context) = File(context.filesDir, "amin-offline-map.geojson")

private fun readOfflineMap(context: Context): OfflineVectorMap? = runCatching {
  val file = offlineMapFile(context)
  if (!file.isFile || file.length() <= 0L || file.length() > OFFLINE_MAP_LIMIT) return null
  parseOfflineGeoJson(file.readText(Charsets.UTF_8), file.name)
}.getOrNull()

private fun parseOfflineGeoJson(source: String, name: String): OfflineVectorMap {
  val root = JSONObject(source)
  val lines = mutableListOf<List<MapCoordinate>>()
  fun line(array: JSONArray?) {
    if (array == null) return
    val points = buildList {
      for (i in 0 until array.length()) {
        val pair = array.optJSONArray(i) ?: continue
        if (pair.length() < 2) continue
        val lon = pair.optDouble(0, Double.NaN)
        val lat = pair.optDouble(1, Double.NaN)
        if (lon.isFinite() && lat.isFinite() && lon in -180.0..180.0 && lat in -90.0..90.0) add(MapCoordinate(lon, lat))
      }
    }
    if (points.size >= 2) lines.add(points)
  }
  fun geometry(type: String, coordinates: JSONArray?) {
    if (coordinates == null) return
    when (type) {
      "LineString" -> line(coordinates)
      "MultiLineString", "Polygon" -> for (i in 0 until coordinates.length()) line(coordinates.optJSONArray(i))
      "MultiPolygon" -> for (p in 0 until coordinates.length()) {
        val polygon = coordinates.optJSONArray(p) ?: continue
        for (r in 0 until polygon.length()) line(polygon.optJSONArray(r))
      }
    }
  }
  fun addGeometry(g: JSONObject?) {
    if (g == null) return
    when (g.optString("type")) {
      "GeometryCollection" -> {
        val items = g.optJSONArray("geometries") ?: return
        for (i in 0 until items.length()) addGeometry(items.optJSONObject(i))
      }
      else -> geometry(g.optString("type"), g.optJSONArray("coordinates"))
    }
  }
  when (root.optString("type")) {
    "FeatureCollection" -> {
      val features = root.optJSONArray("features") ?: JSONArray()
      for (i in 0 until features.length()) addGeometry(features.optJSONObject(i)?.optJSONObject("geometry"))
    }
    "Feature" -> addGeometry(root.optJSONObject("geometry"))
    else -> addGeometry(root)
  }
  require(lines.isNotEmpty())
  require(lines.sumOf { it.size } <= 1_500_000)
  return OfflineVectorMap(lines, name)
}

/** Local GeoJSON basemap. The imported file stays in this app's private storage and is drawn without network access. */
@Composable
fun OfflineVectorMapPanel(nearby: NearbyState, onMeterClick: (ma.amin.aisearch.core.data.MeterRowRecord) -> Unit) {
  val context = LocalContext.current
  var map by remember { mutableStateOf(readOfflineMap(context)) }
  val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
    if (uri != null) {
      runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
          val out = java.io.ByteArrayOutputStream()
          val buffer = ByteArray(64 * 1024)
          var total = 0L
          while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= OFFLINE_MAP_LIMIT)
            out.write(buffer, 0, count)
          }
          out.toByteArray()
        } ?: error(context.getString(ma.amin.aisearch.R.string.offline_map_read_failed))
        val displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "offline-map.geojson"
        val parsed = parseOfflineGeoJson(bytes.toString(Charsets.UTF_8), displayName)
        val target = offlineMapFile(context)
        val temp = File(context.filesDir, "amin-offline-map.tmp")
        temp.writeBytes(bytes)
        if (target.exists()) target.delete()
        check(temp.renameTo(target)) { context.getString(ma.amin.aisearch.R.string.offline_map_save_failed) }
        parsed
      }.onSuccess {
        map = it
        Toast.makeText(context, context.getString(ma.amin.aisearch.R.string.offline_map_saved), Toast.LENGTH_LONG).show()
      }.onFailure {
        Toast.makeText(context, it.message ?: context.getString(ma.amin.aisearch.R.string.offline_map_import_failed), Toast.LENGTH_LONG).show()
      }
    }
  }
  val meters = nearby.results.mapNotNull { item -> Gps.position(item.record)?.let { item to MapCoordinate(it.lon, it.lat) } }
  val current = nearby.fix?.point?.let { MapCoordinate(it.lon, it.lat) }
  val all = (map?.coordinates ?: emptyList()) + meters.map { it.second } + listOfNotNull(current)
  val minLon = all.minOfOrNull { it.lon } ?: 0.0
  val maxLon = all.maxOfOrNull { it.lon } ?: 1.0
  val minLat = all.minOfOrNull { it.lat } ?: 0.0
  val maxLat = all.maxOfOrNull { it.lat } ?: 1.0
  val lonSpan = max(0.00001, maxLon - minLon)
  val latSpan = max(0.00001, maxLat - minLat)
  val lineColor = MaterialTheme.colorScheme.outline
  val meterColor = MaterialTheme.colorScheme.tertiary
  val userColor = MaterialTheme.colorScheme.primary
  val mapBackground = MaterialTheme.colorScheme.surfaceVariant
  val markerCore = MaterialTheme.colorScheme.surface
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      OutlinedButton(onClick = { picker.launch(arrayOf("application/geo+json", "application/json", "application/octet-stream", "*/*")) }) {
        Text(if (map == null) context.getString(ma.amin.aisearch.R.string.offline_map_import) else context.getString(ma.amin.aisearch.R.string.offline_map_change))
      }
      if (map != null) Text(stringResource(ma.amin.aisearch.R.string.offline_map_local), color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp))
    }
    Text(
      map?.let { context.getString(ma.amin.aisearch.R.string.offline_map_details, it.name, it.lines.size) } ?: context.getString(ma.amin.aisearch.R.string.offline_map_not_loaded),
      style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Canvas(
      Modifier.fillMaxWidth().height(330.dp).pointerInput(meters, minLon, maxLon, minLat, maxLat) {
        detectTapGestures { tap ->
          val width = size.width.toFloat()
          val height = size.height.toFloat()
          val scale = min(width / lonSpan.toFloat(), height / latSpan.toFloat()) * 0.92f
          val usedW = lonSpan.toFloat() * scale
          val usedH = latSpan.toFloat() * scale
          val left = (width - usedW) / 2f
          val top = (height - usedH) / 2f
          meters.map { (item, point) ->
            val at = Offset(left + ((point.lon - minLon).toFloat() * scale), top + ((maxLat - point.lat).toFloat() * scale))
            item to (at - tap).getDistance()
          }.minByOrNull { it.second }?.takeIf { it.second < 28.dp.toPx() }?.let { onMeterClick(it.first.record) }
        }
      }.testTag("nearby_map"),
    ) {
      drawRect(mapBackground)
      val scale = min(size.width / lonSpan.toFloat(), size.height / latSpan.toFloat()) * 0.92f
      val usedW = lonSpan.toFloat() * scale
      val usedH = latSpan.toFloat() * scale
      val left = (size.width - usedW) / 2f
      val top = (size.height - usedH) / 2f
      fun project(p: MapCoordinate) = Offset(left + ((p.lon - minLon).toFloat() * scale), top + ((maxLat - p.lat).toFloat() * scale))
      map?.lines?.forEach { segment ->
        val path = Path()
        segment.forEachIndexed { index, coordinate ->
          val at = project(coordinate)
          if (index == 0) path.moveTo(at.x, at.y) else path.lineTo(at.x, at.y)
        }
        drawPath(path, lineColor, style = Stroke(width = 1.2.dp.toPx()))
      }
      meters.forEach { (_, coordinate) ->
        val at = project(coordinate)
        drawCircle(meterColor, 6.dp.toPx(), at)
        drawCircle(markerCore, 2.dp.toPx(), at)
      }
      current?.let {
        val at = project(it)
        drawCircle(userColor.copy(alpha = 0.18f), 15.dp.toPx(), at)
        drawCircle(userColor, 7.dp.toPx(), at)
        drawCircle(markerCore, 2.dp.toPx(), at)
      }
    }
    Text(
      context.getString(ma.amin.aisearch.R.string.offline_map_points, meters.size, context.getString(if (current != null) ma.amin.aisearch.R.string.offline_map_gps_ready else ma.amin.aisearch.R.string.offline_map_gps_missing)),
      style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}
