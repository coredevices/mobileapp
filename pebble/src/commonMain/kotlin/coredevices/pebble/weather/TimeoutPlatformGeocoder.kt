package coredevices.pebble.weather

import dev.jordond.compass.Coordinates
import dev.jordond.compass.Place
import dev.jordond.compass.geocoder.PlatformGeocoder
import dev.jordond.compass.geocoder.exception.GeocodeException
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Android's async Geocoder may never call its listener, and compass waits on it in a
 * non-cancellable suspendCoroutine, so the call runs outside the caller's scope and only the
 * await is timed out.
 */
class TimeoutPlatformGeocoder(
    private val delegate: PlatformGeocoder,
    private val timeout: Duration = 15.seconds,
) : PlatformGeocoder {
    override fun isAvailable(): Boolean = delegate.isAvailable()

    override suspend fun forward(address: String): List<Coordinates> =
        withTimeout { delegate.forward(address) }

    override suspend fun reverse(latitude: Double, longitude: Double): List<Place> =
        withTimeout { delegate.reverse(latitude, longitude) }

    // ponytail: a call that never returns leaks its coroutine; harmless unless that happens often.
    @OptIn(DelicateCoroutinesApi::class)
    private suspend fun <T> withTimeout(block: suspend () -> T): T =
        withTimeoutOrNull(timeout) { GlobalScope.async { block() }.await() }
            ?: throw GeocodeException("Geocoder timed out after $timeout")
}
