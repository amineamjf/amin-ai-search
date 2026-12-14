package ma.amin.aisearch.core.data

/**
 * Turns the text read from a photo (a bill, a meter plate) into the numbers worth looking up in the database.
 * Pure text rules, so they are tested without a camera: the reading itself (OCR) happens in the app.
 * Nothing is guessed: every plausible number is returned, in the order it appears, once; the database lookup then says
 * matched / to verify / not found, like for an attached numbers file.
 */
object ImageText {
  /** Characters OCR often mixes up inside a number, only repaired when the rest of the token is digits. */
  private val LOOKALIKE = mapOf('O' to '0', 'o' to '0', 'I' to '1', 'l' to '1', '|' to '1', 'S' to '5', 'B' to '8')

  private const val MIN_DIGITS = 6
  private const val MAX_LENGTH = 20

  fun candidates(lines: List<String>): List<String> {
    val seen = LinkedHashSet<String>()
    for (line in lines) {
      for (raw in line.split(Regex("[\\s:;,/()\\[\\]]+"))) {
        val token = raw.trim('.', '-', '_', '#', '*', '\'', '"')
        if (token.length < MIN_DIGITS || token.length > MAX_LENGTH) continue
        val clean = token.filter { it.isLetterOrDigit() || it == '-' }
        if (clean.length < MIN_DIGITS) continue
        val fixed = repair(clean)
        if (fixed.count { it in '0'..'9' } < MIN_DIGITS) continue
        // A date, an amount or a phone-like group is not a meter or contract number.
        if (looksLikeDate(token) || looksLikeAmount(token)) continue
        seen += fixed
      }
    }
    return seen.toList()
  }

  /** Rows for the existing "attached numbers file" lookup: a header, then one number per row. */
  fun asTable(candidates: List<String>): List<List<String>> = listOf(listOf("N° Compteur")) + candidates.map { listOf(it) }

  /** A number read in a table cell: no stray spaces, look-alike letters repaired when the rest is digits. */
  fun number(cell: String): String = repair(cell.filterNot { it.isWhitespace() })

  private fun repair(token: String): String {
    // Only a token made of digits and look-alike characters only is repaired ("O0l2345" -> "0012345"); a meter like 4S2A181458802
    // has real letters, so it is kept as read (upper case).
    val numeric = token.all { it in '0'..'9' || it in LOOKALIKE }
    return if (numeric) token.map { LOOKALIKE[it] ?: it }.joinToString("") else token.uppercase()
  }

  private fun looksLikeDate(t: String) = Regex("^\\d{1,4}[-.]\\d{1,2}[-.]\\d{1,4}$").matches(t)

  private fun looksLikeAmount(t: String) = Regex("^\\d{1,3}([.,]\\d{3})*[.,]\\d{2}$").matches(t) || Regex("^\\d+[.,]\\d{1,2}$").matches(t)
}
