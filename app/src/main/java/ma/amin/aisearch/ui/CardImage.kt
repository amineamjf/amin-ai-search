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
import ma.amin.aisearch.R
import java.io.File
import ma.amin.aisearch.core.data.ReportTheme

/** A row of the card picture: a label with its value, or a few short values side by side. */
sealed class CardBlock {
  data class Line(val label: String, val value: String) : CardBlock()
  data class Chips(val items: List<Pair<String, String>>) : CardBlock()
}

/** What a card picture says: the name band, the big meter number, the rows under them and where the record comes from. */
data class CardContent(
  val titleLabel: String, val title: String, val meterLabel: String = "", val meter: String = "",
  val blocks: List<CardBlock> = emptyList(), val source: String = "", val scale: Float = 1f, val theme: ReportTheme = ReportTheme.BLUE,
)

private const val WIDTH = 1080
private const val PAD = 56
private const val QUALITY = 2

/** The card drawn as a picture, with Android's own text layout so Arabic is shaped and aligned correctly. */
fun renderCard(content: CardContent, rtl: Boolean): Bitmap {
  val scale = content.scale
  val theme = content.theme
  fun paint(size: Float, color: String, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
    textSize = size * scale
    this.color = Color.parseColor(color)
    if (bold) typeface = Typeface.DEFAULT_BOLD
  }
  fun layout(text: String, paint: TextPaint, width: Int = WIDTH - 2 * PAD, center: Boolean = false): StaticLayout {
    val direction = if (rtl) TextDirectionHeuristics.FIRSTSTRONG_RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR
    // Numbers and Latin names stay left-to-right inside, but sit on the side the app's language reads from.
    val textRtl = direction.isRtl(text, 0, text.length)
    val alignment = if (center) Layout.Alignment.ALIGN_CENTER else if (textRtl == rtl) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_OPPOSITE
    return StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setTextDirection(direction).setAlignment(alignment).build()
  }
  val dark = "#0D1B2E"
  val muted = "#68778E"

  // Everything is measured first, then drawn with the same steps: each part knows its height and how to draw itself at y.
  class Part(val height: Int, val draw: (Canvas, Float) -> Unit)
  fun Canvas.put(l: StaticLayout, x: Float, y: Float) {
    save()
    translate(x, y)
    l.draw(this)
    restore()
  }
  fun fill(color: String) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.parseColor(color) }
  val line = Paint().apply { color = Color.parseColor("#E5EAF2"); strokeWidth = 2f }
  val parts = ArrayList<Part>()

  if (content.title.isNotEmpty()) {
    val label = layout(content.titleLabel, paint(32f, "#C9DBF5"))
    val head = layout(content.title, paint(64f, "#FFFFFF", true))
    val h = PAD / 2 + label.height + head.height + PAD / 2
    parts += Part(h) { c, y ->
      c.drawRect(0f, y, WIDTH.toFloat(), y + h, fill("#" + theme.title))
      c.put(label, PAD.toFloat(), y + PAD / 2)
      c.put(head, PAD.toFloat(), y + PAD / 2 + label.height)
    }
  }
  if (content.meter.isNotEmpty()) {
    val label = layout(content.meterLabel, paint(32f, muted), center = true)
    val number = layout(content.meter, paint(96f, "#" + theme.title, true), center = true)
    val h = PAD / 2 + label.height + number.height + PAD / 2
    parts += Part(h) { c, y ->
      c.drawRect(0f, y, WIDTH.toFloat(), y + h, fill("#" + theme.soft))
      c.put(label, PAD.toFloat(), y + PAD / 2)
      c.put(number, PAD.toFloat(), y + PAD / 2 + label.height)
    }
  }
  for (block in content.blocks) {
    when (block) {
      is CardBlock.Line -> {
        // label on the reading side, value beside it; a long address wraps in its own column
        val labelWidth = 330
        val valueWidth = WIDTH - 2 * PAD - labelWidth - 24
        val label = layout(block.label, paint(34f, muted), labelWidth)
        val value = layout(block.value, paint(42f, dark, true), valueWidth)
        val h = maxOf(label.height, value.height) + 44
        parts += Part(h) { c, y ->
          c.put(label, (if (rtl) WIDTH - PAD - labelWidth else PAD).toFloat(), y + (h - label.height) / 2)
          c.put(value, (if (rtl) PAD else WIDTH - PAD - valueWidth).toFloat(), y + (h - value.height) / 2)
          c.drawLine(PAD.toFloat(), y + h, (WIDTH - PAD).toFloat(), y + h, line)
        }
      }
      is CardBlock.Chips -> {
        val gap = 20
        val count = block.items.size
        val width = (WIDTH - 2 * PAD - gap * (count - 1)) / count
        val texts = block.items.map { (k, v) -> layout(k, paint(30f, muted), width - 16, true) to layout(v, paint(46f, dark, true), width - 16, true) }
        val h = texts.maxOf { it.first.height + it.second.height } + 32
        parts += Part(h + 40) { c, y ->
          for ((i, pair) in texts.withIndex()) {
            val slot = if (rtl) count - 1 - i else i
            val x = (PAD + slot * (width + gap)).toFloat()
            c.drawRoundRect(x, y + 20, x + width, y + 20 + h, 24f, 24f, fill("#F4F6FA"))
            c.put(pair.first, x + 8, y + 36)
            c.put(pair.second, x + 8, y + 36 + pair.first.height)
          }
        }
      }
    }
  }
  if (content.source.isNotEmpty()) {
    val source = layout(content.source, paint(28f, "#7A889C"))
    parts += Part(source.height + 36) { c, y -> c.put(source, PAD.toFloat(), y + 24) }
  }

  val height = (parts.sumOf { it.height } + PAD / 2).coerceIn(PAD, 8000)
  // Drawn at twice the layout size, so the picture stays sharp when it is opened full screen or sent to others.
  val bitmap = Bitmap.createBitmap(WIDTH * QUALITY, height * QUALITY, Bitmap.Config.ARGB_8888)
  val canvas = Canvas(bitmap)
  canvas.scale(QUALITY.toFloat(), QUALITY.toFloat())
  canvas.drawColor(Color.WHITE)
  var y = 0f
  for (part in parts) {
    part.draw(canvas, y)
    y += part.height
  }
  return bitmap
}

/**
 * The card picture, in one tap: saved in the phone's gallery (Pictures/Amin AI), copied so it can be pasted in a message, and offered
 * to the app the person chooses. Every picture has its own name, so no app shows an older one.
 */
fun shareCardImage(context: Context, content: CardContent, rtl: Boolean) {
  val bitmap = renderCard(content, rtl)
  val name = "Amin_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.ROOT).format(java.util.Date()) + ".png"
  val values = android.content.ContentValues().apply {
    put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
    put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
    if (android.os.Build.VERSION.SDK_INT >= 29) put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Amin AI")
  }
  val saved: android.net.Uri? = runCatching {
    // Below Android 10 writing to the gallery needs a permission the app does not ask for: the shared copy below is used instead.
    if (android.os.Build.VERSION.SDK_INT < 29) null
    else context.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)?.also { uri ->
      context.contentResolver.openOutputStream(uri)!!.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
  }.getOrNull()
  val uri = saved ?: run {
    val folder = File(context.cacheDir, "share").apply { mkdirs() }
    folder.listFiles()?.filter { it.name.startsWith("Amin_") }?.forEach { it.delete() }
    val file = File(folder, name)
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    FileProvider.getUriForFile(context, context.packageName + ".share", file)
  }
  runCatching {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    clipboard.setPrimaryClip(ClipData.newUri(context.contentResolver, "card", uri))
  }
  android.widget.Toast.makeText(context, context.getString(if (saved != null) R.string.card_saved else R.string.card_copied), android.widget.Toast.LENGTH_SHORT).show()
  val send = Intent(Intent.ACTION_SEND).setType("image/png")
    .putExtra(Intent.EXTRA_STREAM, uri)
    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
  send.clipData = ClipData.newRawUri("card", uri)
  context.startActivity(Intent.createChooser(send, null))
}
