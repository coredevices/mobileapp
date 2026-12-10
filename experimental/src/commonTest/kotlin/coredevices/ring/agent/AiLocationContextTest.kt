package coredevices.ring.agent

import PlatformUiContext
import coredevices.HackyPermissionRequesterProvider
import coredevices.util.AppResumed
import coredevices.util.Permission
import coredevices.util.PermissionRequester
import coredevices.util.PermissionResult
import coredevices.util.RequiredPermissions
import io.rebble.libpebblecommon.util.GeolocationPositionResult
import io.rebble.libpebblecommon.util.SystemGeolocation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class AiLocationContextTest {

    @Test
    fun coarsensToRoughly100mThreeDecimals() {
        // ~100m ≈ 3 decimal places (0.001° latitude ≈ 111m).
        assertEquals(37.775, coarsenCoordinate(37.7749295), 0.0)
        assertEquals(-122.419, coarsenCoordinate(-122.4194155), 0.0)
    }

    @Test
    fun formatsCoarseLocationLine() {
        assertEquals(
            "The user's approximate location is 37.775, -122.419 (latitude, longitude, accurate to ~100m). " +
                "Only use this if the request depends on location (e.g. weather or nearby places); otherwise ignore it.",
            locationContext(37.7749295, -122.4194155),
        )
    }

    @Test
    fun currentLocationRoundsARecentFix() = runTest {
        val provider = provider(fixAt = Clock.System.now() - 5.minutes)
        assertEquals(CoarseLocation(51.507, -0.128), provider.currentLocation())
    }

    @Test
    fun currentLocationDropsAStaleFallbackFix() = runTest {
        assertNull(provider(fixAt = Clock.System.now() - 2.hours).currentLocation())
    }

    @Test
    fun currentLocationNeedsPermission() = runTest {
        assertNull(provider(fixAt = Clock.System.now(), granted = false).currentLocation())
    }

    private fun provider(fixAt: Instant, granted: Boolean = true) = LLMLocationProvider(
        HackyPermissionRequesterProvider { permissions(granted) },
        object : SystemGeolocation {
            override suspend fun getCurrentPosition(maximumAge: Duration?, timeout: Duration?, highAccuracy: Boolean) =
                GeolocationPositionResult.Success(fixAt, 51.5072, -0.1276, null, null, null, null)

            override suspend fun watchPosition(interval: Duration, highAccuracy: Boolean): Flow<GeolocationPositionResult> =
                emptyFlow()
        },
    )

    private fun permissions(granted: Boolean) = object : PermissionRequester(
        RequiredPermissions(flowOf(emptySet())),
        AppResumed(),
    ) {
        override suspend fun requestPlatformPermission(permission: Permission, uiContext: PlatformUiContext) =
            PermissionResult.Granted

        override suspend fun hasPermission(permission: Permission): Boolean = granted
        override fun openPermissionsScreen(uiContext: PlatformUiContext) {}
    }
}
