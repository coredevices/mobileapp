package coredevices.ring.service

import coredevices.libindex.database.BasePreferences
import coredevices.libindex.device.PAIRING_KEY_HASH_NONE
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class StaleRingBondDetectorTest {

    private class FakePrefs : BasePreferences {
        override val ringPaired: StateFlow<String?> = MutableStateFlow(null)
        override val ringPairedName: StateFlow<String?> = MutableStateFlow(null)
        override val ringPairedNickname: StateFlow<String?> = MutableStateFlow(null)
        override val ringPairedFirmware: StateFlow<String?> = MutableStateFlow(null)
        override val ringPairedSerial: StateFlow<String?> = MutableStateFlow(null)
        private val _ringPairingKeyHash = MutableStateFlow<Int?>(null)
        override val ringPairingKeyHash: StateFlow<Int?> = _ringPairingKeyHash
        override val lastSyncIndex: StateFlow<Int?> = MutableStateFlow(null)
        override val scanByPairedAddress: StateFlow<Boolean> = MutableStateFlow(true)

        override fun setRingPaired(id: String?) {}
        override fun setRingPairedName(name: String?) {}
        override fun setRingPairedNickname(nickname: String?) {}
        override fun setRingPairedFirmware(firmware: String?) {}
        override fun setRingPairedSerial(serial: String?) {}
        override fun setRingPairingKeyHash(hash: Int?) { _ringPairingKeyHash.value = hash }
        override suspend fun setLastSyncIndex(index: Int?) {}
        override fun setScanByPairedAddress(enabled: Boolean) {}
    }

    private val prefs = FakePrefs()
    private val time = TestTimeSource()
    private val detector = StaleRingBondDetector(prefs, time)
    private val monitor = RingPairingKeyMonitor(prefs)
    private val fw = "3.86.0"
    private val reset = PAIRING_KEY_HASH_NONE

    @Test
    fun keyMissingAloneDoesNotRemove() {
        prefs.setRingPairingKeyHash(0x1234)
        repeat(5) { assertNull(detector.onKeyMissing()) }
        assertNull(detector.onAdvertisement(fw, 0x1234))
    }

    @Test
    fun mismatchAloneDoesNotRemoveAndStillNotifies() {
        monitor.onEncryptedLinkConfirmed(fw, 0x1234)
        assertTrue(monitor.onAdvertisement(fw, 0xABCD))
        assertNull(detector.onAdvertisement(fw, 0xABCD))
        assertNull(detector.onAdvertisement(fw, reset))
    }

    @Test
    fun advertThenKeyMissingRemovesOnce() {
        prefs.setRingPairingKeyHash(0x1234)
        assertNull(detector.onAdvertisement(fw, 0xABCD))
        time += 10.seconds
        assertEquals(StaleBondReason.PairedElsewhere, detector.onKeyMissing())
        assertNull(detector.onKeyMissing())
        assertNull(detector.onAdvertisement(fw, 0xABCD))
        assertNull(detector.onAdvertisement(fw, reset))
    }

    @Test
    fun keyMissingThenAdvertRemovesOnce() {
        prefs.setRingPairingKeyHash(0x1234)
        assertNull(detector.onKeyMissing())
        time += 10.seconds
        assertEquals(StaleBondReason.RingReset, detector.onAdvertisement(fw, reset))
        assertNull(detector.onAdvertisement(fw, reset))
        assertNull(detector.onKeyMissing())
    }

    @Test
    fun resetHashWithNothingStoredRemoves() {
        assertNull(prefs.ringPairingKeyHash.value)
        assertNull(detector.onAdvertisement(fw, reset))
        assertEquals(StaleBondReason.RingReset, detector.onKeyMissing())
    }

    @Test
    fun otherHashWithNothingStoredDoesNotRemove() {
        assertNull(detector.onAdvertisement(fw, 0xABCD))
        assertNull(detector.onKeyMissing())
    }

    @Test
    fun matchingAdvertClearsEarlierStaleOne() {
        prefs.setRingPairingKeyHash(0x1234)
        assertNull(detector.onAdvertisement(fw, reset))
        assertNull(detector.onAdvertisement(fw, 0x1234))
        assertNull(detector.onKeyMissing())
    }

    @Test
    fun signalsOutsideWindowDoNotRemove() {
        assertNull(detector.onAdvertisement(fw, reset))
        time += 31.seconds
        assertNull(detector.onKeyMissing())
        time += 31.seconds
        assertNull(detector.onAdvertisement(fw, reset))
    }

    @Test
    fun signalsAtWindowEdgeRemove() {
        assertNull(detector.onKeyMissing())
        time += 30.seconds
        assertEquals(StaleBondReason.RingReset, detector.onAdvertisement(fw, reset))
    }

    @Test
    fun olderFirmwareDoesNotRemove() {
        assertNull(detector.onAdvertisement("3.85.0", reset))
        assertNull(detector.onKeyMissing())
        assertNull(detector.onAdvertisement("3.85.0", reset))
    }

    @Test
    fun missingHashDoesNotRemove() {
        assertNull(detector.onKeyMissing())
        assertNull(detector.onAdvertisement(fw, null))
    }

    @Test
    fun resetRearmsAfterEncryptedLink() {
        assertNull(detector.onAdvertisement(fw, reset))
        assertEquals(StaleBondReason.RingReset, detector.onKeyMissing())
        assertNull(detector.onKeyMissing())

        detector.reset()
        assertNull(detector.onKeyMissing())
        assertEquals(StaleBondReason.RingReset, detector.onAdvertisement(fw, reset))
    }

    @Test
    fun resetForgetsPendingSignals() {
        assertNull(detector.onKeyMissing())
        detector.reset()
        assertNull(detector.onAdvertisement(fw, reset))
    }

    @Test
    fun existingMismatchReportingUnaffected() {
        monitor.onEncryptedLinkConfirmed(fw, 0x1234)
        assertNull(detector.onKeyMissing())
        assertTrue(monitor.onAdvertisement(fw, reset))
        assertEquals(StaleBondReason.RingReset, detector.onAdvertisement(fw, reset))
        assertFalse(monitor.onAdvertisement(fw, reset))
    }
}
