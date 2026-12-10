package coredevices.ring.service

import co.touchlab.kermit.Logger
import coredevices.libindex.database.BasePreferences
import coredevices.libindex.device.PAIRING_KEY_HASH_NONE

/**
 * Tracks the LTK hash the paired ring advertises (firmware 3.86+). The hash is only stored after
 * an encrypted link succeeds, so it always reflects a key the phone's bond matched; a later
 * advertisement carrying a different hash means the ring has dropped its pairing.
 */
class RingPairingKeyMonitor(private val prefs: BasePreferences) {
    companion object {
        private val logger = Logger.withTag("RingPairingKeyMonitor")
        private const val MIN_FIRMWARE_MAJOR = 3
        private const val MIN_FIRMWARE_MINOR = 86

        internal fun advertisesPairingKeyHash(firmwareVersion: String): Boolean {
            val parts = firmwareVersion.split('.')
            val major = parts.getOrNull(0)?.toIntOrNull() ?: return false
            val minor = parts.getOrNull(1)?.toIntOrNull() ?: return false
            return major > MIN_FIRMWARE_MAJOR || (major == MIN_FIRMWARE_MAJOR && minor >= MIN_FIRMWARE_MINOR)
        }
    }

    private var reportedMismatch: Int? = null

    fun onEncryptedLinkConfirmed(firmwareVersion: String, hash: Int?) {
        if (hash == null || !advertisesPairingKeyHash(firmwareVersion)) return
        reportedMismatch = null
        if (hash == PAIRING_KEY_HASH_NONE) {
            // A ring that just encrypted a link holds a bond, so this firmware doesn't advertise its hash.
            if (prefs.ringPairingKeyHash.value != null) {
                logger.i { "Ring advertises no pairing key hash on an encrypted link (firmware $firmwareVersion); forgetting the stored one" }
                prefs.setRingPairingKeyHash(null)
            }
            return
        }
        if (prefs.ringPairingKeyHash.value != hash) {
            logger.i { "Storing pairing key hash ${hash.toPairingKeyHex()} (firmware $firmwareVersion)" }
            prefs.setRingPairingKeyHash(hash)
        }
    }

    /** A firmware update started or ended; the new image can advertise something else, so the hash is learned again on the next encrypted link. */
    fun onFirmwareUpdated(newVersion: String) {
        if (prefs.ringPairingKeyHash.value == null) return
        logger.i { "Firmware update to $newVersion; forgetting the stored pairing key hash" }
        prefs.setRingPairingKeyHash(null)
    }

    /** True once per run of advertisements whose [hash] contradicts the stored one. */
    fun onAdvertisement(firmwareVersion: String, hash: Int?): Boolean {
        val expected = prefs.expectedPairingKeyHash ?: return false
        if (hash == null || !advertisesPairingKeyHash(firmwareVersion)) return false
        if (hash == expected) {
            reportedMismatch = null
            return false
        }
        if (reportedMismatch == hash) return false
        reportedMismatch = hash
        logger.w {
            "Ring advertises pairing key hash ${hash.toPairingKeyHex()} but ${expected.toPairingKeyHex()} was expected; its pairing has likely been reset"
        }
        return true
    }
}

internal fun Int.toPairingKeyHex(): String = "0x" + toString(16).padStart(4, '0')

/** The stored hash, or null when there is none to compare with: no bond hashes to [PAIRING_KEY_HASH_NONE]. */
internal val BasePreferences.expectedPairingKeyHash: Int?
    get() = ringPairingKeyHash.value?.takeIf { it != PAIRING_KEY_HASH_NONE }
