package ma.amin.aisearch

import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import android.util.Log
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.geometry.Offset
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import kotlinx.coroutines.runBlocking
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
 * 34.200000,-5.700000. The order matters: the permission is refused first, then granted.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class NearbyFlowTest {
  @get:Rule val compose = createAndroidComposeRule<MainActivity>()

  private val instrumentation = InstrumentationRegistry.getInstrumentation()
  private val device = UiDevice.getInstance(instrumentation)
  private fun text(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

  private fun openNearby() {
    val app = compose.activity.application as AminApp
    runBlocking {
      if (app.repository.imports().isEmpty()) {
        val file = File(app.cacheDir, "synthetic.csv")
        file.writeText(
          "id;Nom client;compteur;Commune;Latitude;Longitude\n" +
            "1;CLIENT SEVENTEEN;M17;TEST;34.200153;-5.700000\n" +
            "2;CLIENT ZERO;M0;TEST;34.200000;-5.700000\n" +
            "3;CLIENT FAR;M9;TEST;34.300000;-5.700000\n",
        )
        app.repository.import(Uri.fromFile(file)) {}
        app.imports.changed()
      }
    }
    compose.waitUntil(30_000) { compose.onAllNodesWithTag("nearby_button").fetchSemanticsNodes().isNotEmpty() }
    compose.onNodeWithTag("nearby_button").performClick()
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

  @Test fun b_grantedPermissionListsNearestFirstAndOpensTheRecord() {
    openNearby()
    tapSystemButton("permission_allow_foreground_only_button")
    waitFor(text(R.string.nearby_showing, 2, 2, 100))
    picture("results")
    scrollTo("CLIENT ZERO")
    waitFor("1.  " + text(R.string.gps_probable, 0), 10_000)
    picture("nearest")
    scrollTo("CLIENT SEVENTEEN")
    waitFor("2.  " + text(R.string.gps_nearby, 17), 10_000)
    assert(!exists("CLIENT FAR"))
    scrollTo("CLIENT ZERO")
    compose.onNodeWithText("CLIENT ZERO", substring = true).performClick()
    waitFor(text(R.string.record_details), 10_000)
    picture("detail")
    compose.onNodeWithText(text(R.string.close)).performClick()
    // Bring the complete map into the viewport before tapping the nearest marker at the GPS point.
    scrollTo(text(R.string.offline_map_not_loaded))
    compose.onNodeWithTag("nearby_map").performScrollTo()
    compose.onNodeWithTag("nearby_map").performTouchInput { click(Offset(center.x, center.y * 1.92f)) }
    waitFor(text(R.string.record_details), 10_000)
    waitFor("CLIENT ZERO", 10_000)
    picture("maptap")
  }
}
