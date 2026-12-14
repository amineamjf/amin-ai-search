package ma.amin.aisearch.data

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import ma.amin.aisearch.core.data.OcrWord
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/** Reads the text of a photo on the phone itself (the Latin-script model ships inside the app: no network, nothing leaves the phone). */
class OcrReader(private val context: Context) {
  suspend fun read(uri: Uri): Page {
    val image = InputImage.fromFilePath(context, uri)
    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    return try {
      suspendCancellableCoroutine { cont ->
        recognizer.process(image)
          .addOnSuccessListener { text -> cont.resume(page(text)) }
          .addOnFailureListener { cont.resumeWithException(it) }
      }
    } finally {
      recognizer.close()
    }
  }

  /** The lines of the photo, and its words with their positions, turned so that the text runs level. */
  class Page(val lines: List<String>, val words: List<OcrWord>)

  private fun page(text: Text): Page {
    val lines = text.textBlocks.flatMap { it.lines }
    val angles = lines.mapNotNull { line ->
      val p = line.cornerPoints ?: return@mapNotNull null
      atan2((p[1].y - p[0].y).toDouble(), (p[1].x - p[0].x).toDouble())
    }.sorted()
    val angle = angles.getOrElse(angles.size / 2) { 0.0 }
    val words = lines.flatMap { it.elements }.mapNotNull { e ->
      val p = e.cornerPoints ?: return@mapNotNull null
      val x = p.sumOf { it.x }.toDouble() / p.size
      val y = p.sumOf { it.y }.toDouble() / p.size
      val w = hypot((p[1].x - p[0].x).toDouble(), (p[1].y - p[0].y).toDouble())
      val h = hypot((p[3].x - p[0].x).toDouble(), (p[3].y - p[0].y).toDouble())
      val cx = x * cos(angle) + y * sin(angle)
      val cy = y * cos(angle) - x * sin(angle)
      OcrWord(e.text, (cx - w / 2).toFloat(), (cy - h / 2).toFloat(), (cx + w / 2).toFloat(), (cy + h / 2).toFloat())
    }
    return Page(lines.map { it.text }, words)
  }
}
