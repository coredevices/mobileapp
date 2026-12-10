package coredevices.ring.service

import coredevices.libindex.database.BasePreferences
import coredevices.libindex.device.PAIRING_KEY_HASH_NONE
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Decides whether the pairing with the paired ring is broken where the phone can't see or remove its own bond (iOS),
 * from the bond hash the ring advertises and how its links end. While it is broken, connections are held back so the
 * ring isn't retried every few seconds, and so an unbonded ring isn't connected to outside the pairing flow; when only
 * this phone's side looks lost the ring still gets a connection every [probeInterval], in case it was a false alarm.
 *
 * Mutate from one coroutine at a time; [allowsConnection] may be read from any thread.
 */
class BrokenRingPairingDetector(
    private val prefs: BasePreferences,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val probeInterval: Duration = 2.minutes,
) {
    companion object {
        internal const val SETUP_FAILURES_FOR_LOST_PAIRING = 3
        /** Longest gap between consecutive setup failures that still counts them as one run. */
        internal val SETUP_FAILURE_WINDOW = 10.minutes
    }

    sealed interface Change {
        data class Broken(val reason: StaleBondReason, val phoneMayHoldOldBond: Boolean) : Change
        data object Restored : Change
    }

    private data class State(
        val broken: StaleBondReason? = null,
        /** The latest hash-carrying advertisement carried the stored hash. */
        val advertisesOurBond: Boolean = false,
        val setupFailures: Int = 0,
        val lastSetupFailure: TimeMark? = null,
        val peerRemovedPairing: Boolean = false,
    )

    private val state = MutableStateFlow(State())

    fun allowsConnection(): Boolean {
        val current = state.value
        return when (current.broken) {
            null -> true
            StaleBondReason.PhoneLostPairing ->
                current.lastSetupFailure.let { it == null || it.elapsedNow() >= probeInterval }
            // The ring advertises our bond again: let a link show whether it works.
            else -> current.advertisesOurBond
        }
    }

    fun onAdvertisement(firmwareVersion: String, hash: Int?): Change? {
        if (hash == null || !RingPairingKeyMonitor.advertisesPairingKeyHash(firmwareVersion)) return null
        val expected = prefs.expectedPairingKeyHash ?: return null
        val current = state.value
        if (hash == expected) {
            state.value = current.copy(advertisesOurBond = true)
            return null
        }
        val reason = if (hash == PAIRING_KEY_HASH_NONE) StaleBondReason.RingReset else StaleBondReason.PairedElsewhere
        state.value = current.copy(broken = reason, advertisesOurBond = false, setupFailures = 0, lastSetupFailure = null)
        return if (current.broken == reason) null else Change.Broken(reason, current.peerRemovedPairing)
    }

    /** A link to the paired ring was refused or dropped before its setup completed. */
    fun onLinkSetupFailed(): Change? {
        val current = state.value
        if (!current.advertisesOurBond || prefs.expectedPairingKeyHash == null) return null
        val now = timeSource.markNow()
        if (current.broken == StaleBondReason.PhoneLostPairing) {
            state.value = current.copy(setupFailures = current.setupFailures + 1, lastSetupFailure = now)
            return null
        }
        val recent = current.lastSetupFailure?.let { it.elapsedNow() < SETUP_FAILURE_WINDOW } == true
        val failures = if (recent) current.setupFailures + 1 else 1
        if (failures < SETUP_FAILURES_FOR_LOST_PAIRING) {
            state.value = current.copy(setupFailures = failures, lastSetupFailure = now)
            return null
        }
        state.value = current.copy(broken = StaleBondReason.PhoneLostPairing, setupFailures = failures, lastSetupFailure = now)
        return Change.Broken(StaleBondReason.PhoneLostPairing, current.peerRemovedPairing)
    }

    /** The OS said the ring removed its pairing information while the phone still holds a bond for it. */
    fun onPeerRemovedPairingInformation(): Change? {
        val current = state.value
        if (current.peerRemovedPairing) return null
        state.value = current.copy(peerRemovedPairing = true)
        return if (current.broken == StaleBondReason.RingReset) Change.Broken(StaleBondReason.RingReset, true) else null
    }

    /** An encrypted link to the paired ring worked. */
    fun onEncryptedLink(): Change? = clear(keepAdvertisesOurBond = true)

    /** Call when the stored bond hash or the paired ring changes. */
    fun reset(): Change? = clear(keepAdvertisesOurBond = false)

    private fun clear(keepAdvertisesOurBond: Boolean): Change? {
        val current = state.value
        state.value = State(advertisesOurBond = keepAdvertisesOurBond && current.advertisesOurBond)
        return if (current.broken != null) Change.Restored else null
    }
}
