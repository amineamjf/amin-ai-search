package ma.amin.aisearch.data

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import ma.amin.aisearch.core.data.Gps

data class LocationFix(val point: Gps.Point, val accuracyMeters: Int)

/**
 * The phone's current position from Android's own location providers (no Google Play services, works offline with GPS).
 * Emits each better position, and ends once one is accurate enough or after [TIMEOUT_MS].
 */
object LocationFinder {
  private const val TIMEOUT_MS = 20_000L
  private const val GOOD_METERS = 15f
  private const val MAX_AGE_NANOS = 30_000_000_000L

  private fun manager(context: Context) = context.getSystemService(LocationManager::class.java)

  fun isEnabled(context: Context): Boolean = manager(context)?.let { LocationManagerCompat.isLocationEnabled(it) } == true

  /** The caller has already obtained the permission; a provider that still refuses is skipped. */
  @SuppressLint("MissingPermission")
  fun fixes(context: Context): Flow<LocationFix> = callbackFlow {
    val manager = manager(context) ?: throw IllegalStateException("no location service")
    var best = Float.MAX_VALUE
    val listener = LocationListenerCompat { location: Location ->
      val age = SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos
      val accuracy = if (location.hasAccuracy()) location.accuracy else 1000f
      if (age <= MAX_AGE_NANOS && accuracy < best) {
        best = accuracy
        trySend(LocationFix(Gps.Point(location.latitude, location.longitude), accuracy.toInt().coerceAtLeast(1)))
        if (accuracy <= GOOD_METERS) close()
      }
    }
    val wanted = buildList {
      add(LocationManager.GPS_PROVIDER)
      add(LocationManager.NETWORK_PROVIDER)
      if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
    }
    val request = LocationRequestCompat.Builder(1000).setQuality(LocationRequestCompat.QUALITY_HIGH_ACCURACY).build()
    val available = manager.allProviders
    var started = 0
    for (provider in wanted.filter { it in available }) {
      runCatching {
        LocationManagerCompat.requestLocationUpdates(manager, provider, request, ContextCompat.getMainExecutor(context), listener)
      }.onSuccess { started++ }
    }
    if (started == 0) close(IllegalStateException("no location provider"))
    launch {
      delay(TIMEOUT_MS)
      close()
    }
    awaitClose { LocationManagerCompat.removeUpdates(manager, listener) }
  }
}
