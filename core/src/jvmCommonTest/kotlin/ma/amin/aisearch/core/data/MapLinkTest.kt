package ma.amin.aisearch.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Synthetic positions only. */
class MapLinkTest {
  private fun at(text: String): Pair<Double, Double>? = Gps.parse(text)?.let { it.center.lat to it.center.lon }
  private val pin = 34.21 to -5.71

  @Test fun thePlacePinWinsOverTheViewCentre() {
    assertEquals(
      pin,
      at("https://www.google.com/maps/place/Cafe/@34.2000000,-5.7000000,17z/data=!3m1!4b1!4m6!3m5!1s0xda0:0x1!8m2!3d34.2100000!4d-5.7100000!16s"),
    )
  }

  @Test fun positionParametersPathsAndGeoAddressesAreRead() {
    for (link in listOf(
      "https://maps.google.com/?q=34.21,-5.71",
      "https://www.google.com/maps?q=34.21%2C-5.71&z=17",
      "https://www.google.com/maps/search/?api=1&query=34.21%2C-5.71",
      "https://www.google.com/maps/dir/?api=1&destination=34.21,-5.71",
      "https://www.google.com/maps/dir/34.10,-5.60/34.21,-5.71/@34.15,-5.65,13z",
      "https://www.google.co.ma/maps/search/34.21,+-5.71",
      "https://www.google.com/maps/@34.21,-5.71,18z",
      "google.com/maps/place/34.21,-5.71",
      "geo:34.21,-5.71?z=18",
      "geo:0,0?q=34.21,-5.71(Compteur)",
    )) assertEquals(link, pin, at("قرب $link"))
  }

  @Test fun linksWithoutAPositionAreNotGuessed() {
    assertNull(at("https://maps.app.goo.gl/AbCdEf123"))
    assertNull(at("https://www.google.com/maps/place/Sidi+Kacem/data=!4m2!3m1!1s0xda0:0x1"))
    assertNull(at("https://www.google.com/maps?q=999.5,10.2"))
  }

  @Test fun aDistanceWithAUnitSetsTheRadius() {
    assertEquals(Gps.DEFAULT_RADIUS, Gps.parse("near 34.2,-5.7")!!.radiusMeters, 0.0)
    assertEquals(250.0, Gps.parse("near 34.2,-5.7 250m")!!.radiusMeters, 0.0)
    assertEquals(300.0, Gps.parse("قرب 34.2 -5.7 ٣٠٠ متر")!!.radiusMeters, 0.0)
    assertEquals(2000.0, Gps.parse("2 km proche de 34.2;-5.7")!!.radiusMeters, 0.0)
    assertEquals(Gps.DEFAULT_RADIUS, Gps.parse("https://www.google.com/maps/@34.2,-5.7,500m/data=!3m1!1e3")!!.radiusMeters, 0.0)
    assertEquals(Gps.MAX_RADIUS, Gps.parse("near 34.2,-5.7 99 km")!!.radiusMeters, 0.0)
  }
}
