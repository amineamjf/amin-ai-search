package ma.amin.aisearch

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.util.Base64
import android.util.Log
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * The photo button on a real Android: the picture the picker returns is read by the OCR that ships in the app, looked up in the
 * database and shown. Only the system's picker screen is replaced (its answer is given directly). Synthetic data and pictures.
 */
class ZImageFlowTest {
  @get:Rule val compose = createAndroidComposeRule<MainActivity>()
  private val instrumentation = InstrumentationRegistry.getInstrumentation()
  private fun text(id: Int, vararg args: Any) = compose.activity.getString(id, *args)
  private val app get() = compose.activity.application as AminApp

  @Before fun database() {
    runBlocking {
      app.repository.imports().forEach { app.repository.deleteImport(it.id) }
      val file = File(app.cacheDir, "contracts.csv")
      file.writeText(
        "Num Cta Abt;Titulaire;Sdm Actu;Commune;No Tel 1 Cli\n" +
          "0001001;CLIENT ALPHA;4S2A181458802;SIDI KACEM;0600000001\n" +
          "0001002;CLIENT BETA;4S2A191459902;ZIRARA;0600000002\n",
      )
      app.repository.import(Uri.fromFile(file)) {}
    }
    app.imports.changed()
    compose.waitUntil(30_000) { compose.onAllNodesWithContentDescription(text(R.string.photo_read)).fetchSemanticsNodes().isNotEmpty() }
  }

  @After fun clean() {
    runBlocking { app.repository.imports().forEach { app.repository.deleteImport(it.id) } }
  }

  /** A picture with the given words at the given positions, like a printed page photographed flat. */
  private fun photo(name: String, lines: List<List<Pair<String, Float>>>): Uri {
    val bitmap = Bitmap.createBitmap(1600, 200 + lines.size * 90, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(Color.WHITE)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 44f }
    lines.forEachIndexed { row, cells -> cells.forEach { (value, x) -> canvas.drawText(value, x, 120f + row * 90f, paint) } }
    val file = File(app.cacheDir, name)
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return Uri.fromFile(file)
  }

  private fun pick(uri: Uri) {
    val filter = IntentFilter(Intent.ACTION_GET_CONTENT).apply { addDataType("image/*"); addCategory(Intent.CATEGORY_OPENABLE) }
    val monitor = instrumentation.addMonitor(filter, Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri)), true)
    compose.onNodeWithContentDescription(text(R.string.photo_read)).performClick()
    compose.waitUntil(10_000) { monitor.hits > 0 }
    assertEquals(1, monitor.hits)
    instrumentation.removeMonitor(monitor)
  }

  private fun waitFor(value: String) {
    try {
      compose.waitUntil(60_000) { compose.onAllNodes(hasText(value, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: ComposeTimeoutException) {
      Log.i("SHOT", "waiting for: $value")
      compose.onAllNodes(hasText("", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
        .forEach { node -> Log.i("SHOT", "text ${node.config.getOrNull(SemanticsProperties.Text)}") }
      throw e
    }
  }

  private fun picture(name: String) {
    compose.waitForIdle()
    Thread.sleep(1000)
    val shot = instrumentation.uiAutomation.takeScreenshot() ?: return
    val small = Bitmap.createScaledBitmap(shot, 360, shot.height * 360 / shot.width, true)
    val bytes = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 60, it) }.toByteArray()
    Base64.encodeToString(bytes, Base64.NO_WRAP).chunked(3000).forEach { Log.i("SHOT", "$name $it") }
  }

  @Test fun a_billPhotoIsReadAndItsNumbersAreLookedUp() {
    pick(
      photo(
        "bill.png",
        listOf(
          listOf("FACTURE D'EAU" to 80f),
          listOf("Compteur : 4S2A181458802" to 80f),
          listOf("Compteur : 4S2A191459902" to 80f),
          listOf("Date : 14/12/2026" to 80f),
        ),
      ),
    )
    waitFor(text(R.string.export_counts, 2, 2, 2, 0, 0, 0))
    waitFor("CLIENT ALPHA")
    picture("bill")
    // the same numbers, completed into a table
    compose.onNode(hasText(text(R.string.table_complete))).performScrollTo().performClick()
    waitFor("Tableau complete - 2 lignes")
    picture("billcomplete")
  }

  @Test fun b_tablePhotoIsRebuiltAndCompleted() {
    pick(
      photo(
        "table.png",
        listOf(
          listOf("Compteur" to 80f, "Nom" to 620f, "Commune" to 1150f),
          listOf("4S2A181458802" to 80f),
          listOf("4S2A191459902" to 80f, "CLIENT BETA" to 620f),
        ),
      ),
    )
    waitFor("Tableau complete - 2 lignes")
    waitFor("CLIENT ALPHA")
    waitFor("ZIRARA")
    picture("table")
  }

  @Test fun c_aPhotoWithoutNumbersIsExplained() {
    pick(photo("empty.png", listOf(listOf("Bonjour" to 80f))))
    waitFor(text(R.string.photo_nothing))
    compose.onAllNodes(hasText(text(R.string.photo_nothing))).onLast().assertExists()
  }
}
