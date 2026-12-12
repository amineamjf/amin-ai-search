package ma.amin.aisearch.core.data

/** How a record matched what was asked. Only [EXACT] means the stored text equals the typed text. */
enum class MatchKind {
  /** The stored value equals the typed value (ignoring only surrounding spaces and letter case). */
  EXACT,
  /** Equal after normalisation: accents, Arabic letter variants, digits, leading zeros or phone format differ. */
  NORMALIZED,
  /** The value starts or ends with the typed text. */
  EDGE,
  /** Every typed word is a whole word of the record. */
  WORD,
  /** Typed text is only part of a word or number. Not exact. */
  PARTIAL,
  /** Derived from the meter-number pattern of the record's commune (see [Police]). */
  POLICE,
  /** Close in position (see [Gps]); [MatchInfo.meters] is the distance. */
  GPS,
  /** Similar spelling only; [MatchInfo.score] is the similarity. Never an exact match. */
  APPROXIMATE,
}

data class MatchInfo(
  val kind: MatchKind,
  /** Column header(s) where it matched. */
  val column: String? = null,
  /** The stored value that matched. */
  val value: String? = null,
  /** The typed text this explains. */
  val query: String? = null,
  val detail: String? = null,
  val score: Double? = null,
  val meters: Double? = null,
)

/** Says, for one record, why each condition of a question matched it. Conditions it cannot explain (numeric ranges, empty tests) are skipped. */
object MatchExplainer {
  fun explain(record: MeterRowRecord, conditions: List<Condition>): List<MatchInfo> = conditions.mapNotNull { explain(record, it) }

  private fun cellsFor(record: MeterRowRecord, ref: ColumnRef): List<MeterRowCell> = record.cells.filter { cell ->
    cell.value.isNotBlank() && when {
      ref.field != null -> cell.field == ref.field
      !ref.nameKey.isNullOrEmpty() -> MeterText.key(cell.columnName) == ref.nameKey
      else -> true
    }
  }

  fun explain(record: MeterRowRecord, c: Condition): MatchInfo? {
    val cells = cellsFor(record, c.column)
    val typed = c.value
    val key = MeterText.key(typed)
    return when (c.op) {
      CondOp.EQUALS, CondOp.ANY_OF -> {
        val wanted = (if (c.op == CondOp.ANY_OF) c.values else listOf(typed)).map { it to MeterText.numberVariants(MeterText.key(it)) }
        for (cell in cells) {
          val ck = MeterText.key(cell.value)
          val hit = wanted.firstOrNull { ck in it.second } ?: continue
          val exact = cell.value.trim().equals(hit.first.trim(), ignoreCase = true)
          return MatchInfo(if (exact) MatchKind.EXACT else MatchKind.NORMALIZED, cell.columnName, cell.value, hit.first)
        }
        null
      }
      CondOp.STARTS_WITH -> cells.firstOrNull { MeterText.key(it.value).startsWith(key) && key.isNotEmpty() }
        ?.let { MatchInfo(MatchKind.EDGE, it.columnName, it.value, typed) }
      CondOp.ENDS_WITH -> cells.firstOrNull { MeterText.key(it.value).endsWith(key) && key.isNotEmpty() }
        ?.let { MatchInfo(MatchKind.EDGE, it.columnName, it.value, typed) }
      CondOp.CONTAINS_WORD -> tokenMatch(cells, MeterText.tokens(typed), typed, wholeOnly = true)
      CondOp.CONTAINS -> tokenMatch(cells, MeterText.tokens(typed), typed, wholeOnly = false)
      CondOp.CONTAINS_ANY -> c.values.firstNotNullOfOrNull { v -> tokenMatch(cells, MeterText.tokens(v), v, wholeOnly = false) }
      else -> null
    }
  }

  /** WORD when every typed word is a whole word of some cell; otherwise PARTIAL when each is at least part of one. */
  private fun tokenMatch(cells: List<MeterRowCell>, words: List<String>, typed: String, wholeOnly: Boolean): MatchInfo? {
    if (words.isEmpty()) return null
    val tokenized = cells.map { it to MeterText.tokens(it.value) }
    val used = LinkedHashMap<String, MeterRowCell>()
    var whole = true
    for (w in words) {
      val exact = tokenized.firstOrNull { w in it.second }
      if (exact != null) { used[w] = exact.first; continue }
      if (wholeOnly) return null
      val partial = cells.firstOrNull { MeterText.key(it.value).contains(MeterText.key(w)) } ?: return null
      used[w] = partial
      whole = false
    }
    val columns = used.values.map { it.columnName }.distinct().joinToString(" · ")
    val value = used.values.map { it.value }.distinct().singleOrNull()
    return MatchInfo(if (whole) MatchKind.WORD else MatchKind.PARTIAL, columns, value, typed)
  }
}
