package ma.amin.aisearch.core.data

/**
 * Meter or contract numbers written inside a request ("give me an Excel file for these meters: 4S2A181458802, 1255067 ...").
 * They are looked up exactly like the numbers of an attached file; nothing is guessed.
 */
object TypedNumbers {
  private val SPLIT = Regex("[\\s,;:،؛|/\\\\()\\[\\]{}\"'«»]+")

  /** Arabic-Indic digits to Western ones, so a number typed on an Arabic keyboard is the same number. */
  private fun western(s: String) = s.map { c ->
    when (c) { in '٠'..'٩' -> '0' + (c - '٠'); in '۰'..'۹' -> '0' + (c - '۰'); else -> c }
  }.joinToString("")

  fun extract(text: String): List<String> =
    western(text).split(SPLIT).map { it.trim('.', '-', '_') }.filter { t ->
      t.length >= 5 && t.all { it.isDigit() } ||
        (t.length >= 7 && t.all { it.isLetterOrDigit() && it.code < 0x80 } && t.count { it.isDigit() } >= 5)
    }.distinct()

  /** The lines of a one-column "file" holding the numbers (first line: the header). */
  fun asRows(numbers: List<String>): List<List<String>> = listOf(listOf("Numero")) + numbers.map { listOf(it) }
}
