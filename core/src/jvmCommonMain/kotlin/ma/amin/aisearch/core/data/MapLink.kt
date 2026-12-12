package ma.amin.aisearch.core.data

/**
 * Reads the position written inside a full Google Maps link or a geo: address, offline. Nothing is fetched: short links
 * (maps.app.goo.gl) hold no position and give null. The place pin wins over the centre of the visible map.
 */
object MapLink {
  private val LINK = Regex(
    "(?i)(?:geo:[^\\s]+|(?:https?://)?(?:(?:www\\.|maps\\.)google\\.[a-z]{2,3}(?:\\.[a-z]{2})?|maps\\.app\\.goo\\.gl|goo\\.gl/maps)(?:[/?#][^\\s]*)?)",
  )
  private const val NUM = "(-?\\d{1,3}(?:\\.\\d+)?)"
  private const val PAIR = "$NUM\\s*,\\s*\\+?$NUM"

  // Most precise first: the pin of a place, then an explicit position parameter, a position in the path, the view centre.
  private val PIN = Regex("!3d$NUM!4d$NUM")
  private val PARAM = Regex("[?&](?:q|query|destination|daddr|ll|center)=(?:loc:)?$PAIR")
  private val DIRECTIONS = Regex("/dir/[^?@]*?/$PAIR(?=/(?:@|data=|\\?|$)|/?$|/?[?@])")
  private val PATH = Regex("/(?:place|search)/$PAIR")
  private val VIEW = Regex("@$PAIR")
  private val GEO = Regex("(?i)^geo:$PAIR")

  /** The first map link in the text, or null. */
  fun find(text: String): String? = LINK.find(text)?.value

  fun position(link: String): Gps.Point? {
    val url = link.replace(Regex("(?i)%2C"), ",").replace(Regex("(?i)%20"), "+")
    for (regex in listOf(PIN, PARAM, DIRECTIONS, PATH, VIEW, GEO)) {
      // In a route the last pin is the destination.
      val m = regex.findAll(url).lastOrNull() ?: continue
      point(m.groupValues[1], m.groupValues[2])?.let { return it }
    }
    return null
  }

  private fun point(lat: String, lon: String): Gps.Point? {
    val a = lat.toDoubleOrNull() ?: return null
    val b = lon.toDoubleOrNull() ?: return null
    if (a !in -90.0..90.0 || b !in -180.0..180.0 || (a == 0.0 && b == 0.0)) return null
    return Gps.Point(a, b)
  }
}
