package coredevices.libindex.device

import co.touchlab.kermit.Logger
import coredevices.haversine.KMPHaversineSatellite
import coredevices.haversine.KMPHaversineSatelliteManager
import coredevices.haversine.KMPHaversineSatelliteState
import coredevices.libindex.IndexDevices
import coredevices.libindex.Rings
import coredevices.libindex.database.BasePreferences
import coredevices.libindex.database.PrefsCollectionIndexStorage
import coredevices.libindex.database.repository.RingTransferRepository
import coredevices.libindex.di.LibIndexCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Instant

class IndexDeviceManager(
    private val satelliteManager: KMPHaversineSatelliteManager,
    private val scope: LibIndexCoroutineScope,
    private val deviceFactory: IndexDeviceFactory,
    private val prefs: BasePreferences,
    // Not present on some platforms (iOS)
    private val associations: IndexPlatformBluetoothAssociations?,
    private val indexStorage: PrefsCollectionIndexStorage,
    private val transferRepo: RingTransferRepository,
): Rings {
    private val _rings = MutableStateFlow(emptyList<IndexDevice>())
    override val rings: IndexDevices = _rings
    val keyMissingEvents: Flow<IndexIdentifier> = associations?.keyMissingEvents ?: emptyFlow()

    override fun warnIfNoCompanionAssociations() {
        associations?.warnIfNoCompanionAssociations()
    }

    companion object {
        private val logger = Logger.withTag("IndexDeviceRepository")
    }

    /**
     * Moves the ring's scanned entry to [pairingState].
     */
    fun setPairingState(identifier: IndexIdentifier, name: String, pairingState: IndexPairingState) {
        _rings.update { prev ->
            val existing = prev.getByIDNamePair(identifier, name) as? PairableIndexDevice
                ?: return@update prev
            val updated = deviceFactory.create(
                identifier = existing.identifier,
                name = existing.name,
                scanResult = IndexScanResult(
                    identifier = existing.identifier,
                    name = existing.name,
                    rssi = existing.rssi,
                    currentImage = existing.currentImage,
                    pairingKeyHash = existing.pairingKeyHash,
                    receivedAt = existing.lastAdvertisedAt,
                ),
                pairingState = pairingState,
            )
            prev.map { if (it === existing) updated else it }
        }
    }

    private fun updateRing(
        satellite: KMPHaversineSatellite,
        state: KMPHaversineSatelliteState? = satellite.state.value,
        isUpdating: Boolean? = null,
    ) {
        _rings.update { prev ->
            val existingIdx = prev.indexOfFirst { satellite.id.equals(it.identifier.asString, ignoreCase = true) }
            val existing = if (existingIdx != -1) prev[existingIdx] as? KnownIndexDevice else null
            if (existingIdx != -1 && existing != null) {
                val resolvedState = state ?: run {
                    logger.w { "State is stale for ring update, ignoring" }
                    return@update prev
                }
                if (prefs.ringPairedName.value != satellite.name) {
                    prefs.setRingPairedName(satellite.name)
                }
                val fw = resolvedState.firmwareVersion.takeIf { it.isNotBlank() }
                if (fw != null && prefs.ringPairedFirmware.value != fw) {
                    prefs.setRingPairedFirmware(fw)
                }
                val serial = (resolvedState.programmedSerialNumber ?: resolvedState.serialNumber)
                    .takeIf { it.isNotBlank() }
                if (serial != null && prefs.ringPairedSerial.value != serial) {
                    prefs.setRingPairedSerial(serial)
                }
                prev
                    .toMutableList()
                    .apply {
                        set(
                            existingIdx,
                            deviceFactory.create(
                                identifier = existing.identifier,
                                name = existing.name,
                                isPaired = true,
                                satellite = satellite,
                                satelliteState = resolvedState,
                                isUpdating = isUpdating
                                    ?: (existing is InterviewedIndexDevice && (existing as InterviewedIndexDevice).updating)
                            )
                        )
                    }
            } else {
                prev
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun init() {
        scope.launch {
            // Re-reconcile on every change so the stored ring can't get stuck out of sync
            // with the platform bond list (e.g. unbonded while BLUETOOTH_CONNECT was denied).
            var warned = false
            associations?.associations?.collect { loaded ->
                val current = StoredPairing(prefs.ringPaired.value, prefs.ringPairedName.value)
                val decision = resolvePairedRing(
                    storedPairedId = current.id,
                    storedPairedName = current.name,
                    associations = loaded,
                )
                when (decision) {
                    PairedRingDecision.Clear ->
                        logger.d { "Paired ring ${current.id} not found in loaded bt associations, clearing paired state" }
                    is PairedRingDecision.Adopt ->
                        logger.d { "Found candidate ${decision.name} (${decision.identifier}) in bt associations, setting as paired ring" }
                    else -> {}
                }
                val next = current.applyDecision(decision)
                if (next != current) {
                    if (decision is PairedRingDecision.Clear || decision is PairedRingDecision.Adopt) {
                        prefs.setRingPairedNickname(null)
                        prefs.setRingPairedFirmware(null)
                        prefs.setRingPairedSerial(null)
                    }
                    prefs.setRingPaired(next.id)
                    prefs.setRingPairedName(next.name)
                }
                if (decision is PairedRingDecision.Adopt) {
                    // Runs after the prefs write above, so a later emission resolves to Keep
                    // instead of wiping again.
                    scope.launch(Dispatchers.IO) {
                        indexStorage.setLastSuccessfulCollectionIndex(null)
                        transferRepo.markTransfersAsPreviousIndexIteration()
                    }
                }
                if (loaded != null && !warned) {
                    warned = true
                    warnIfNotCompanionAssociated()
                }
            }
        }
        associations?.bondStateChanges?.onEach { evt ->
            if (evt.state == IndexBondState.NotBonded && evt.identifier.asString == prefs.ringPaired.value) {
                logger.d { "Received bond state change for paired ring ${evt.identifier.asString}, state=${evt.state}, removing paired state" }
                prefs.setRingPaired(null)
                prefs.setRingPairedName(null)
            } else if (evt.state == IndexBondState.Bonded && evt.identifier.asString == prefs.ringPaired.value) {
                logger.d { "Received bond state change for paired ring ${evt.identifier.asString}, state=${evt.state}, ring likely SOS'd, considering it a new iteration" }
                prefs.setRingPairingKeyHash(null)
                indexStorage.setLastSuccessfulCollectionIndex(null)
                transferRepo.markTransfersAsPreviousIndexIteration()
                evt.name?.let { prefs.setRingPairedName(it) }
            } else if (evt.state == IndexBondState.Bonded && prefs.ringPaired.value == null && evt.name?.contains("Pebble Index", ignoreCase = true) == true) {
                logger.d { "Received bond state change for unpaired ring ${evt.identifier.asString}, state=${evt.state}, setting as paired ring" }
                indexStorage.setLastSuccessfulCollectionIndex(null)
                transferRepo.markTransfersAsPreviousIndexIteration()
                prefs.setRingPaired(evt.identifier.asString)
                prefs.setRingPairedName(evt.name)
            }
        }?.flowOn(Dispatchers.IO)?.launchIn(scope)
        prefs.ringPaired
            .runningFold<String?, Pair<String?, String?>>(null to null) { (_, prev), new -> prev to new }
            .drop(1)
            .onEach { (old, new) ->
                logger.d { "Paired ring changed from $old to $new" }
                prefs.setRingPairingKeyHash(null)
                if (old != null && new == null) {
                    logger.d { "Ring unpaired, retiring in-flight transfers" }
                    transferRepo.markTransfersAsPreviousIndexIteration()
                }
                // remove old if it isnt the same as new, otherwise keep it to avoid UI flickering
                if (old != null && old != new) {
                    logger.d { "Removing old from list" }
                    prefs.setRingPairedNickname(null)
                    prefs.setRingPairedFirmware(null)
                    prefs.setRingPairedSerial(null)
                    _rings.update { prev ->
                        prev.filterNot { it.identifier.asString.equals(old, ignoreCase = true) }
                    }
                }
                if (new != null) {
                    logger.d { "Adding new to list" }
                    val known = deviceFactory.create(
                        identifier = IndexIdentifier(new),
                        name = prefs.ringPairedName.value ?: "Index 01",
                        isPaired = true,
                    )
                    _rings.update { prev -> prev.upsertRing(known) }
                }
                // Also makes the library let go of the old ring, whatever the scan mode.
                satelliteManager.notifyPairedSatelliteChanged()
            }.launchIn(scope)
        prefs.ringPairedNickname
            .drop(1)
            .onEach { nickname ->
                _rings.update { prev ->
                    prev.map { device ->
                        when (device) {
                            is RealInterviewedIndexDevice -> device.withNickname(nickname)
                            is RealKnownIndexDevice -> device.withNickname(nickname)
                            else -> device
                        }
                    }
                }
            }
            .launchIn(scope)
        satelliteManager.lastRing
            .flatMapLatest { satellite ->
                satellite?.state
                    ?.filterNotNull()
                    ?.filter { it.serialNumber.isNotBlank() }
                    ?.distinctUntilChangedBy { InterviewedFields.from(satellite, it) }
                    ?.map { satellite to it }
                    ?: emptyFlow()
            }
            .onEach { (satellite, state) -> updateRing(satellite, state) }
            .launchIn(scope)
    }

    // Without any CompanionDeviceManager association the app loses companion background privileges
    // (e.g. launch activities) so warn the user to re-pair. Associations for other
    // devices (e.g. a watch) are fine and still grant the privileges.
    private fun warnIfNotCompanionAssociated() {
        val associations = associations ?: return
        val pairedId = prefs.ringPaired.value ?: return
        associations.warnIfNoCompanionAssociations()
    }

    fun markFirmwareUpdatingState(identifier: KMPHaversineSatellite, isUpdating: Boolean) {
        updateRing(identifier, isUpdating = isUpdating)
    }

    fun addScanResult(result: IndexScanResult) {
        _rings.update { prev ->
            val existing = prev.getByIDNamePair(result.identifier, result.name)
            // A paired ring keeps its entry; a scan result must not turn it back into a
            // scanned one, nor add a second row for it.
            if (existing != null && !existing.isScanned) return@update prev
            prev.upsertRing(
                deviceFactory.create(
                    identifier = result.identifier,
                    name = result.name,
                    scanResult = result,
                    pairingState = existing.inheritedPairingState(),
                )
            )
        }
    }

    fun clearScanResults() {
        _rings.update { prev ->
            prev.filterNot { it.isScanned }
        }
    }
}

/** The satellite state fields an [InterviewedIndexDevice] snapshots; other state changes (rssi, nearby) don't rebuild it. */
internal data class InterviewedFields(
    val name: String?,
    val firmwareVersion: String,
    val serialNumber: String,
    val programmedSerialNumber: String?,
) {
    companion object {
        fun from(satellite: KMPHaversineSatellite, state: KMPHaversineSatelliteState) = InterviewedFields(
            name = satellite.name,
            firmwareVersion = state.firmwareVersion,
            serialNumber = state.serialNumber,
            programmedSerialNumber = state.programmedSerialNumber,
        )
    }
}

/** Built from a scan result, so superseded by the next one and dropped when the scan ends. */
internal val IndexDevice.isScanned: Boolean
    get() = this is DiscoveredIndexDevice

/**
 * A ring entering failsafe advertises a slightly different address but keeps its name, so a
 * scanned entry also matches on name.
 */
internal fun IndexDevice.isSameRing(identifier: IndexIdentifier, name: String): Boolean =
    this.identifier.asString.equals(identifier.asString, ignoreCase = true) ||
        (isScanned && this.name == name)

/**
 * Get entry by identifier & name.
 * Required because failsafe can have a different identifier.
 */
internal fun List<IndexDevice>.getByIDNamePair(identifier: IndexIdentifier, name: String): IndexDevice? =
    firstOrNull { it.isSameRing(identifier, name) }

/**
 * Get pairing state to be inherited for updating device entry type, resets if e.g. Failsafe occurs
 */
internal fun IndexDevice?.inheritedPairingState(): IndexPairingState =
    (this as? PairableIndexDevice)?.pairingState ?: IndexPairingState.NotPaired

/**
 * Inserts [device] in place of every entry for the same ring. The devices screen keys its rows by
 * identifier, so two entries for one ring crash it.
 */
internal fun List<IndexDevice>.upsertRing(device: IndexDevice): List<IndexDevice> {
    val at = indexOfFirst { it.isSameRing(device.identifier, device.name) }
    if (at == -1) return this + device
    return mapIndexedNotNull { index, existing ->
        when {
            index == at -> device
            existing.isSameRing(device.identifier, device.name) -> null
            else -> existing
        }
    }
}

@Suppress("ArrayInDataClass")
data class IndexScanResult(
    val identifier: IndexIdentifier,
    val name: String,
    val rssi: Int,
    val currentImage: IndexImage,
    val manufacturerData: ByteArray? = null,
    val pairingKeyHash: Int? = null,
    val receivedAt: Instant? = null,
)

internal data class StoredPairing(val id: String?, val name: String?)

/** Pure state transition; the caller keeps the side effects (collection wipe, logging). */
internal fun StoredPairing.applyDecision(decision: PairedRingDecision): StoredPairing =
    when (decision) {
        PairedRingDecision.Keep -> this
        PairedRingDecision.Clear -> StoredPairing(null, null)
        is PairedRingDecision.UpdateName -> copy(name = decision.name)
        is PairedRingDecision.Adopt -> StoredPairing(decision.identifier, decision.name)
    }

internal sealed interface PairedRingDecision {
    data object Keep : PairedRingDecision
    data object Clear : PairedRingDecision
    data class UpdateName(val name: String) : PairedRingDecision
    data class Adopt(val identifier: String, val name: String) : PairedRingDecision
}

/**
 * Pure decision for what to do with the stored paired ring, re-evaluated whenever the
 * association list changes.
 *
 * [associations] is null when the platform has no bt association support (iOS) or the
 * list has not been loaded yet (BLUETOOTH_CONNECT not granted / BT off). Must never
 * resolve to [PairedRingDecision.Clear] in that case.
 */
internal fun resolvePairedRing(
    storedPairedId: String?,
    storedPairedName: String?,
    associations: List<IndexAssociation>?,
): PairedRingDecision {
    if (associations == null) return PairedRingDecision.Keep
    if (storedPairedId != null) {
        val match = associations.firstOrNull { it.identifier == IndexIdentifier(storedPairedId) }
        return when {
            match == null -> PairedRingDecision.Clear
            match.deviceName != storedPairedName -> PairedRingDecision.UpdateName(match.deviceName)
            else -> PairedRingDecision.Keep
        }
    }
    val candidate = associations.firstOrNull { it.deviceName.contains("Pebble Index", ignoreCase = true) }
    return candidate?.let { PairedRingDecision.Adopt(it.identifier.asString, it.deviceName) }
        ?: PairedRingDecision.Keep
}