package coredevices.ring.service

import coredevices.libindex.database.BasePreferences
import coredevices.libindex.device.PAIRING_KEY_HASH_NONE
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

enum class StaleBondReason {
    /** The ring advertises that it has no bond. */
    RingReset,
    /** The ring advertises a different bond than the one this phone last used. */
    PairedElsewhere,
    /** The ring still advertises the bond this phone last used but refuses its links: the phone lost its side. */
    PhoneLostPairing,
}

/**
 * Decides when the phone's bond to the paired ring is stale: the OS reported a missing key for it
 * and, within [window] either side, the ring advertised a bond hash that can't match ours.
 * Fires at most once until [reset].
 */
class StaleRingBondDetector(
    private val prefs: BasePreferences,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val window: Duration = 30.seconds,
) {
    private var lastKeyMissing: TimeMark? = null
    private var lastStaleAdvert: Pair<TimeMark, StaleBondReason>? = null
    private var fired = false

    fun onKeyMissing(): StaleBondReason? {
        lastKeyMissing = timeSource.markNow()
        val (at, reason) = lastStaleAdvert ?: return null
        return fireIfRecent(at, reason)
    }

    fun onAdvertisement(firmwareVersion: String, hash: Int?): StaleBondReason? {
        if (hash == null || !RingPairingKeyMonitor.advertisesPairingKeyHash(firmwareVersion)) return null
        val expected = prefs.expectedPairingKeyHash
        val reason = when {
            hash == PAIRING_KEY_HASH_NONE -> StaleBondReason.RingReset
            expected != null && hash != expected -> StaleBondReason.PairedElsewhere
            else -> {
                lastStaleAdvert = null
                return null
            }
        }
        lastStaleAdvert = timeSource.markNow() to reason
        val keyMissingAt = lastKeyMissing ?: return null
        return fireIfRecent(keyMissingAt, reason)
    }

    /** Call when the phone's bond is known good again or the paired ring changes. */
    fun reset() {
        lastKeyMissing = null
        lastStaleAdvert = null
        fired = false
    }

    private fun fireIfRecent(otherSignalAt: TimeMark, reason: StaleBondReason): StaleBondReason? {
        if (fired || otherSignalAt.elapsedNow() > window) return null
        fired = true
        return reason
    }
}
