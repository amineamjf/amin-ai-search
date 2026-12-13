package ma.amin.aisearch.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.FileProvider
import java.io.File

/** What a card says: its big line at the top, the rows under it and where the record comes from. */
data class CardContent(val titleLabel: String, val title: String, val rows: List<Pair<String, String>>, val source: String)

private const val WIDTH = 1080
private const val PAD = 56

/** The card drawn as a picture, with Android's own text layout so Arabic is shaped and aligned correctly. */
fun renderCard(content: CardContent, rtl: Boolean): Bitmap {
  fun paint(size: Float, color: Int, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
    textSize = size
    this.color = color
    if (bold) typeface = Typeface.DEFAULT_BOLD
  }
  fun layout(text: String, paint: TextPaint): StaticLayout {
    val direction = if (rtl) TextDirectionHeuristics.FIRSTSTRONG_RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR
    // Numbers and Latin names stay left-to-right inside, but sit on the side the app's language reads from.
    val textRtl = direction.isRtl(text, 0, text.length)
    return StaticLayout.Builder.obtain(text, 0, text.length, paint, WIDTH - 2 * PAD)
      .setTextDirection(direction)
      .setAlignment(if (textRtl == rtl) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_OPPOSITE)
      .build()
  }
  val headLabel = layout(content.titleLabel, paint(36f, Color.parseColor("#C9DBF5")))
  val head = layout(content.title.ifBlank { "—" }, paint(88f, Color.WHITE, true))
  val rows = content.rows.map { (k, v) -> layout(k, paint(32f, Color.parseColor("#5B6B82"))) to layout(v, paint(46f, Color.parseColor("#0F172A"))) }
  val source = layout(content.source, paint(28f, Color.parseColor("#7A889C")))
  val headHeight = PAD + headLabel.height + head.height + PAD / 2
  val height = headHeight + rows.sumOf { it.first.height + it.second.height + 38 } + source.height + 2 * PAD
  val bitmap = Bitmap.createBitmap(WIDTH, height.coerceAtMost(8000), Bitmap.Config.ARGB_8888)
  val canvas = Canvas(bitmap)
  canvas.drawColor(Color.WHITE)
  val band = Paint().apply { color = Color.parseColor("#0F4C9C") }
  canvas.drawRect(0f, 0f, WIDTH.toFloat(), headHeight.toFloat(), band)
  var y = PAD / 2
  fun draw(l: StaticLayout) {
    canvas.save()
    canvas.translate(PAD.toFloat(), y.toFloat())
    l.draw(canvas)
    canvas.restore()
    y += l.height
  }
  draw(headLabel)
  draw(head)
  y = headHeight + PAD / 2
  val line = Paint().apply { color = Color.parseColor("#DCE3EE"); strokeWidth = 2f }
  for ((k, v) in rows) {
    draw(k)
    draw(v)
    y += 18
    canvas.drawLine(PAD.toFloat(), y.toFloat(), (WIDTH - PAD).toFloat(), y.toFloat(), line)
    y += 20
  }
  draw(source)
  return bitmap
}

/** Offers the card picture to the app the person chooses. Only this one file is readable by it. */
fun shareCardImage(context: Context, content: CardContent, rtl: Boolean) {
  val folder = File(context.cacheDir, "share").apply { mkdirs() }
  val file = File(folder, "card.png")
  file.outputStream().use { renderCard(content, rtl).compress(Bitmap.CompressFormat.PNG, 100, it) }
  val uri = FileProvider.getUriForFile(context, context.packageName + ".share", file)
  val send = Intent(Intent.ACTION_SEND).setType("image/png")
    .putExtra(Intent.EXTRA_STREAM, uri)
    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
  send.clipData = ClipData.newRawUri("card", uri)
  context.startActivity(Intent.createChooser(send, null))
}
