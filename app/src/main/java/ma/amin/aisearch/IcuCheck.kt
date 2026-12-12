package ma.amin.aisearch

import android.os.Build

/**
 * Runs the phone's own ICU Arabic-Latin transliteration on a few fixed words and reports exactly what happened, so the person (or
 * a test on a real device) can see whether it is available and good enough before any search feature depends on it. Nothing here
 * is used by search; it only reports. Offline: it is part of Android, with no extra dependency.
 */
object IcuCheck {
  data class Line(val label: String, val result: String, val ok: Boolean)

  private val samples = listOf("محمد العلوي", "فاطمة الزهراء", "السلام", "سيدي قاسم")

  fun run(): List<Line> {
    val lines = ArrayList<Line>()
    lines += Line("Android API", Build.VERSION.SDK_INT.toString(), true)
    for (id in listOf("Arabic-Latin", "Latin-Arabic", "Any-Latin; Latin-ASCII")) {
      try {
        val t = android.icu.text.Transliterator.getInstance(id)
        val text = if (id == "Latin-Arabic") listOf("mohamed alaoui", "sidi kacem") else samples
        for (s in text) lines += Line("$id", "$s → ${t.transliterate(s)}", true)
      } catch (e: Throwable) {
        lines += Line(id, "unavailable: ${e.javaClass.simpleName} ${e.message.orEmpty()}", false)
      }
    }
    return lines
  }
}
