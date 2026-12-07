package coredevices.libindex.device

import io.rebble.libpebblecommon.connection.bt.ble.pebble.LEConstants.UNBOND_REASON_AUTH_CANCELLED
import io.rebble.libpebblecommon.connection.bt.ble.pebble.LEConstants.UNBOND_REASON_AUTH_FAILED
import io.rebble.libpebblecommon.connection.bt.ble.pebble.LEConstants.UNBOND_REASON_AUTH_REJECTED
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * Android's unbond reason does not say why a pairing failed: AOSP gives AUTH_FAILED for a ring
 * bonded elsewhere, a dropped link and the user's cancel alike, and Samsung gives REMOVED (9)
 * for a ring bonded elsewhere. "Already paired" has to follow the bond the ring advertises.
 */
class PairingFailureTest {
    private val unbondReasonRemoved = 9

    private fun pairable(keyHash: Int? = null, heardAt: Instant? = null) = object : PairableIndexDevice {
        override val identifier = IndexIdentifier("DD26BE252F6D")
        override val name = "Pebble Index F6D"
        override val rssi = -50
        override val pairingState: IndexPairingState = IndexPairingState.NotPaired
        override val currentImage = IndexImage.Primary
        override val pairingKeyHash = keyHash
        override val lastAdvertisedAt = heardAt
        override suspend fun pair() = IndexPairingResult.Success
    }

    @Test
    fun ringAdvertisingABondIsAlreadyPairedWhateverTheReason() {
        for (reason in listOf(UNBOND_REASON_AUTH_FAILED, UNBOND_REASON_AUTH_REJECTED, unbondReasonRemoved, -1, null)) {
            assertIs<PairingRequestResult.RingAlreadyPaired>(pairingFailureFor(reason, ringHoldsBond = true))
        }
    }

    @Test
    fun ringAdvertisingNoBondIsNeverAlreadyPaired() {
        for (reason in listOf(UNBOND_REASON_AUTH_FAILED, UNBOND_REASON_AUTH_REJECTED, unbondReasonRemoved, -1, null)) {
            assertIs<PairingRequestResult.Error>(pairingFailureFor(reason, ringHoldsBond = false))
        }
    }

    @Test
    fun cancelIsTheUsersChoiceEvenWhenTheRingHoldsABond() {
        assertIs<PairingRequestResult.UserRejected>(pairingFailureFor(UNBOND_REASON_AUTH_CANCELLED, ringHoldsBond = true))
        assertIs<PairingRequestResult.UserRejected>(pairingFailureFor(UNBOND_REASON_AUTH_CANCELLED, ringHoldsBond = false))
    }

    @Test
    fun onlyAnAdvertisedKeyHashCountsAsPairedToAnotherDevice() {
        assertTrue(pairable(0x9EFC).isPairedToAnotherDevice)
        assertFalse(pairable(PAIRING_KEY_HASH_NONE).isPairedToAnotherDevice)
        assertFalse(pairable(null).isPairedToAnotherDevice)
    }

    @Test
    fun ringUnheardForThreeSecondsNeedsAnotherButtonPress() {
        val heardAt = Instant.fromEpochMilliseconds(1_000_000)
        val ring = pairable(heardAt = heardAt)
        assertFalse(ring.needsButtonPress(heardAt))
        assertFalse(ring.needsButtonPress(heardAt + 2999.milliseconds))
        assertTrue(ring.needsButtonPress(heardAt + 3.seconds))
        assertTrue(ring.needsButtonPress(heardAt + 30.seconds))
        // No advertisement captured: nothing to go stale.
        assertFalse(pairable().needsButtonPress(heardAt))
    }
}
