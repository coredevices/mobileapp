package coredevices.libindex.device

import org.koin.core.component.KoinComponent
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

val DEFAULT_RSSI_CONNECTION_TIMEOUT = 30.seconds

sealed interface IndexDevice {
    val identifier: IndexIdentifier
    val name: String
    val nickname: String? get() = null
}

fun IndexDevice.displayName(): String {
    val actualNickname = nickname
    return if (!actualNickname.isNullOrEmpty()) actualNickname else name
}

expect fun String.toPlatformAddress(): String

class IndexIdentifier(
    private val identifier: String
) : KoinComponent {
    val asString: String
        get() = identifier

    val asPlatformAddress: String = identifier.toPlatformAddress()

    companion object {
        fun fromPlatformAddress(address: String): IndexIdentifier {
            return IndexIdentifier(address.replace(":", ""))
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        val otherId = when (other) {
            is String -> other
            is IndexIdentifier -> other.identifier
            else -> return false
        }

        return identifier.equals(otherId, ignoreCase = true)
    }
}

enum class IndexImage {
    Primary, // Normal firmware
    Failsafe, // Recovery
    ProductionTest // Factory QA - overwritten by normal fw
}

interface KnownIndexDevice: IndexDevice {
    val firmwareVersion: String? get() = null
    val serialNumber: String? get() = null
    fun setNickname(nickname: String?)
    fun remove()
    suspend fun measureRSSI(connectionTimeout: Duration = DEFAULT_RSSI_CONNECTION_TIMEOUT): RSSIMeasurement
}

sealed interface IndexPairingState {
    object NotPaired : IndexPairingState
    object Pairing : IndexPairingState
    data class Error(val error: IndexPairingResult) : IndexPairingState
}

/**
 * A ring seen by a scan.
 * See [PairableIndexDevice], [RepairableIndexDevice], [InterviewedIndexDevice]
 */
interface DiscoveredIndexDevice: IndexDevice {
    val rssi: Int
    val currentImage: IndexImage
}

/**
 * Pairable device, e.g. a device on [IndexImage.Primary] firmware.
 */
interface PairableIndexDevice: DiscoveredIndexDevice {
    val pairingState: IndexPairingState

    /**
     * Hash of the Bluetooth key the ring advertised holding, [PAIRING_KEY_HASH_NONE] while it
     * holds none. Null when no advertisement was captured. Firmware before 3.86 carries a
     * user-id hash in the same bits.
     */
    val pairingKeyHash: Int? get() = null

    /** When the ring's latest advertisement was received, null when none was captured. */
    val lastAdvertisedAt: Instant? get() = null
    suspend fun pair(): IndexPairingResult
}

/**
 * An unpaired ring advertises for only about 10 s after a button press. One that has not been
 * heard for this long has most likely gone quiet and can't be reached until it is pressed again.
 */
val ADVERTISEMENT_STALE_AFTER = 3.seconds

/** The ring has gone unheard for [ADVERTISEMENT_STALE_AFTER], so pairing needs another button press first. */
fun PairableIndexDevice.needsButtonPress(now: Instant): Boolean =
    lastAdvertisedAt.let { it != null && now - it >= ADVERTISEMENT_STALE_AFTER }

/** What a ring advertises as its pairing key hash while it holds no bond. */
const val PAIRING_KEY_HASH_NONE = 0xFFFF

/**
 * The ring advertises a bond, and a ring that is pairable here is not bonded to this phone, so
 * it will refuse to pair until it is reset (SOS).
 */
val PairableIndexDevice.isPairedToAnotherDevice: Boolean
    get() = pairingKeyHash.let { it != null && it != PAIRING_KEY_HASH_NONE }

/**
 * Repairable device, usually a device on [IndexImage.ProductionTest] as [forceFailsafe] will
 * restore it.
 */
interface RepairableIndexDevice: DiscoveredIndexDevice {
    /**
     * Attempts to force failsafe (invalidate primary image) to repair a device in e.g. production
     * test firmware.
     *
     * Requires a working bond when on [IndexImage.Primary].
     */
    suspend fun forceFailsafe()
}

interface InterviewedIndexDevice: KnownIndexDevice {
    override val firmwareVersion: String
    override val serialNumber: String
    val mac: String
    val updating: Boolean
}

val DiscoveredIndexDevice.isFailsafe: Boolean get() = currentImage == IndexImage.Failsafe