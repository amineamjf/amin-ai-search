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
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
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
    compose.onNodeWithText(text(R.string.photo_choose)).performClick()
    compose.waitUntil(10_000) { monitor.hits > 0 }
    assertEquals(1, monitor.hits)
    instrumentation.removeMonitor(monitor)
    send()
  }

  /** The attached file waits for the person: sending it starts the work. */
  private fun send(request: String = "complete") {
    compose.waitUntil(10_000) { compose.onAllNodes(androidx.compose.ui.test.hasTestTag("pending_file")).fetchSemanticsNodes().isNotEmpty() }
    if (request.isNotEmpty()) compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput(request)
    compose.onNodeWithContentDescription(text(R.string.send)).performClick()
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

  /** Answers one system screen (file picker, "save as") with [uri], after [press] opens it. */
  private fun answer(filter: IntentFilter, uri: Uri, press: () -> Unit) {
    val monitor = instrumentation.addMonitor(filter, Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri)), true)
    press()
    compose.waitUntil(10_000) { monitor.hits > 0 }
    instrumentation.removeMonitor(monitor)
  }

  @Test fun d_anAttachedTableIsCompletedAndSavedAsExcel() {
    val table = File(app.cacheDir, "mine.csv").apply { writeText("Compteur;Nom\n4S2A181458802;\n4S2A191459902;CLIENT BTA\nZZZ999999;X\n") }
    answer(IntentFilter(Intent.ACTION_OPEN_DOCUMENT).apply { addDataType("*/*") }, Uri.fromFile(table)) {
      compose.onNodeWithContentDescription(text(R.string.table_attach)).performClick()
    }
    send()
    waitFor("Tableau complete - 3 lignes")
    waitFor(text(R.string.export_counts, 3, 3, 2, 0, 1, 0))
    picture("attached")
    val out = File(app.cacheDir, "completed.xlsx").apply { delete() }
    val save = text(R.string.export_save, "Excel")
    answer(IntentFilter(Intent.ACTION_CREATE_DOCUMENT).apply { addDataType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet") }, Uri.fromFile(out)) {
      compose.onNode(hasText(save)).performScrollTo().performClick()
    }
    waitFor(text(R.string.export_saved_rows, 3))
    val sheet = java.util.zip.ZipFile(out).use { it.getInputStream(it.getEntry("xl/worksheets/sheet1.xml")).readBytes().toString(Charsets.UTF_8) }
    for (expected in listOf("CLIENT ALPHA", "CLIENT BTA", "base = CLIENT BETA", "0001001", "ZZZ999999")) assert(expected in sheet) { "missing in the file: $expected" }
    picture("saved")
  }

  /** The camera: the camera app is stood in for, and writes its picture through the address the app gave it. */
  @Test fun e_aCameraPictureIsReadAndAMisreadNumberIsCorrectedByHand() {
    val picture = photo("camera.png", listOf(listOf("Compteur 4S2A181458802" to 80f), listOf("Compteur 4S2A191459999" to 80f)))
    val camera = object : Instrumentation.ActivityMonitor() {
      override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
        if (intent.action != MediaStore.ACTION_IMAGE_CAPTURE) return null
        @Suppress("DEPRECATION") val target = intent.getParcelableExtra<Uri>(MediaStore.EXTRA_OUTPUT)!!
        app.contentResolver.openOutputStream(target)!!.use { out -> File(picture.path!!).inputStream().use { it.copyTo(out) } }
        return Instrumentation.ActivityResult(Activity.RESULT_OK, Intent())
      }
    }
    instrumentation.addMonitor(camera)
    compose.onNodeWithContentDescription(text(R.string.photo_read)).performClick()
    compose.onNodeWithText(text(R.string.photo_take)).performClick()
    send()
    waitFor(text(R.string.export_counts, 2, 2, 1, 0, 1, 0))
    instrumentation.removeMonitor(camera)
    compose.onNode(hasText(text(R.string.review_open, 2))).performScrollTo().performClick()
    waitFor(text(R.string.review_attention, 1))
    picture("review")
    compose.onNode(hasText("4S2A191459999", substring = true) and hasClickAction()).performClick()
    compose.onNodeWithTag("cell_value").performTextReplacement("4S2A191459902")
    compose.onNodeWithText(text(R.string.review_apply)).performClick()
    waitFor("CLIENT BETA")
    waitFor(text(R.string.review_attention, 0))
    picture("corrected")
  }
}
