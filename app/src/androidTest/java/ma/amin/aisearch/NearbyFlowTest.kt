package ma.amin.aisearch

import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.hasText
import ma.amin.aisearch.ui.renderCard
import ma.amin.aisearch.ui.CardContent
import ma.amin.aisearch.ui.CardBlock
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import kotlinx.coroutines.runBlocking
import ma.amin.aisearch.data.MapTiles
import ma.amin.aisearch.ui.MapBridge
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertNotNull
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runners.MethodSorters
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.regex.Pattern

/**
 * The real "nearby meters" flow on an emulator, with synthetic records. CI feeds the emulator the position
 * 33.589900,-7.618900 (central Casablanca, so real streets are drawn). The order matters: the permission is refused first, then granted.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class NearbyFlowTest {
  @get:Rule val compose = createAndroidComposeRule<MainActivity>()

  private val instrumentation = InstrumentationRegistry.getInstrumentation()
  private val device = UiDevice.getInstance(instrumentation)
  private fun text(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

  private fun openNearby(button: String = "nearby_button") {
    val app = compose.activity.application as AminApp
    runBlocking {
      if (app.repository.imports().isEmpty()) {
        val file = File(app.cacheDir, "synthetic.csv")
        file.writeText(
          "id;Nom client;compteur;Commune;Latitude;Longitude\n" +
            "1;CLIENT SEVENTEEN;M17;TEST;33.590053;-7.618900\n" +
            "2;CLIENT ZERO;M0;TEST;33.589900;-7.618900\n" +
            "3;CLIENT FAR;M9;TEST;33.690000;-7.618900\n",
        )
        app.repository.import(Uri.fromFile(file)) {}
        app.imports.changed()
      }
    }
    compose.waitUntil(30_000) { compose.onAllNodesWithTag(button).fetchSemanticsNodes().isNotEmpty() }
    MapBridge.lastReport = ""
    compose.onNodeWithTag(button).performClick()
  }

  private fun tapSystemButton(id: String) {
    val button = device.wait(Until.findObject(By.res(Pattern.compile(".*:id/$id.*"))), 15_000)
    assertNotNull("permission dialog button $id", button)
    button.click()
  }

  /** On a timeout the screen and every text on it go to the log, so the cause can be read in CI. */
  private fun waitFor(value: String, millis: Long = 60_000) {
    try {
      compose.waitUntil(millis) { exists(value) }
    } catch (e: ComposeTimeoutException) {
      Log.i("SHOT", "waiting for: $value")
      compose.onAllNodes(hasText("", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
        .forEach { node -> Log.i("SHOT", "text ${node.config.getOrNull(SemanticsProperties.Text)}") }
      picture("failure")
      throw e
    }
  }

  private fun exists(value: String) = compose.onAllNodes(hasText(value, substring = true)).fetchSemanticsNodes().isNotEmpty()

  /** A small picture in the log (synthetic data only), so the screen can be looked at from the CI output. */
  private fun picture(name: String) {
    compose.waitForIdle()
    Thread.sleep(1000)
    val shot = instrumentation.uiAutomation.takeScreenshot() ?: return
    val small = Bitmap.createScaledBitmap(shot, 360, shot.height * 360 / shot.width, true)
    val bytes = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 60, it) }.toByteArray()
    Base64.encodeToString(bytes, Base64.NO_WRAP).chunked(3000).forEach { Log.i("SHOT", "$name $it") }
  }

  @Test fun a_refusedPermissionIsExplained() {
    openNearby()
    tapSystemButton("permission_deny_button")
    waitFor(text(R.string.nearby_denied))
    compose.onNodeWithText(text(R.string.nearby_app_settings)).assertExists()
    picture("denied")
  }

  private fun scrollTo(value: String) =
    compose.onNodeWithTag("nearby_list").performScrollToNode(hasText(value, substring = true))

  private fun findWebView(view: View): WebView? {
    if (view is WebView) return view
    if (view is ViewGroup) for (i in 0 until view.childCount) findWebView(view.getChildAt(i))?.let { return it }
    return null
  }

  private fun js(script: String): String {
    val latch = CountDownLatch(1)
    var result = ""
    instrumentation.runOnMainSync {
      findWebView(compose.activity.window.decorView)!!.evaluateJavascript(script) {
        result = it
        latch.countDown()
      }
    }
    latch.await(15, TimeUnit.SECONDS)
    return result
  }

  /** Waits for the page to say it has drawn what [accept] wants. */
  private fun waitForMap(what: String, accept: (JSONObject) -> Boolean) {
    var last = ""
    try {
      compose.waitUntil(90_000) {
        last = MapBridge.lastReport
        last.isNotEmpty() && accept(JSONObject(last))
      }
    } catch (e: ComposeTimeoutException) {
      Log.i("SHOT", "waiting for map: $what, last report: $last")
      picture("failure")
      throw e
    }
    Log.i("SHOT", "waiting for: map ok ($what) $last")
  }

  private fun allowTiles(value: Boolean) = MapTiles.setAllowed(instrumentation.targetContext, value)

  @Test fun b_withoutPermissionToDownloadThePositionsStillShow() {
    allowTiles(false)
    openNearby("map_button")
    waitForMap("positions on a blank background") { it.getString("style") == "blank" && it.getInt("meters") + it.getInt("clusters") > 0 }
    picture("offline")
  }

  @Test fun c_grantedPermissionShowsStreetsListsNearestFirstAndOpensTheRecord() {
    allowTiles(true)
    openNearby()
    tapSystemButton("permission_allow_foreground_only_button")
    waitFor(text(R.string.nearby_showing, 2, 2, 100))
    waitForMap("real streets and both meters") { it.getString("style") == "plan" && it.getInt("roads") > 0 && it.getInt("meters") >= 1 }
    Thread.sleep(3000)
    picture("streets")
    compose.onNodeWithTag("list_button").performClick()
    scrollTo("CLIENT ZERO")
    waitFor("1.  " + text(R.string.gps_probable, 0), 10_000)
    scrollTo("CLIENT SEVENTEEN")
    waitFor("2.  " + text(R.string.gps_nearby, 17), 10_000)
    assert(!exists("CLIENT FAR"))
    picture("list")
    compose.onNodeWithTag("list_close").performClick()
    compose.waitForIdle()
    Thread.sleep(1000)

    // The page really fills its place on screen, and its controls are inside it.
    assert(js("window.innerHeight").toDouble() > 500) { "the map does not fill the screen: ${js("window.innerHeight")}" }
    assert(js("document.getElementById('lay').getBoundingClientRect().width").toDouble() > 30)
    js("document.getElementById('lay').click()")
    picture("layers")
    js("document.getElementById('lay').click()")

    // A real finger tap on the meter's dot, then the card's button opens the app's own record details.
    val point = JSONArray(js("amin.screenPoint('M17')"))
    val web = IntArray(2)
    var density = 1f
    instrumentation.runOnMainSync {
      val view = findWebView(compose.activity.window.decorView)!!
      view.getLocationOnScreen(web)
      density = view.resources.displayMetrics.density
    }
    device.click(web[0] + (point.getDouble(0) * density).toInt(), web[1] + (point.getDouble(1) * density).toInt())
    Thread.sleep(1500)
    picture("card")
    // Meters a few metres apart are offered as a list first.
    js("(document.getElementById('open')||{}).id||[...document.querySelectorAll('#card .row')].find(r=>r.textContent.includes('M17')).click()")
    js("document.getElementById('open').click()")
    waitFor(text(R.string.record_details), 15_000)
    waitFor("CLIENT SEVENTEEN", 10_000)
    picture("detail")
    compose.onNodeWithText(text(R.string.close)).performClick()

    // The other layers draw too.
    for (layer in listOf("sat", "d3")) {
      MapBridge.lastReport = ""
      js("document.querySelector('[data-m=$layer]').click()")
      waitForMap(layer) { it.getString("style") == layer }
      Thread.sleep(4000)
      picture(layer)
    }
  }

  private fun shell(command: String) = device.executeShellCommand(command)

  /** A downloaded area must draw its streets with the network off, from what the download stored and nothing else. */
  @Test fun d_downloadedAreaDrawsStreetsWithoutNetwork() {
    allowTiles(true)
    openNearby()
    waitForMap("streets before the download") { it.getString("style") == "plan" && it.getInt("roads") > 0 }
    MapTiles.clear(instrumentation.targetContext)
    js("localStorage.setItem('boxes','[]')")
    // The first press counts the tiles, the second one downloads them.
    js("document.getElementById('dl').click()")
    compose.waitUntil(60_000) { js("document.getElementById('dl').textContent").contains("(") }
    Log.i("SHOT", "waiting for: download ${js("document.getElementById('dl').textContent")}")
    js("document.getElementById('dl').click()")
    compose.waitUntil(180_000) { js("JSON.parse(localStorage.getItem('boxes')||'[]').length") == "1" }
    Log.i("SHOT", "waiting for: map stored ${MapTiles.sizeBytes(instrumentation.targetContext)} bytes")
    try {
      shell("svc wifi disable")
      shell("svc data disable")
      Thread.sleep(3000)
      // A new page: nothing left in memory from before.
      MapBridge.lastReport = ""
      val asked = java.util.concurrent.atomic.AtomicInteger()
      MapTiles.trace = { if (asked.incrementAndGet() <= 40) Log.i("SHOT", "waiting for: request $it") }
      compose.activityRule.scenario.recreate()
      Log.i("SHOT", "waiting for: page reloading")
      waitForMap("streets with the network off") {
        it.getString("style") == "plan" && it.getInt("roads") > 0 && it.getInt("meters") >= 1
      }
      Thread.sleep(3000)
      picture("nonetwork")
    } finally {
      MapTiles.trace = null
      Log.i("SHOT", "waiting for: page errors ${js("JSON.stringify(amin.errors)+' rtl='+maplibregl.getRTLTextPluginStatus()")}")
      shell("svc wifi enable")
      shell("svc data enable")
    }
  }

  private fun ask(question: String) {
    compose.onNode(hasSetTextAction()).performTextInput(question)
    compose.onNodeWithContentDescription(text(R.string.send)).performClick()
  }

  /** One asked field alone, the full card with its buttons, the field and export choosers, and the card as a picture. */
  @Test fun e_cardsShowWhatWasAskedAndExportAsksForColumns() {
    compose.waitUntil(30_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
    ask("what is the compteur of SEVENTEEN")
    waitFor(text(R.string.all_fields), 20_000)
    waitFor("M17", 5_000)
    androidx.test.espresso.Espresso.closeSoftKeyboard()
    picture("onefield")

    ask("SEVENTEEN")
    waitFor(text(R.string.card_fields), 20_000)
    compose.onAllNodes(hasText(text(R.string.share_image))).onLast().assertExists()
    androidx.test.espresso.Espresso.closeSoftKeyboard()
    picture("fullcard")
    compose.onAllNodes(hasText(text(R.string.card_fields))).onLast().performScrollTo().performClick()
    waitFor(text(R.string.select_all), 10_000)
    picture("fields")
    compose.onNodeWithText(text(R.string.cancel)).performClick()

    compose.onAllNodes(hasText(text(R.string.export))).onLast().performScrollTo().performClick()
    compose.onNodeWithText(text(R.string.export_excel)).performClick()
    waitFor(text(R.string.export_columns), 10_000)
    picture("export")
    compose.onNodeWithText(text(R.string.cancel)).performClick()

    // The picture that is shared, drawn with Arabic and Latin text.
    val card = CardContent(
      titleLabel = "اسم الزبون", title = "CLIENT SEVENTEEN", meterLabel = "رقم العداد", meter = "M17",
      blocks = listOf(
        CardBlock.Line("العنوان", "حي السلام، زنقة 12"), CardBlock.Line("رقم العقد", "100001"),
        CardBlock.Chips(listOf("الماركة" to "MARQUE1", "القطر" to "15", "الجولة" to "101")), CardBlock.Line("الهاتف", "غير مسجل"),
      ),
      source = "synthetic.csv",
    )
    logImage(renderCard(card, true))
  }

  private fun logImage(image: Bitmap) {
    val bytes = ByteArrayOutputStream().also { Bitmap.createScaledBitmap(image, 360, image.height * 360 / image.width, true).compress(Bitmap.CompressFormat.JPEG, 70, it) }.toByteArray()
    Base64.encodeToString(bytes, Base64.NO_WRAP).chunked(3000).forEach { Log.i("SHOT", "image $it") }
  }

  /** The settings button on the main screen opens one screen for the files and the card picture, with a preview. */
  @Test fun f_settingsAreReachedFromTheMainScreen() {
    compose.waitUntil(30_000) { compose.onAllNodesWithTag("settings_button").fetchSemanticsNodes().isNotEmpty() }
    compose.onNodeWithTag("settings_button").performClick()
    waitFor(text(R.string.settings_excel), 10_000)
    picture("settings")
    compose.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("settings_preview"))
    compose.onNodeWithTag("settings_preview").performClick()
    compose.onNodeWithTag("settings_list").performScrollToNode(hasContentDescription(text(R.string.settings_preview)))
    picture("settings-preview")
    compose.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("settings_close"))
    compose.onNodeWithTag("settings_close").performClick()
  }
}
