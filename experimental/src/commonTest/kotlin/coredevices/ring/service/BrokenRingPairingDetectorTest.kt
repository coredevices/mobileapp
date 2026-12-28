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
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource

class BrokenRingPairingDetectorTest {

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
    private val detector = BrokenRingPairingDetector(prefs, time)
    private val monitor = RingPairingKeyMonitor(prefs)
    private val bondHash = 0x9EFC
    private val noBond = PAIRING_KEY_HASH_NONE

    /** What RingSync does when the stored hash changes. */
    private fun storedHashChanged() = detector.reset()

    @Test
    fun matchingAdvertKeepsConnections() {
        prefs.setRingPairingKeyHash(bondHash)
        assertNull(detector.onAdvertisement("3.86.0", bondHash))
        assertTrue(detector.allowsConnection())
    }

    @Test
    fun ringResetIsDetected() {
        prefs.setRingPairingKeyHash(bondHash)
        assertEquals(
            BrokenRingPairingDetector.Change.Broken(StaleBondReason.RingReset, phoneMayHoldOldBond = false),
            detector.onAdvertisement("3.86.0", noBond),
        )
        assertFalse(detector.allowsConnection())
        assertNull(detector.onAdvertisement("3.86.0", noBond))
    }

    @Test
    fun pairedElsewhereIsDetected() {
        prefs.setRingPairingKeyHash(bondHash)
        assertEquals(
            BrokenRingPairingDetector.Change.Broken(StaleBondReason.PairedElsewhere, phoneMayHoldOldBond = false),
            detector.onAdvertisement("3.94.0", 0x1234),
        )
        assertFalse(detector.allowsConnection())
    }

    @Test
    fun updateToFirmwareWithoutBondHashDoesNotBreakPairing() {
        prefs.setRingPairingKeyHash(bondHash)
        assertNull(detector.onAdvertisement("3.86.0", bondHash))

        monitor.onFirmwareUpdated("3.89.0")
        assertNull(storedHashChanged())

        // The cached version may still be the old one until the next link.
        assertNull(detector.onAdvertisement("3.86.0", noBond))
        assertNull(detector.onAdvertisement("3.89.0", noBond))
        assertTrue(detector.allowsConnection())

        // Links on that firmware don't store its user bits as a hash.
        monitor.onEncryptedLinkConfirmed("3.89.0", noBond)
        assertNull(prefs.ringPairingKeyHash.value)
        assertNull(detector.onAdvertisement("3.89.0", noBond))
        assertTrue(detector.allowsConnection())
    }

    @Test
    fun updateToFirmwareWithBondHashDoesNotBreakPairing() {
        // Stored on firmware whose low bits weren't a bond hash.
        prefs.setRingPairingKeyHash(noBond)
        assertNull(detector.onAdvertisement("3.94.0", 0x1234))
        assertTrue(detector.allowsConnection())

        monitor.onFirmwareUpdated("3.94.0")
        assertNull(storedHashChanged())
        assertNull(detector.onAdvertisement("3.94.0", 0x1234))
        assertTrue(detector.allowsConnection())

        monitor.onEncryptedLinkConfirmed("3.94.0", 0x1234)
        assertNull(storedHashChanged())
        assertNull(detector.onAdvertisement("3.94.0", 0x1234))
        assertTrue(detector.allowsConnection())
    }

    @Test
    fun advertsDuringAnUpdateThatFailsAfterStartingDoNotBreakPairing() {
        prefs.setRingPairingKeyHash(bondHash)
        assertNull(detector.onAdvertisement("3.86.0", bondHash))

        // RingSync on FirmwareUpdating.Started.
        monitor.onFirmwareUpdated("3.89")
        assertNull(storedHashChanged())

        // The rebooted image advertises while the cached version is still the old one.
        assertNull(detector.onAdvertisement("3.86.0", noBond))
        assertFalse(monitor.onAdvertisement("3.86.0", noBond))
        assertTrue(detector.allowsConnection())

        // RingSync on FirmwareUpdating.Failed: the new image may be running anyway.
        monitor.onFirmwareUpdated("3.89")
        assertNull(prefs.ringPairingKeyHash.value)
        assertNull(detector.onAdvertisement("3.86.0", noBond))
        assertFalse(monitor.onAdvertisement("3.86.0", noBond))
        assertTrue(detector.allowsConnection())
    }

    @Test
    fun firmwareUpdateLiftsAnEarlierBrokenClassification() {
        prefs.setRingPairingKeyHash(bondHash)
        assertTrue(detector.onAdvertisement("3.86.0", noBond) is BrokenRingPairingDetector.Change.Broken)

        monitor.onFirmwareUpdated("3.89.0")
        assertEquals(BrokenRingPairingDetector.Change.Restored, storedHashChanged())
        assertTrue(detector.allowsConnection())
        assertNull(detector.onAdvertisement("3.89.0", noBond))
    }

    @Test
    fun linkWithoutAdvertisedHashLiftsBrokenClassification() {
        // Ring updated to firmware without the bond hash before the stored hash was forgotten.
        prefs.setRingPairingKeyHash(bondHash)
        assertTrue(detector.onAdvertisement("3.89.0", noBond) is BrokenRingPairingDetector.Change.Broken)

        // A link still gets through (e.g. at app launch) and works.
        assertEquals(BrokenRingPairingDetector.Change.Restored, detector.onEncryptedLink())
        monitor.onEncryptedLinkConfirmed("3.89.0", noBond)
        assertNull(prefs.ringPairingKeyHash.value)
        assertNull(storedHashChanged())

        assertNull(detector.onAdvertisement("3.89.0", noBond))
        assertTrue(detector.allowsConnection())
    }

    private fun advertisingOurBond() {
        prefs.setRingPairingKeyHash(bondHash)
        assertNull(detector.onAdvertisement("3.94.0", bondHash))
    }

    private val lostPairing = BrokenRingPairingDetector.Change.Broken(StaleBondReason.PhoneLostPairing, phoneMayHoldOldBond = false)

    @Test
    fun setupFailuresInQuickSuccessionMeanLostPairing() {
        advertisingOurBond()
        assertNull(detector.onLinkSetupFailed())
        assertNull(detector.onLinkSetupFailed())
        assertEquals(lostPairing, detector.onLinkSetupFailed())
        assertFalse(detector.allowsConnection())
    }

    @Test
    fun scatteredSetupFailuresDoNotAddUp() {
        advertisingOurBond()
        assertNull(detector.onLinkSetupFailed())
        assertNull(detector.onLinkSetupFailed())
        time += 11.minutes
        assertNull(detector.onLinkSetupFailed())
        assertNull(detector.onLinkSetupFailed())
        assertTrue(detector.allowsConnection())
        assertEquals(lostPairing, detector.onLinkSetupFailed())
    }

    @Test
    fun windowIsMeasuredFromThePreviousFailure() {
        advertisingOurBond()
        assertNull(detector.onLinkSetupFailed())
        time += 9.minutes
        assertNull(detector.onLinkSetupFailed())
        time += 9.minutes
        assertEquals(lostPairing, detector.onLinkSetupFailed())
    }

    @Test
    fun workingLinkClearsSetupFailures() {
        advertisingOurBond()
        assertNull(detector.onLinkSetupFailed())
        assertNull(detector.onLinkSetupFailed())
        assertNull(detector.onEncryptedLink())
        assertNull(detector.onLinkSetupFailed())
        assertNull(detector.onLinkSetupFailed())
        assertTrue(detector.allowsConnection())
    }

    @Test
    fun lostPairingStillProbesEveryInterval() {
        advertisingOurBond()
        repeat(BrokenRingPairingDetector.SETUP_FAILURES_FOR_LOST_PAIRING) { detector.onLinkSetupFailed() }
        assertFalse(detector.allowsConnection())
        time += 2.minutes
        assertTrue(detector.allowsConnection())
        assertNull(detector.onLinkSetupFailed())
        assertFalse(detector.allowsConnection())
        assertEquals(BrokenRingPairingDetector.Change.Restored, detector.onEncryptedLink())
        assertTrue(detector.allowsConnection())
    }
}
