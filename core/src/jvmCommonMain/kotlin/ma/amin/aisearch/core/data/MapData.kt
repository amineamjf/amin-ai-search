package ma.amin.aisearch.core.data

/** The meters that have a position, in the compact form the map page reads. */
object MapData {
  const val MAX_POINTS = 60_000
  private const val PAGE = 5000

  data class Points(val json: String, val count: Int, val truncated: Boolean)

  fun load(engine: RecordQueryEngine, importIds: Set<Long> = emptySet(), max: Int = MAX_POINTS): Points {
    val filter = RecordFilter(
      listOf(
        Condition(ColumnRef.of(MeterField.LATITUDE), CondOp.NOT_EMPTY),
        Condition(ColumnRef.of(MeterField.LONGITUDE), CondOp.NOT_EMPTY),
      ),
      importIds,
    )
    val out = StringBuilder("[")
    var count = 0
    var offset = 0
    var truncated = false
    outer@ while (true) {
      val rows = engine.page(filter, emptyList(), offset, PAGE).rows
      for (r in rows) {
        val p = Gps.position(r) ?: continue
        if (count == max) {
          truncated = true
          break@outer
        }
        if (count > 0) out.append(',')
        out.append(
          MiniJson.write(
            linkedMapOf<String, Any?>(
              "id" to r.rowId.toString(), "lat" to p.lat, "lon" to p.lon,
              "num" to r.valueOf(MeterField.METER).orEmpty(), "con" to r.valueOf(MeterField.CONTRACT).orEmpty(),
              "name" to r.valueOf(MeterField.CUSTOMER).orEmpty(), "addr" to r.valueOf(MeterField.ADDRESS).orEmpty(),
              "area" to r.valueOf(MeterField.REGION).orEmpty(),
            ),
          ),
        )
        count++
      }
      if (rows.size < PAGE) break
      offset += PAGE
    }
    return Points(out.append(']').toString(), count, truncated)
  }
}
