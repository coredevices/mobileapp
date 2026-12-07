package coredevices.ring.service

import co.touchlab.kermit.Logger
import coredevices.haversine.KMPHaversineMediaKey
import coredevices.haversine.KMPHaversineSatelliteManager
import coredevices.haversine.tapMediaKey
import coredevices.ring.database.Preferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform

private val logger = Logger.withTag("RingMediaKeys")
private val scope = CoroutineScope(Dispatchers.Main)

actual fun onPlayPause() = tapMediaKeyViaRing(KMPHaversineMediaKey.PlayPause)

actual fun onNextTrack() = tapMediaKeyViaRing(KMPHaversineMediaKey.NextTrack)

actual fun onPreviousTrack() = tapMediaKeyViaRing(KMPHaversineMediaKey.PreviousTrack)

// iOS apps cannot inject system media key events, so the key is written back to the ring
// (TELESTO_HID_INPUT_REPORT) and the ring echoes it to iOS as a HID media-key notification.
private fun tapMediaKeyViaRing(key: KMPHaversineMediaKey) {
    val koin = KoinPlatform.getKoin()
    val pairedId = koin.get<Preferences>().ringPaired.value
    if (pairedId == null) {
        logger.w { "Ignoring media key $key: no paired ring" }
        return
    }
    if (!koin.get<BrokenRingPairingDetector>().allowsConnection()) {
        logger.i { "Ignoring media key $key: pairing with $pairedId looks broken" }
        return
    }
    val manager = koin.get<KMPHaversineSatelliteManager>()
    scope.launch {
        try {
            val ring = manager.lastRing.value?.takeIf { it.id.equals(pairedId, ignoreCase = true) }
                ?: manager.getSatelliteById(pairedId)
            if (ring == null) {
                logger.w { "Ignoring media key $key: paired ring $pairedId not found" }
                return@launch
            }
            ring.tapMediaKey(key)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e(e) { "Failed to send media key $key" }
        }
    }
}
