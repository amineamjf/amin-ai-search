package ma.amin.aisearch.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import ma.amin.aisearch.R
import ma.amin.aisearch.data.MapTiles
import org.json.JSONObject
import java.io.ByteArrayInputStream

/**
 * The map screen's page (assets/map/map.html, ported from Meter Proof) inside a WebView. The page is local; it can reach
 * only what [MapTiles] lets through, and talks to the app through [MapBridge].
 */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun MeterMap(vm: AppViewModel, state: UiState, nearby: NearbyState, modifier: Modifier = Modifier, bottomPad: Int = 0) {
  val context = LocalContext.current
  val noMapsApp = stringResource(R.string.nearby_no_maps_app)
  val strings = mapStrings()
  val bridge = remember { MapBridge(context, strings) }
  bridge.onOpen = { id -> vm.showRecord(id) }
  bridge.onMaps = { lat, lon -> context.openMapsApp(lat, lon, noMapsApp) }
  bridge.meters = state.mapMeters?.json ?: "[]"
  val position = nearby.fix?.point
  bridge.state = JSONObject().apply {
    put("version", state.mapVersion)
    // Height of the app's panel over the bottom of the page, so nothing of the map hides under it.
    put("pad", bottomPad)
    if (position != null) {
      put("me", JSONObject().put("lat", position.lat).put("lon", position.lon))
      put("radius", nearby.radius)
    }
  }.toString()
  val view = remember { arrayOfNulls<WebView>(1) }
  LaunchedEffect(bridge.state) { view[0]?.evaluateJavascript("window.amin&&amin.update()", null) }
  AndroidView(
    modifier = modifier.testTag("nearby_map"),
    factory = { c ->
      WebView(c).also { web ->
        view[0] = web
        // Without this the WebView wraps its content, and the page (which fills its parent) ends up with no height.
        web.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        web.setBackgroundColor(Color.parseColor("#e8ecf1"))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = true
        web.settings.blockNetworkLoads = MapTiles.allowed(c) != true
        bridge.onOnline = { allowed -> web.post { web.settings.blockNetworkLoads = !allowed } }
        web.addJavascriptInterface(bridge, "Amin")
        web.webViewClient = object : WebViewClient() {
          override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

          override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (request.url.toString() == "https://amin.local/rtl.js") {
              val script = runCatching { c.assets.open("map/rtl.js") }.getOrElse { ByteArrayInputStream(ByteArray(0)) }
              return WebResourceResponse("application/javascript", "utf-8", 200, "OK", mapOf("Access-Control-Allow-Origin" to "*"), script)
            }
            return MapTiles.get(c, request)
          }
        }
        // The map's own drag and pinch must not be taken over by a parent.
        web.setOnTouchListener { v, e ->
          if (e.actionMasked == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true)
          false
        }
        web.loadUrl("file:///android_asset/map/map.html")
      }
    },
    onRelease = {
      view[0] = null
      it.destroy()
    },
  )
}

@Composable
private fun mapStrings(): String {
  val values = mapOf(
    "search" to R.string.map_search, "plan" to R.string.map_plan, "sat" to R.string.map_sat, "tilt" to R.string.map_tilt,
    "download" to R.string.map_download, "confirm" to R.string.map_confirm, "cache" to R.string.map_cache,
    "clearConfirm" to R.string.map_clear_confirm, "enable" to R.string.map_enable, "offline" to R.string.map_offline,
    "askTitle" to R.string.map_ask_title, "askText" to R.string.map_ask_text, "allow" to R.string.map_allow,
    "deny" to R.string.map_deny, "nodata" to R.string.map_nodata, "nosat" to R.string.map_nosat,
    "toobig" to R.string.map_toobig, "failed" to R.string.map_failed, "done" to R.string.map_done,
    "details" to R.string.map_details, "center" to R.string.map_center, "nohit" to R.string.map_nohit,
    "nolib" to R.string.map_nolib,
  ).mapValues { stringResource(it.value) }
  val language = LocalContext.current.resources.configuration.locales[0].language
  return JSONObject(values + ("lang" to language)).toString()
}

/** What the map page may ask of the app. Calls arrive on a WebView thread. */
class MapBridge(private val context: Context, private val texts: String) {
  @Volatile var meters: String = "[]"
  @Volatile var state: String = "{}"
  var onOpen: (Long) -> Unit = {}
  var onMaps: (Double, Double) -> Unit = { _, _ -> }
  var onOnline: (Boolean) -> Unit = {}
  private val main = android.os.Handler(android.os.Looper.getMainLooper())

  @JavascriptInterface fun strings(): String = texts
  @JavascriptInterface fun meters(): String = meters
  @JavascriptInterface fun state(): String = state
  @JavascriptInterface fun asked(): Boolean = MapTiles.allowed(context) != null
  @JavascriptInterface fun online(): Boolean = MapTiles.allowed(context) == true

  @JavascriptInterface fun setOnline(value: Boolean) {
    MapTiles.setAllowed(context, value)
    onOnline(value)
  }

  @JavascriptInterface fun open(id: String) {
    val row = id.toLongOrNull() ?: return
    main.post { onOpen(row) }
  }

  @JavascriptInterface fun maps(lat: Double, lon: Double) {
    main.post { onMaps(lat, lon) }
  }

  @JavascriptInterface fun cacheMb(): String = (MapTiles.sizeBytes(context) / (1024 * 1024)).toString()
  @JavascriptInterface fun clearCache() = MapTiles.clear(context)

  /** What the page has drawn, for the on-device tests. */
  @JavascriptInterface fun report(json: String) {
    lastReport = json
  }

  companion object {
    @Volatile var lastReport: String = ""
  }
}
