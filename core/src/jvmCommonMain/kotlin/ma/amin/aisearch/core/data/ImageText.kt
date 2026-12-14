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
  fun asTable(candidates: List<String>): List<List<String>> = listOf(listOf("N° lu sur l'image")) + candidates.map { listOf(it) }

  private fun repair(token: String): String {
    val digits = token.count { it in '0'..'9' }
    // Only a mostly numeric token is repaired ("0O12345" -> "0012345"); a meter like 4S2A181458802 keeps its letters.
    if (digits * 4 < token.length * 3) return token.uppercase().takeIf { it.any { c -> c.isLetter() } } ?: token
    return token.map { LOOKALIKE[it] ?: it }.joinToString("")
  }

  private fun looksLikeDate(t: String) = Regex("^\\d{1,4}[-.]\\d{1,2}[-.]\\d{1,4}$").matches(t)

  private fun looksLikeAmount(t: String) = Regex("^\\d{1,3}([.,]\\d{3})*[.,]\\d{2}$").matches(t) || Regex("^\\d+[.,]\\d{1,2}$").matches(t)
}
