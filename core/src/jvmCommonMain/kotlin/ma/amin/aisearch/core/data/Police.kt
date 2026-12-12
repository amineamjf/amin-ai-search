package ma.amin.aisearch.core.data

/**
 * "Police" is not a column of the contract database: it is hidden inside the meter number, and only for the communes whose
 * pattern has been verified against the data:
 *  - Sidi Kacem and Zirara: `4S2A<2 digits><police><2 digits>`   e.g. 4S2A181458802 → 14588
 *  - Zaggota:               `4S2019<police>0[123]`
 * A police number is NOT unique across communes, so it is only read when the row's commune is known, and a search for it
 * returns every candidate with its commune. The stored values are never changed.
 */
object Police {
  private val SIDI_KACEM_ZIRARA = Regex("^4S2A\\d{2}(\\d{3,6})\\d{2}$", RegexOption.IGNORE_CASE)
  private val ZAGGOTA = Regex("^4S2019(\\d{3,6})0[123]$", RegexOption.IGNORE_CASE)

  /** Communes (as letters-and-digits keys) the patterns were verified for. */
  val communes: Map<String, List<String>> = mapOf(
    "sidikacem" to listOf("sidikacem", "سيديقاسم"),
    "zirara" to listOf("zirara", "زيراره"),
    "zaggota" to listOf("zaggota"),
  )

  /** The police number inside [meter], or null when the commune is unknown / has no verified pattern / the meter does not fit. */
  fun of(meter: String?, commune: String?): String? {
    if (meter.isNullOrBlank() || commune.isNullOrBlank()) return null
    val m = meter.filter { !it.isWhitespace() }
    val c = MeterText.key(commune)
    val regex = when {
      communes.getValue("sidikacem").any { c.contains(it) } || communes.getValue("zirara").any { c.contains(it) } -> SIDI_KACEM_ZIRARA
      communes.getValue("zaggota").any { c.contains(it) } -> ZAGGOTA
      else -> return null
    }
    return regex.find(m)?.groupValues?.get(1)
  }

  /** A question about a police number: "police 14588 sidi kacem". The commune is optional. */
  data class Query(val police: String, val communeKey: String?)

  private val TRIGGERS = listOf("police", "بوليس", "بوليصه")

  fun parse(text: String): Query? {
    val folded = MeterText.words(text)
    if (TRIGGERS.none { folded.contains(it) }) return null
    val number = MeterText.tokens(text).firstOrNull { it.length in 3..6 && MeterText.isAllDigits(it) } ?: return null
    val key = MeterText.key(text)
    val commune = communes.values.flatten().firstOrNull { key.contains(it) }
    return Query(number, commune)
  }

  /** Every record whose meter holds [query].police for its own commune (and, when given, in the asked commune). */
  fun find(engine: RecordQueryEngine, query: Query, importIds: Set<Long> = emptySet(), limit: Int = 5000): List<MeterRowRecord> {
    val filter = RecordFilter(listOf(Condition(ColumnRef.of(MeterField.METER), CondOp.CONTAINS, query.police)), importIds)
    val rows = engine.page(filter, emptyList(), 0, limit).rows
    return rows.filter { r ->
      val commune = r.valueOf(MeterField.REGION)
      of(r.valueOf(MeterField.METER), commune) == query.police &&
        (query.communeKey == null || sameCommune(commune.orEmpty(), query.communeKey))
    }
  }

  private fun sameCommune(rowCommune: String, wanted: String): Boolean {
    val group = communes.values.first { wanted in it }
    return group.any { MeterText.key(rowCommune).contains(it) }
  }
}
