package ma.amin.aisearch.core.data

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Nearest-record search by GPS. Distances are always reported; the closest record is never silently chosen as "the" customer:
 * about 10 m or less is only a PROBABLE match (shared premises and GPS error still apply), more is a NEARBY neighbour.
 * "Coord X" is the latitude and "Coord Y" the longitude of the contract database; values are used as text, never rewritten.
 */
object Gps {
  const val PROBABLE_METERS = 10.0

  data class Point(val lat: Double, val lon: Double)

  enum class Closeness { PROBABLE, NEARBY }

  data class Nearby(val record: MeterRowRecord, val meters: Double) {
    val closeness: Closeness get() = if (meters <= PROBABLE_METERS) Closeness.PROBABLE else Closeness.NEARBY
  }

  data class Query(val center: Point, val radiusMeters: Double = DEFAULT_RADIUS)

  const val DEFAULT_RADIUS = 100.0
  private const val EARTH = 6_371_000.0

  /** A valid point from two text values (decimal point or comma), or null when missing, not numeric or out of range. */
  fun point(lat: String?, lon: String?): Point? {
    val a = MeterText.number(lat ?: return null) ?: return null
    val b = MeterText.number(lon ?: return null) ?: return null
    if (a !in -90.0..90.0 || b !in -180.0..180.0 || (a == 0.0 && b == 0.0)) return null
    return Point(a, b)
  }

  fun distanceMeters(a: Point, b: Point): Double {
    val p1 = a.lat * PI / 180
    val p2 = b.lat * PI / 180
    val dp = p2 - p1
    val dl = (b.lon - a.lon) * PI / 180
    val h = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
    return 2 * EARTH * asin(sqrt(h.coerceIn(0.0, 1.0)))
  }

  private val PAIR = Regex("(-?\\d{1,3}\\.\\d+)\\s*[,;،\\s]\\s*(-?\\d{1,3}\\.\\d+)")
  private val RADIUS = Regex("(?<![\\d.,])(\\d{1,5})\\s*(km|كيلومتر|كلم|m|metres?|meters?|mètres?|متر|مترا|م)(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)
  const val MIN_RADIUS = 5.0
  const val MAX_RADIUS = 10_000.0

  /**
   * "near 34.2,-5.7", "قرب 34.2 -5.7 200 متر", a full Google Maps link or a geo: address. A distance with a unit sets
   * the radius. A map link without a readable position gives null: its other numbers are never taken as coordinates.
   */
  fun parse(text: String): Query? {
    val link = MapLink.find(text)
    val words = MeterText.foldText(if (link == null) text else text.replace(link, " "))
    var rest = words
    val center = if (link != null) {
      MapLink.position(link) ?: return null
    } else {
      val m = PAIR.find(words) ?: return null
      rest = words.removeRange(m.range)
      point(m.groupValues[1], m.groupValues[2]) ?: return null
    }
    return Query(center, radius(rest))
  }

  private fun radius(text: String): Double {
    val m = RADIUS.find(text) ?: return DEFAULT_RADIUS
    val unit = m.groupValues[2].lowercase()
    val scale = if (unit == "km" || unit == "كلم" || unit == "كيلومتر") 1000 else 1
    return (m.groupValues[1].toDouble() * scale).coerceIn(MIN_RADIUS, MAX_RADIUS)
  }

  /** Records with GPS within the query radius, nearest first. Records without valid coordinates are simply not candidates. */
  fun nearest(engine: RecordQueryEngine, query: Query, importIds: Set<Long> = emptySet(), limit: Int = 20): List<Nearby> {
    val c = query.center
    val dLat = query.radiusMeters / 111_320.0
    val dLon = query.radiusMeters / (111_320.0 * cos(c.lat * PI / 180).coerceAtLeast(0.01))
    val filter = RecordFilter(
      listOf(
        Condition(ColumnRef.of(MeterField.LATITUDE), CondOp.BETWEEN, (c.lat - dLat).toString(), (c.lat + dLat).toString()),
        Condition(ColumnRef.of(MeterField.LONGITUDE), CondOp.BETWEEN, (c.lon - dLon).toString(), (c.lon + dLon).toString()),
      ),
      importIds,
    )
    return engine.page(filter, emptyList(), 0, 5000).rows.mapNotNull { r ->
      val p = point(r.valueOf(MeterField.LATITUDE), r.valueOf(MeterField.LONGITUDE)) ?: return@mapNotNull null
      val d = distanceMeters(c, p)
      if (d <= query.radiusMeters) Nearby(r, d) else null
    }.sortedBy { it.meters }.take(limit)
  }
}
