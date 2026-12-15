package coredevices.pebble.weather

import dev.jordond.compass.Coordinates
import dev.jordond.compass.Place
import dev.jordond.compass.geocoder.Geocoder
import dev.jordond.compass.geocoder.GeocoderResult
import dev.jordond.compass.geocoder.PlatformGeocoder
import kotlinx.coroutines.runBlocking
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.milliseconds

class TimeoutPlatformGeocoderTest {
    private object NeverAnswers : PlatformGeocoder {
        override fun isAvailable() = true
        override suspend fun forward(address: String): List<Coordinates> = suspendCoroutine { }
        override suspend fun reverse(latitude: Double, longitude: Double): List<Place> = suspendCoroutine { }
    }

    @Test
    fun reverseThatNeverAnswersFails(): Unit = runBlocking {
        val geocoder = Geocoder(TimeoutPlatformGeocoder(NeverAnswers, timeout = 50.milliseconds))
        assertIs<GeocoderResult.GeocodeFailed>(geocoder.reverse(1.0, 2.0))
    }
}
