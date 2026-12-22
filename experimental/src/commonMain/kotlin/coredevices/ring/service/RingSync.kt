package coredevices.ring.service

import co.touchlab.kermit.Logger
import org.jetbrains.compose.resources.getString
import coreapp.ring.generated.resources.Res
import coreapp.ring.generated.resources.ring_sync_bug_prompt_body
import coreapp.ring.generated.resources.ring_sync_bug_prompt_title
import coredevices.analytics.CoreAnalytics
import coredevices.firestore.UsersDao
import coredevices.haversine.BluetoothFailureReason
import coredevices.haversine.DataDecodeException
import coredevices.haversine.KMPHaversineAdvertisement
import coredevices.haversine.KMPHaversineSatellite
import coredevices.haversine.KMPHaversineSatelliteManager
import coredevices.haversine.SatelliteStatus
import coredevices.haversine.TransferStatus
import coredevices.haversine.fingerprintMatchesFailsafe
import coredevices.haversine.fingerprintMatchesPTF
import coredevices.haversine.removeDCBias
import coredevices.resampler.Resampler
import coredevices.libindex.database.entity.RingTransferStatus
import coredevices.ring.battery.RingBatteryLifeStore
import coredevices.ring.data.entity.room.TraceEventData
import coredevices.ring.database.Preferences
import coredevices.libindex.database.repository.RingTransferRepository
import coredevices.libindex.device.DiscoveredIndexDevice
import coredevices.libindex.device.IndexDeviceManager
import coredevices.libindex.device.IndexIdentifier
import coredevices.libindex.device.IndexImage
import coredevices.libindex.device.PAIRING_KEY_HASH_NONE
import coredevices.libindex.device.isFailsafe
import coredevices.ring.service.recordings.RecordingProcessingQueue
import coredevices.ring.storage.RecordingStorage
import coredevices.ring.util.trace.RingTraceSession
import coredevices.util.CompanionDevice
import coredevices.util.CoreConfigFlow
import coredevices.util.Platform
import coredevices.util.SecondaryProfileWarning
import coredevices.util.isIOS
import coredevices.util.transcription.TranscriptionService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.serialization.json.Json
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.time.measureTime
import kotlin.uuid.Uuid

private fun ShortArray.toByteArrayLe(): ByteArray {
    val bytes = ByteArray(size * 2)
    for (i in indices) {
        val s = this[i].toInt()
        bytes[i * 2] = s.toByte()
        bytes[i * 2 + 1] = (s shr 8).toByte()
    }
    return bytes
}

expect fun onPlayPause()
expect fun onNextTrack()
expect fun onPreviousTrack()

sealed interface RingEvent {
    val ringId: String
    abstract class Transfer : RingEvent {
        data class InProgress(
            override val ringId: String,
            val transferId: Long?,
            val progress: Float
        ) : Transfer()

        data class Failure(
            override val ringId: String,
            val transferId: Long?,
            val collectionIndex: Int?
        ) : Transfer()
    }

    interface FirmwareUpdate: RingEvent {
        val newVersion: String
        val isFailsafe: Boolean
        data class Started(
            override val ringId: String,
            override val newVersion: String,
            override val isFailsafe: Boolean
        ) : FirmwareUpdate

        data class Failed(
            override val ringId: String,
            override val newVersion: String,
            override val isFailsafe: Boolean
        ) : FirmwareUpdate

        /** The update never got underway (typically we couldn't connect); it will be retried. */
        data class NotStarted(
            override val ringId: String,
            override val newVersion: String,
            override val isFailsafe: Boolean
        ) : FirmwareUpdate

        data class Success(
            override val ringId: String,
            override val newVersion: String,
            override val isFailsafe: Boolean
        ) : FirmwareUpdate
    }

    data class BluetoothPeerPairingIssue(
        override val ringId: String,
        /** The ring advertises no bond; a stale-bond removal may still follow and supersede this. */
        val awaitingStaleBondCheck: Boolean = false,
        val staleBondRemovalFailed: Boolean = false,
        /** Set when [BrokenRingPairingDetector] classified the issue (iOS). */
        val reason: StaleBondReason? = null,
        val phoneMayHoldOldBond: Boolean = false,
    ) : RingEvent

    /** A pairing reported broken by [BrokenRingPairingDetector] works again. */
    data class PairingRestored(override val ringId: String) : RingEvent

    data class StaleBondRemoved(
        override val ringId: String,
        val ringWasReset: Boolean,
    ) : RingEvent

    data class CollectionsEvicted(
        override val ringId: String,
        val count: Int,
    ) : RingEvent
}

class RingSync(
    private val prefs: Preferences,
    private val recordingStorage: RecordingStorage,
    private val buttonSequenceRecorder: IndexButtonSequenceRecorder,
    private val buttonActionHandler: IndexButtonActionHandler,
    private val recordingProcessingQueue: RecordingProcessingQueue,
    private val indexNotificationManager: IndexNotificationManager,
    private val ringTransferRepository: RingTransferRepository,
    private val coreAnalytics: CoreAnalytics,
    private val usersDao: UsersDao,
    private val scope: RecordingBackgroundScope,
    private val trace: RingTraceSession,
    private val deviceManager: IndexDeviceManager,
    private val batteryLifeStore: RingBatteryLifeStore,
    private val brokenRingPairing: BrokenRingPairingDetector,
): KoinComponent {
    companion object {
        private val logger = Logger.withTag("RingSync")
        const val TARGET_SAMPLE_RATE = 16000
        private val SCAN_INTERVAL = 3.seconds
        private val SCAN_ERROR_BACKOFF = 3.seconds
        private val RECENT_CONNECTION_WINDOW = 30.seconds
        val SATELLITE_HW_VER = Pair(11, 0)
        val badCollectionsDir: Path = Path(SystemTemporaryDirectory, "bad_collections").also {
            SystemFileSystem.createDirectories(it, mustCreate = false)
        }
    }
    private var syncJob: Job? = null
    private var lastConnectionActivity: TimeMark? = null
    private val saveSemaphore = Semaphore(permits = 8)
    private val pairingKeyMonitor = RingPairingKeyMonitor(prefs)
    private val staleBondMutex = Mutex()
    private val staleBondDetector = StaleRingBondDetector(prefs)
    private val _lastRing: MutableStateFlow<KMPHaversineSatellite?> = MutableStateFlow(null)
    val lastRing = _lastRing.asStateFlow()

    private val _lastSyncedAt: MutableStateFlow<Instant?> = MutableStateFlow(null)
    val lastSyncedAt = _lastSyncedAt.asStateFlow()

    private fun resample(samples: ShortArray, sampleRate: Int): ShortArray {
        val resampler = Resampler(sampleRate, TARGET_SAMPLE_RATE)
        return resampler.process(samples)
    }

    private val _ringEvents = MutableSharedFlow<RingEvent>(replay = 1, extraBufferCapacity = 50, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val ringEvents = _ringEvents.asSharedFlow()

    val batteryVoltage = MutableSharedFlow<Pair<String, UShort?>>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private fun logTransferEvent(
        latency: Long?,
        rssi: Int?,
        serialNumber: String?,
        audioDuration: Duration,
        transferStartIndex: Int,
        transferEndIndex: Int,
    ) {
        coreAnalytics.logEvent(
            "ring.transfer_complete",
            buildMap {
                put("ring_serial", serialNumber ?: "<none>")
                put("recording_duration_ms", audioDuration.inWholeMilliseconds)
                latency?.let {
                    put("adv_to_button_press_latency_ms", latency)
                }
                rssi?.let {
                    put("rssi", rssi)
                }
                put("transfer_start_index", transferStartIndex)
                put("transfer_end_index_inclusive", transferEndIndex)
            }
        )
    }

    private fun logTransferFailedEvent(
        serialNumber: String?,
        rssi: Int?,
        transferStartIndex: Int?,
        reason: String?,
        recoverable: Boolean,
    ) {
        coreAnalytics.logEvent(
            "ring.transfer_failed",
            buildMap {
                put("ring_serial", serialNumber ?: "<none>")
                rssi?.let {
                    put("rssi", rssi)
                }
                transferStartIndex?.let {
                    put("transfer_start_index", it)
                }
                put("failure_reason", reason ?: "<unknown>")
                put("recoverable", recoverable)
            }
        )
    }

    private fun saveBadCollectionData(data: ByteArray): String {
        val filename = "bad_collection_${Clock.System.now()}.bin"
        scope.launch(Dispatchers.IO) {
            SystemFileSystem.sink(Path(SystemTemporaryDirectory, "bad_collections", filename)).buffered().use {
                it.write(data)
            }
        }
        return filename
    }

    private fun isPairedRing(id: String): Boolean =
        prefs.ringPaired.value?.replace(":", "").equals(id.replace(":", ""), ignoreCase = true)

    private suspend fun checkPairingKeyHash(satelliteManager: KMPHaversineSatelliteManager, advertisement: KMPHaversineAdvertisement) {
        if (!isPairedRing(advertisement.id)) return
        val fingerprint = advertisement.cacheableStateFingerprint ?: return
        if (fingerprintMatchesFailsafe(fingerprint) || fingerprintMatchesPTF(fingerprint)) return
        val satellite = satelliteManager.lastRing.value?.takeIf { it.id.equals(advertisement.id, ignoreCase = true) }
            ?: satelliteManager.getSatelliteById(advertisement.id)
        val firmwareVersion = satellite?.state?.value?.firmwareVersion ?: return
        if (get<Platform>().isIOS) {
            applyBrokenPairingChange(advertisement.id) {
                brokenRingPairing.onAdvertisement(firmwareVersion, advertisement.pairingKeyHash)
            }
            return
        }
        val mismatch = pairingKeyMonitor.onAdvertisement(firmwareVersion, advertisement.pairingKeyHash)
        val staleBond = staleBondMutex.withLock {
            staleBondDetector.onAdvertisement(firmwareVersion, advertisement.pairingKeyHash)
        }
        if (staleBond != null) {
            logger.i { "Stale bond decision for ${advertisement.id} on advertisement ${advertisement.pairingKeyHash?.toPairingKeyHex()}: $staleBond" }
            if (removeStaleBond(staleBond)) return
            _ringEvents.emit(RingEvent.BluetoothPeerPairingIssue(ringId = advertisement.id, staleBondRemovalFailed = true))
        } else if (mismatch) {
            val awaitingStaleBondCheck = advertisement.pairingKeyHash == PAIRING_KEY_HASH_NONE &&
                !get<CoreConfigFlow>().value.disableStaleRingBondRemoval
            _ringEvents.emit(
                RingEvent.BluetoothPeerPairingIssue(ringId = advertisement.id, awaitingStaleBondCheck = awaitingStaleBondCheck)
            )
        }
    }

    private suspend fun onKeyMissing(identifier: IndexIdentifier) {
        if (!isPairedRing(identifier.asString)) {
            logger.d { "Key missing for ${identifier.asString}, not the paired ring" }
            return
        }
        if (get<CoreConfigFlow>().value.disableStaleRingBondRemoval) {
            logger.i { "Key missing for paired ring ${identifier.asString}; stale bond removal disabled" }
            return
        }
        val staleBond = staleBondMutex.withLock { staleBondDetector.onKeyMissing() }
        if (staleBond == null) {
            logger.i { "Key missing for paired ring ${identifier.asString}; no stale bond decision" }
            return
        }
        logger.i { "Stale bond decision for ${identifier.asString} on key missing: $staleBond" }
        if (!removeStaleBond(staleBond)) {
            _ringEvents.emit(RingEvent.BluetoothPeerPairingIssue(ringId = identifier.asString, staleBondRemovalFailed = true))
        }
    }

    private suspend fun applyBrokenPairingChange(ringId: String, decide: () -> BrokenRingPairingDetector.Change?) {
        when (val change = staleBondMutex.withLock { decide() }) {
            is BrokenRingPairingDetector.Change.Broken -> {
                logger.w { "Pairing with $ringId looks broken (${change.reason}, phoneMayHoldOldBond=${change.phoneMayHoldOldBond}); holding back connections" }
                _ringEvents.emit(
                    RingEvent.BluetoothPeerPairingIssue(
                        ringId = ringId,
                        reason = change.reason,
                        phoneMayHoldOldBond = change.phoneMayHoldOldBond,
                    )
                )
            }
            BrokenRingPairingDetector.Change.Restored -> {
                logger.i { "Pairing with $ringId works again; connections resume" }
                _ringEvents.emit(RingEvent.PairingRestored(ringId))
            }
            null -> {}
        }
    }

    private suspend fun removeStaleBond(reason: StaleBondReason): Boolean {
        val pairedId = prefs.ringPaired.value ?: return false
        val removed = withContext(Dispatchers.IO) {
            get<CompanionDevice>().removeBond(IndexIdentifier(pairedId))
        }
        logger.i { "removeBond($pairedId) for stale bond ($reason) returned $removed" }
        if (removed) {
            _ringEvents.emit(
                RingEvent.StaleBondRemoved(ringId = pairedId, ringWasReset = reason == StaleBondReason.RingReset)
            )
        }
        return removed
    }

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    fun startSyncJob(satelliteManager: KMPHaversineSatelliteManager) {
        logger.d { "startSyncJob()" }
        val previousJob = syncJob
        previousJob?.cancel()
        // A restarted notification processor must not re-post the previous run's last event.
        _ringEvents.resetReplayCache()
        if (get<Platform>().isIOS) {
            //XXX: Pre-initialize transcription servicRingSync.kte to reduce latency on first use for demo
            val transcriptionService = get<TranscriptionService>()
            transcriptionService.earlyInit()
        }

        syncJob = scope.launch {
            // The previous job's teardown stops the shared native scan, so it must finish before ours starts
            previousJob?.join()
            val lifetimeCollectionCount = MutableSharedFlow<Pair<String, Int>>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
            launch {
                buttonActionHandler.handleButtonActions()
            }
            launch {
                indexNotificationManager.processRingSyncTransferNotifications(ringEvents)
            }
            launch {
                satelliteManager.advertisements.collect { checkPairingKeyHash(satelliteManager, it) }
            }
            launch {
                deviceManager.keyMissingEvents.collect { onKeyMissing(it) }
            }
            launch {
                prefs.ringPaired.collect {
                    staleBondMutex.withLock { staleBondDetector.reset() }
                    applyBrokenPairingChange(it.orEmpty()) { brokenRingPairing.reset() }
                }
            }
            launch {
                prefs.ringPairingKeyHash.drop(1).collect {
                    applyBrokenPairingChange(prefs.ringPaired.value.orEmpty()) { brokenRingPairing.reset() }
                }
            }
            launch(Dispatchers.IO) {
                lifetimeCollectionCount.debounce(1.seconds).collect {
                    val (serial, count) = it
                    logger.d { "Updating lifetime collection count for $serial to $count" }
                    coreAnalytics.updateRingLifetimeCollectionCount(serial, count)
                    usersDao.updateRingLifetimeCollectionCount(serial, count)
                }
            }
            launch(Dispatchers.IO) {
                batteryVoltage.debounce(1.seconds).collect {
                    val (serial, voltage) = it
                    logger.d { "Updating battery voltage for $serial to ${voltage}mv" }
                    coreAnalytics.updateRingBatteryVoltage(voltage?.toInt() ?: -1)
                    usersDao.updateRingBatteryVoltage(serial, voltage?.toInt() ?: -1)
                }
            }
            satelliteManager.lastRing.onEach {
                _lastRing.value = it
            }.launchIn(this)
            // Lets the battery estimate find the paired ring's serial without waiting for a recording.
            satelliteManager.lastRing.flatMapLatest { satellite ->
                satellite?.state?.filterNotNull()?.map { satellite to it } ?: emptyFlow()
            }.onEach { (satellite, state) ->
                val serial = (state.programmedSerialNumber ?: state.serialNumber).takeIf { it.isNotBlank() }
                val pairedId = prefs.ringPaired.value?.takeIf { isPairedRing(satellite.id) }
                if (serial != null && pairedId != null) batteryLifeStore.rememberPairedRing(serial, pairedId)
            }.launchIn(this)
            val secondaryProfileWarning = get<SecondaryProfileWarning>()
            if (secondaryProfileWarning.pending) {
                logger.i { "Waiting for secondary profile prompt before starting ring sync" }
                secondaryProfileWarning.awaitDecision()
            }
            // Run the satellite scan/sync loop when a ring is paired, or when an unpaired
            // ring is discovered in failsafe mode so it can be recovered via the scan.
            combine(prefs.ringPaired, deviceManager.rings, get<CoreConfigFlow>().flow) { paired, rings, config ->
                val isPaired = paired != null
                val isFailsafe = rings.any { it is DiscoveredIndexDevice && it.isFailsafe }
                Triple(isPaired, isFailsafe, config.disableRingBluetoothSync)
            }.distinctUntilChanged().map { (isPaired, isFailsafe, syncDisabled) ->
                if (syncDisabled) {
                    logger.i { "Ring Bluetooth sync disabled in settings, not running sync job" }
                } else if (isPaired) {
                    logger.d { "Ring is paired, enabling sync job" }
                } else if (isFailsafe) {
                    logger.d { "Failsafe ring discovered, enabling sync job to allow recovery" }
                }
                (isPaired || isFailsafe) && !syncDisabled
            }.collectLatest { syncEnabled ->
                if (syncEnabled) {
                    var lastIdx: Int = -1
                    var transferRange: IntRange? = null
                    logger.d { "Ring paired or failsafe ring discovered, starting scan/sync job" }
                    while (isActive) {
                        try {
                            logger.d { "Waiting for Bluetooth to become available..." }
                            trace.markEvent("wait_for_bluetooth")
                            satelliteManager.awaitBluetoothReady()
                            trace.markEvent("bluetooth_available")
                            logger.d { "Bluetooth is available, starting Ring sync job" }
                            satelliteManager.startScanning()
                                .onEach { satelliteStatus ->
                                    if (satelliteStatus is SatelliteStatus.Transferring) {
                                        val transferStatus = satelliteStatus.transferStatus
                                        buttonSequenceRecorder.onTransferStatus(transferStatus)
                                    }
                                }
                                .flowOn(Dispatchers.IO)
                                .catch {
                                    logger.e(it) { "Error during satellite scanning: ${it.message}" }
                                }
                                .collect { satelliteStatus ->
                                    val t = Clock.System.now()
                                    if (satelliteStatus !is SatelliteStatus.BluetoothFailure) {
                                        lastConnectionActivity = TimeSource.Monotonic.markNow()
                                    }
                                    when (satelliteStatus) {
                                        is SatelliteStatus.Transferring -> {
                                            logger.d { "Status ${satelliteStatus.transferStatus} $t lastRSSI = ${satelliteStatus.satellite.lastAdvertisement?.rssi} lastRxRSSI = ${satelliteStatus.satellite.state.value?.rxRSSI}" }
                                            val transferStatus = satelliteStatus.transferStatus
                                            if (transferStatus !is TransferStatus.TransferFailed && isPairedRing(satelliteStatus.satellite.id)) {
                                                applyBrokenPairingChange(satelliteStatus.satellite.id) { brokenRingPairing.onEncryptedLink() }
                                                satelliteStatus.satellite.state.value?.firmwareVersion?.let { firmwareVersion ->
                                                    pairingKeyMonitor.onEncryptedLinkConfirmed(
                                                        firmwareVersion,
                                                        satelliteStatus.satellite.lastAdvertisement?.pairingKeyHash
                                                    )
                                                    staleBondMutex.withLock { staleBondDetector.reset() }
                                                }
                                            }
                                            if (transferStatus is TransferStatus.TransferComplete) {
                                                withContext(Dispatchers.Default) {
                                                    removeDCBias(transferStatus.samples)
                                                }
                                            }
                                            try {
                                                var id: String? = null
                                                val satelliteSerial = transferStatus.satellite.state.value?.programmedSerialNumber ?: transferStatus.satellite.state.value?.serialNumber
                                                ?: transferStatus.satellite.id
                                                when (transferStatus) {
                                                    is TransferStatus.TransferStarted -> {
                                                        logger.i { "Transfer started for ${transferStatus.satellite.id}: serial ${transferStatus.satellite.state.value?.programmedSerialNumber}" }
                                                        trace.markEvent("transfer_started",
                                                            TraceEventData.TransferStarted(
                                                                satelliteSerial,
                                                                transferStatus.rollover
                                                            )
                                                        )
                                                        if (transferStatus.rollover) {
                                                            logger.i { "Rollover detected, marking previous transfers as old index iteration" }
                                                            withContext(Dispatchers.IO) {
                                                                ringTransferRepository.markTransfersAsPreviousIndexIteration()
                                                            }
                                                        }
                                                        transferRange = if (transferRange == null) {
                                                            transferStatus.willTransferRange
                                                        } else {
                                                            // Extend the range to include the new end
                                                            transferRange!!.first..transferStatus.willTransferRange.last
                                                        }
                                                        trace.markEvent("stt_early_init_start")
                                                        val transcriptionService =
                                                            get<TranscriptionService>()
                                                        launch {
                                                            if (transcriptionService.onInitialized.receive()) {
                                                                trace.markEvent("stt_early_init_success")
                                                            } else {
                                                                trace.markEvent("stt_early_init_failed")
                                                            }
                                                        }
                                                        transcriptionService.earlyInit()
                                                    }

                                                    is TransferStatus.TransferTypeDetermined -> {
                                                        trace.markEvent("transfer_type_determined",
                                                            TraceEventData.TransferTypeDetermined(
                                                                satellite = satelliteSerial,
                                                                isAudio = transferStatus.isAudio,
                                                                buttonSequence = transferStatus.buttonSequence,
                                                                collectionStartIndex = transferStatus.collectionStartIndex,
                                                                collectionIndex = transferStatus.collectionIndex,
                                                                final = transferStatus.final,
                                                                advertisementReceivedTimestamp = transferStatus.advertisementReceivedTimestamp,
                                                                lifetimeCollectionCount = transferStatus.lifetimeCollectionCount?.toInt()
                                                            )
                                                        )
                                                        logger.i { "Transfer type determined for ${transferStatus.collectionIndex}: collectionStartIndex = ${transferStatus.collectionStartIndex}, isAudio = ${transferStatus.isAudio}, sequence = ${transferStatus.buttonSequence}, final = ${transferStatus.final}" }
                                                        logger.i { "Lifetime collection count: ${transferStatus.lifetimeCollectionCount}" }
                                                        (
                                                                transferStatus.satellite.state.value?.programmedSerialNumber
                                                                    ?: transferStatus.satellite.state.value?.serialNumber
                                                        )?.let { serial ->
                                                            // Before the cloud writes, so offline transfers still feed the on-phone estimate.
                                                            val pairedId = prefs.ringPaired.value?.takeIf { isPairedRing(transferStatus.satellite.id) }
                                                            transferStatus.lifetimeCollectionCount?.let { batteryLifeStore.recordCollections(serial, it.toInt(), pairedId) }
                                                            batteryLifeStore.recordVoltage(serial, transferStatus.batteryVoltageMilliV?.toInt())
                                                            transferStatus.lifetimeCollectionCount?.let { count ->
                                                                lifetimeCollectionCount.emit(serial to count.toInt())
                                                            } ?: logger.w {
                                                                "No lifetime collection count available to update for serial $serial"
                                                            }
                                                            batteryVoltage.emit(serial to transferStatus.batteryVoltageMilliV)
                                                        } ?: logger.w {
                                                            "No serial number available in satellite state to update lifetime collection count"
                                                        }
                                                        if (transferStatus.isAudio) {
                                                            val idx =
                                                                transferStatus.collectionStartIndex
                                                                    ?: transferStatus.collectionIndex
                                                            if (lastIdx != idx) {
                                                                logger.d { "$lastIdx != $idx, creating new transfer entry" }
                                                                val transfer = withContext(Dispatchers.IO) {
                                                                    ringTransferRepository.getLastValidTransferByStartIndex(
                                                                        idx
                                                                    )
                                                                }
                                                                transfer?.let {
                                                                    // If we never received any data for this transfer, mark it as failed
                                                                    if (transfer.status == RingTransferStatus.Started) {
                                                                        trace.markEvent("past_transfer_failed",
                                                                            TraceEventData.PastTransferFailed(
                                                                                satellite = satelliteSerial,
                                                                                transferId = transfer.id
                                                                            )
                                                                        )
                                                                        withContext(Dispatchers.IO) {
                                                                            logger.i {
                                                                                "Seeing started transfer for current idx, marking past transfer " +
                                                                                        "${transfer.id} (start idx ${transfer.transferInfo?.collectionStartIndex}) as failed"
                                                                            }
                                                                            ringTransferRepository.updateTransferStatus(
                                                                                transfer.id,
                                                                                RingTransferStatus.Failed
                                                                            )
                                                                        }
                                                                    }
                                                                }

                                                                // Advancing to a new start index means any lower index still in
                                                                // Started never had its audio delivered (the ring moved on). Fail
                                                                // them so they reach a terminal state (MOB-8727).
                                                                val orphaned = withContext(Dispatchers.IO) {
                                                                    ringTransferRepository.failOrphanedStartedTransfersBelow(idx)
                                                                }
                                                                orphaned.forEach { orphan ->
                                                                    trace.markEvent("past_transfer_failed",
                                                                        TraceEventData.PastTransferFailed(
                                                                            satellite = satelliteSerial,
                                                                            transferId = orphan.id
                                                                        )
                                                                    )
                                                                    logger.i {
                                                                        "Advanced to index $idx, marking orphaned transfer ${orphan.id} " +
                                                                                "(start idx ${orphan.transferInfo?.collectionStartIndex}) as failed"
                                                                    }
                                                                }

                                                                lastIdx = idx
                                                                val id = withContext(Dispatchers.IO) {
                                                                    ringTransferRepository.createRingTransfer(
                                                                        advertisementReceived = transferStatus.advertisementReceivedTimestamp,
                                                                        startIndex = idx,
                                                                        endIndex = if (transferStatus.final) idx else null,
                                                                    )
                                                                }
                                                                logger.d {
                                                                    "Created new ring transfer with id $id for start index $idx"
                                                                }
                                                            }
                                                        }
                                                    }

                                                    is TransferStatus.CollectionsEvicted -> {
                                                        val evicted = transferStatus.evictedRange
                                                        logger.w { "Ring storage was full, collections $evicted were lost before transfer" }
                                                        trace.markEvent("collections_evicted",
                                                            TraceEventData.CollectionsEvicted(
                                                                satellite = satelliteSerial,
                                                                firstIndex = evicted.first,
                                                                lastIndex = evicted.last,
                                                            )
                                                        )
                                                        _ringEvents.emit(
                                                            RingEvent.CollectionsEvicted(
                                                                ringId = transferStatus.satellite.id,
                                                                count = evicted.count(),
                                                            )
                                                        )
                                                    }

                                                    is TransferStatus.TransferFailed -> {
                                                        // A range can drop many indices, each emitting TransferFailed.
                                                        // transferRange is non-null only for the first drop in the range
                                                        // (we clear it below), so log a single failed event per range.
                                                        val rangeStart = transferRange?.first
                                                        transferRange = null
                                                        trace.markEvent("transfer_dropped_recoverable",
                                                            TraceEventData.TransferDroppedRecoverable(
                                                                satellite = satelliteSerial,
                                                                collectionIndex = transferStatus.collectionIndex,
                                                            )
                                                        )
                                                        val loggedException = transferStatus.exception?.takeIf {
                                                            it.message?.contains("Connection failure", ignoreCase = true) != true
                                                        }
                                                        logger.e(loggedException) { "Transfer dropped: ${transferStatus.collectionIndex} ${transferStatus.exception?.message ?: ""}" }
                                                        if (rangeStart != null) {
                                                            logTransferFailedEvent(
                                                                serialNumber = satelliteSerial,
                                                                rssi = transferStatus.satellite.lastAdvertisement?.rssi?.roundToInt(),
                                                                transferStartIndex = rangeStart,
                                                                reason = transferStatus.exception?.message,
                                                                recoverable = true,
                                                            )
                                                        }
                                                    }

                                                    is TransferStatus.IrrecoverableDataDetected -> {
                                                        transferRange = null
                                                        logger.e(transferStatus.exception) {
                                                            buildString {
                                                                val e = transferStatus.exception
                                                                append("Irrecoverable data detected for ${transferStatus.satellite.id}: ${transferStatus.exception?.message}")
                                                                if (e is DataDecodeException) {
                                                                    e.data?.let {
                                                                        val filename = saveBadCollectionData(it)
                                                                        append(" (invalid data size = ${e.data?.size} bytes, will save to $filename)")
                                                                    } ?: append(" (no data available to persist)")
                                                                }
                                                            }
                                                        }
                                                        val tid = withContext(Dispatchers.IO) {
                                                            val transfer = ringTransferRepository.getLastValidTransferByStartIndex(
                                                                transferStatus.collection?.startIndex
                                                                    ?: -1
                                                            )
                                                            transfer?.let {
                                                                ringTransferRepository.updateTransferStatus(
                                                                    transfer.id,
                                                                    RingTransferStatus.Failed
                                                                )
                                                            } ?: logger.w {
                                                                "No pending transfer found for irrecoverable transfer w/ start index ${transferStatus.collection?.startIndex}."
                                                            }
                                                            transfer?.id
                                                        }
                                                        trace.markEvent("transfer_dropped_unrecoverable",
                                                            TraceEventData.TransferDroppedUnrecoverable(
                                                                satellite = satelliteSerial,
                                                                transferId = tid,
                                                                indices = transferStatus.collection?.indices?.toList()
                                                            )
                                                        )
                                                        _ringEvents.emit(
                                                            RingEvent.Transfer.Failure(
                                                                ringId = transferStatus.satellite.id,
                                                                transferId = tid,
                                                                collectionIndex = transferStatus.collection?.startIndex
                                                            )
                                                        )
                                                        logTransferFailedEvent(
                                                            serialNumber = satelliteSerial,
                                                            rssi = transferStatus.satellite.lastAdvertisement?.rssi?.roundToInt(),
                                                            transferStartIndex = transferStatus.collection?.startIndex,
                                                            reason = transferStatus.exception?.message,
                                                            recoverable = false,
                                                        )
                                                        sendBugReportPrompt(
                                                            context = Json.encodeToString(
                                                                mapOf(
                                                                    "comment" to "Irrecoverable data",
                                                                    "exceptionType" to transferStatus.exception?.let {
                                                                        it::class.simpleName
                                                                    },
                                                                    "exceptionMessage" to transferStatus.exception?.message,
                                                                    "serialNumber" to satelliteSerial,
                                                                    "rssi" to transferStatus.satellite.lastAdvertisement?.rssi?.roundToInt()?.toString()
                                                                )
                                                            ),
                                                            reportText = "App reported transfer failed"
                                                        )
                                                    }

                                                    is TransferStatus.TransferInProgress -> {
                                                        val range = transferRange
                                                        if (range != null) {
                                                            val progress =
                                                                (transferStatus.currentCollectionIndex - range.first).toFloat() /
                                                                        (range.last - range.first + 1).toFloat()
                                                            logger.d {
                                                                "Transfer in progress for ${transferStatus.satellite.id}, index ${transferStatus.currentCollectionIndex - range.first} / ${range.last - range.first + 1}, progress: $progress"
                                                            }
                                                            trace.markEvent("transfer_progress",
                                                                TraceEventData.TransferProgress(
                                                                    transferId = withContext(Dispatchers.IO) {
                                                                        ringTransferRepository.getLastValidTransferByStartIndex(
                                                                            transferStatus.collectionStartIndex
                                                                        )?.id ?: -1L
                                                                    },
                                                                    startIndex = range.first,
                                                                    endIndex = range.last,
                                                                    reportedProgress = progress
                                                                )
                                                            )
                                                            _ringEvents.emit(
                                                                RingEvent.Transfer.InProgress(
                                                                    ringId = transferStatus.satellite.id,
                                                                    transferId = withContext(Dispatchers.IO) {
                                                                        ringTransferRepository.getLastValidTransferByStartIndex(
                                                                            transferStatus.collectionStartIndex
                                                                        )?.id
                                                                    },
                                                                    progress = progress
                                                                )
                                                            )
                                                        }
                                                    }

                                                    is TransferStatus.TransferComplete -> {
                                                        _lastSyncedAt.value = Clock.System.now()
                                                        val range = transferRange
                                                        trace.markEvent("transfer_completed",
                                                            TraceEventData.TransferCompleted(
                                                                transferId = withContext(Dispatchers.IO) {
                                                                    ringTransferRepository.getLastValidTransferByStartIndex(
                                                                        transferStatus.collectionStartCount.toInt()
                                                                    )?.id ?: -1L
                                                                },
                                                                audioDurationSeconds = transferStatus.samples.size / transferStatus.sampleRate.toFloat(),
                                                                buttonReleaseTimestamp = transferStatus.buttonReleaseTimestamp,
                                                                transferCompleteTimestamp = transferStatus.transferCompleteTimestamp,
                                                            )
                                                        )
                                                        if (range != null) {
                                                            val progress =
                                                                (transferStatus.collectionIndex - range.first + 1).toFloat() /
                                                                        (range.last - range.first + 1).toFloat()
                                                            _ringEvents.emit(
                                                                RingEvent.Transfer.InProgress(
                                                                    ringId = transferStatus.satellite.id,
                                                                    transferId = withContext(Dispatchers.IO) {
                                                                        ringTransferRepository.getLastValidTransferByStartIndex(
                                                                            transferStatus.collectionStartCount.toInt()
                                                                        )?.id
                                                                    },
                                                                    progress = progress
                                                                )
                                                            )
                                                        }
                                                        if (transferStatus.collectionIndex == transferRange?.last) {
                                                            logger.d { "Transfer complete index matches expected end index ${transferRange?.last}" }
                                                            transferRange = null
                                                        }
                                                        val audioDuration =
                                                            transferStatus.samples.size / transferStatus.sampleRate.toDouble()
                                                        val ringRxIndex =
                                                            transferStatus.collectionStartCount.toInt()
                                                                .takeIf { v -> v >= 0 }
                                                                ?: transferStatus.collectionIndex
                                                        val buttonReleaseTimestamp =
                                                            transferStatus.buttonReleaseTimestamp
                                                        val transferCompleteTimestamp =
                                                            transferStatus.transferCompleteTimestamp
                                                        logger.i {
                                                            "Transfer complete for ${transferStatus.satellite.id}, " +
                                                                    "button release: $buttonReleaseTimestamp, " +
                                                                    "transfer complete: $transferCompleteTimestamp, " +
                                                                    "audio duration: $audioDuration seconds"
                                                        }
                                                        withContext(Dispatchers.IO) {
                                                            coreAnalytics.updateRingTransferDurationMetric(
                                                                audioDuration.seconds
                                                            )
                                                        }
                                                        val transfer = withContext(Dispatchers.IO) {
                                                            ringTransferRepository.getLastValidTransferByStartIndex(ringRxIndex)
                                                                ?: run {
                                                                    // Best-effort flush of a buffer left over from before a re-pair or
                                                                    // rollover; its transfer row is no longer in the current iteration.
                                                                    val stale = ringTransferRepository.failStartedTransfersAtStartIndex(ringRxIndex)
                                                                    logger.w {
                                                                        "No pending transfer found for completed transfer w/ start index $ringRxIndex, " +
                                                                                "saving $audioDuration seconds as a partial recording" +
                                                                                " (marked stale transfers ${stale.map { it.id }} as failed)"
                                                                    }
                                                                    val newId = ringTransferRepository.createRingTransfer(
                                                                        advertisementReceived = stale.lastOrNull()?.transferInfo?.advertisementReceived
                                                                            ?.let { Instant.fromEpochMilliseconds(it) }
                                                                            ?: transferCompleteTimestamp,
                                                                        startIndex = ringRxIndex,
                                                                    )
                                                                    ringTransferRepository.getRingTransferById(newId)!!
                                                                }
                                                        }
                                                        val latency = buttonReleaseTimestamp
                                                            ?.let {
                                                                val pressT = it - audioDuration.seconds
                                                                transfer.transferInfo?.advertisementReceived?.let { advT ->
                                                                    (advT - pressT.toEpochMilliseconds())
                                                                }
                                                            }
                                                        logTransferEvent(
                                                            latency,
                                                            transferStatus.satellite.lastAdvertisement?.rssi?.roundToInt(),
                                                            transferStatus.satellite.state.value?.programmedSerialNumber ?: transferStatus.satellite.state.value?.serialNumber,
                                                            audioDuration.seconds,
                                                            transferStatus.collectionStartCount.toInt(),
                                                            transferStatus.collectionIndex
                                                        )
                                                        val transferInfo = transfer.transferInfo!!.copy(
                                                            collectionEndIndex = transferStatus.collectionIndex,
                                                            buttonPressed = buttonReleaseTimestamp?.let { it - audioDuration.seconds }?.toEpochMilliseconds(),
                                                            buttonReleased = buttonReleaseTimestamp?.toEpochMilliseconds(),
                                                            transferCompleted = transferCompleteTimestamp.toEpochMilliseconds(),
                                                            buttonReleaseAdvertisementLatencyMs = buttonReleaseTimestamp
                                                                ?.let { brt ->
                                                                    transfer.transferInfo!!.advertisementReceived?.let { ar ->
                                                                        ar - brt.toEpochMilliseconds()
                                                                    }
                                                                },
                                                        )
                                                        if (audioDuration >= 1.0) {
                                                            withContext(Dispatchers.IO) {
                                                                ringTransferRepository.updateTransferInfo(
                                                                    transfer.id,
                                                                    transferInfo
                                                                )
                                                                ringTransferRepository.updateTransferStatus(
                                                                    transfer.id,
                                                                    RingTransferStatus.Saving
                                                                )
                                                            }
                                                            logger.d { "Saving transfer..." }
                                                            id = "ring_${transferStatus.satellite.id}-${transferStatus.collectionIndex}-${Uuid.random()}"
                                                            launch {
                                                                saveSemaphore.withPermit {
                                                                    try {
                                                                        trace.markEvent(
                                                                            "saving_recording_start",
                                                                            TraceEventData.SavingRecordingStart(transfer.id)
                                                                        )
                                                                        val samplesResampled = withContext(Dispatchers.Default) {
                                                                            val t = TimeSource.Monotonic.markNow()
                                                                            val samples = resample(
                                                                                transferStatus.samples,
                                                                                transferStatus.sampleRate.toInt()
                                                                            )
                                                                            val dur = t.elapsedNow()
                                                                            logger.d { "Resampling took ${dur.inWholeMilliseconds} ms" }
                                                                            samples
                                                                        }
                                                                        val nwSampleRate = TARGET_SAMPLE_RATE
                                                                        listOf(
                                                                            async(Dispatchers.IO) {
                                                                                val t = TimeSource.Monotonic.measureTime {
                                                                                    recordingStorage.openRecordingSink(
                                                                                        id,
                                                                                        nwSampleRate,
                                                                                        "audio/raw"
                                                                                    ).use { sink ->
                                                                                        sink.write(samplesResampled.toByteArrayLe())
                                                                                    }
                                                                                }
                                                                                logger.d { "Saved recording in ${t.inWholeMilliseconds} ms" }
                                                                            },
                                                                            async(Dispatchers.IO) {
                                                                                val t = TimeSource.Monotonic.measureTime {
                                                                                    recordingStorage.openOriginalRecordingSink(
                                                                                        id,
                                                                                        nwSampleRate,
                                                                                        "audio/raw"
                                                                                    ).use { sink ->
                                                                                        sink.write(samplesResampled.toByteArrayLe())
                                                                                    }
                                                                                }
                                                                                logger.d { "Saved original recording in ${t.inWholeMilliseconds} ms" }
                                                                            }
                                                                        ).awaitAll()
                                                                        trace.markEvent(
                                                                            "saving_recording_end",
                                                                            TraceEventData.SavingRecordingEnd(transfer.id)
                                                                        )

                                                                        withContext(Dispatchers.IO) {
                                                                            ringTransferRepository.markTransferCompleteAndSetFileId(
                                                                                transfer.id,
                                                                                id
                                                                            )
                                                                            recordingProcessingQueue.queueAudioProcessing(
                                                                                transfer.id,
                                                                                transferStatus.buttonSequence,
                                                                            )
                                                                        }
                                                                    } catch (e: CancellationException) {
                                                                        throw e
                                                                    } catch (e: Exception) {
                                                                        logger.e(e) { "Error saving/queueing transfer ${transfer.id}: ${e.message}" }
                                                                        // Saving is excluded from the orphan sweep, so give a failed
                                                                        // save an explicit terminal state instead of stranding it.
                                                                        withContext(NonCancellable + Dispatchers.IO) {
                                                                            ringTransferRepository.updateTransferStatus(
                                                                                transfer.id,
                                                                                RingTransferStatus.Failed
                                                                            )
                                                                        }
                                                                        sendBugReportPrompt(
                                                                            context = Json.encodeToString(
                                                                                mapOf(
                                                                                    "comment" to "Saving/queueing failed",
                                                                                    "exceptionType" to e::class.simpleName,
                                                                                    "exceptionMessage" to e.message,
                                                                                    "serialNumber" to satelliteSerial,
                                                                                )
                                                                            ),
                                                                            reportText = "App reported error queueing transfer"
                                                                        )
                                                                    }
                                                                }
                                                            }
                                                        } else {
                                                            logger.i { "Discarding transfer due to short duration: $audioDuration seconds" }
                                                            trace.markEvent("transfer_discarded")
                                                            withContext(Dispatchers.IO) {
                                                                ringTransferRepository.updateTransferStatus(transfer.id, RingTransferStatus.Discarded)
                                                            }
                                                        }
                                                    }
                                                }
                                            } catch (e: Exception) {
                                                if (e is CancellationException) throw e
                                                logger.e(e) { "Error during transfer: ${e.message}" }
                                                sendBugReportPrompt(
                                                    context = Json.encodeToString(
                                                        mapOf(
                                                            "comment" to "Uncaught error during transfer",
                                                            "exceptionType" to e::class.simpleName,
                                                            "exceptionMessage" to e.message,
                                                        )
                                                    ),
                                                    reportText = "App reported error during transfer"
                                                )
                                            }
                                        }

                                        is SatelliteStatus.FirmwareUpdating -> {
                                            val isFailsafe = satelliteStatus.satellite.state.value?.isInFailsafeMode ?: false
                                            when (satelliteStatus) {
                                                is SatelliteStatus.FirmwareUpdating.Started -> {
                                                    logger.i {
                                                        "Satellite ${satelliteStatus.satellite.id} started firmware update to version ${satelliteStatus.newVersion} isFailsafe = $isFailsafe"
                                                    }
                                                    deviceManager.markFirmwareUpdatingState(satelliteStatus.satellite, isUpdating = true)
                                                    if (isPairedRing(satelliteStatus.satellite.id)) {
                                                        pairingKeyMonitor.onFirmwareUpdated(satelliteStatus.newVersion)
                                                    }
                                                    if (isFailsafe && transferRange != null) {
                                                        logger.e {
                                                            "Satellite is in failsafe mode but we have an active transfer range, transfer might be interrupted. Marking current transfer as failed and clearing transfer range."
                                                        }
                                                        withContext(Dispatchers.IO) {
                                                            val pending = ringTransferRepository.getPendingTransfersByRange(transferRange!!)
                                                            pending.forEach { transfer ->
                                                                ringTransferRepository.updateTransferStatus(transfer.id, RingTransferStatus.Failed)
                                                            }
                                                            if (pending.isNotEmpty()) {
                                                                logger.w {
                                                                    "Marked ${pending.size} transfers as failed due to satellite entering failsafe mode during active transfer. Transfer range was ${transferRange!!.first} to ${transferRange!!.last}"
                                                                }
                                                                sendBugReportPrompt(
                                                                    context = Json.encodeToString(
                                                                        mapOf(
                                                                            "comment" to "Failsafe entered during active transfer - ${pending.size} dropped",
                                                                            "serialNumber" to (satelliteStatus.satellite.state.value?.programmedSerialNumber ?: satelliteStatus.satellite.state.value?.serialNumber),
                                                                        )
                                                                    ),
                                                                    reportText = "Device entered failsafe during transfer"
                                                                )
                                                            }
                                                        }
                                                        transferRange = null
                                                    }
                                                    _ringEvents.emit(
                                                        RingEvent.FirmwareUpdate.Started(
                                                            ringId = satelliteStatus.satellite.id,
                                                            newVersion = satelliteStatus.newVersion,
                                                            isFailsafe = isFailsafe
                                                        )
                                                    )
                                                }

                                                is SatelliteStatus.FirmwareUpdating.Success -> {
                                                    logger.i {
                                                        "Satellite ${satelliteStatus.satellite.id} firmware update to version ${satelliteStatus.newVersion} succeeded"
                                                    }
                                                    deviceManager.markFirmwareUpdatingState(satelliteStatus.satellite, isUpdating = false)
                                                    if (isPairedRing(satelliteStatus.satellite.id)) {
                                                        pairingKeyMonitor.onFirmwareUpdated(satelliteStatus.newVersion)
                                                    }
                                                    _ringEvents.emit(
                                                        RingEvent.FirmwareUpdate.Success(
                                                            ringId = satelliteStatus.satellite.id,
                                                            newVersion = satelliteStatus.newVersion,
                                                            isFailsafe = isFailsafe
                                                        )
                                                    )
                                                }

                                                is SatelliteStatus.FirmwareUpdating.Failed -> {
                                                    logger.e {
                                                        "Satellite ${satelliteStatus.satellite.id} firmware update to version ${satelliteStatus.newVersion} failed"
                                                    }
                                                    deviceManager.markFirmwareUpdatingState(satelliteStatus.satellite, isUpdating = false)
                                                    if (isPairedRing(satelliteStatus.satellite.id)) {
                                                        pairingKeyMonitor.onFirmwareUpdated(satelliteStatus.newVersion)
                                                    }
                                                    _ringEvents.emit(
                                                        RingEvent.FirmwareUpdate.Failed(
                                                            ringId = satelliteStatus.satellite.id,
                                                            newVersion = satelliteStatus.newVersion,
                                                            isFailsafe = isFailsafe,
                                                        )
                                                    )
                                                }

                                                is SatelliteStatus.FirmwareUpdating.NotStarted -> {
                                                    logger.i {
                                                        "Satellite ${satelliteStatus.satellite.id} firmware update to version ${satelliteStatus.newVersion} did not start, will retry"
                                                    }
                                                    deviceManager.markFirmwareUpdatingState(satelliteStatus.satellite, isUpdating = false)
                                                    _ringEvents.emit(
                                                        RingEvent.FirmwareUpdate.NotStarted(
                                                            ringId = satelliteStatus.satellite.id,
                                                            newVersion = satelliteStatus.newVersion,
                                                            isFailsafe = isFailsafe,
                                                        )
                                                    )
                                                }
                                            }
                                        }

                                        is SatelliteStatus.ProgrammingUserId -> {
                                            logger.i {
                                                "Satellite ${satelliteStatus.satellite.id} programming user ID"
                                            }
                                        }

                                        is SatelliteStatus.BluetoothFailure -> {
                                            logger.e {
                                                "Satellite ${satelliteStatus.satellite.id} Bluetooth failure: ${satelliteStatus.reason}"
                                            }
                                            // iOS reports this for pairing errors that turn out not to be; there the detector below decides.
                                            if (!get<Platform>().isIOS && satelliteStatus.reason == BluetoothFailureReason.PeerRemovedPairingInformation) {
                                                _ringEvents.emit(
                                                    RingEvent.BluetoothPeerPairingIssue(
                                                        ringId = satelliteStatus.satellite.id,
                                                    )
                                                )
                                            }
                                            if (get<Platform>().isIOS && isPairedRing(satelliteStatus.satellite.id)) {
                                                applyBrokenPairingChange(satelliteStatus.satellite.id) {
                                                    when (satelliteStatus.reason) {
                                                        BluetoothFailureReason.PeerRemovedPairingInformation ->
                                                            brokenRingPairing.onPeerRemovedPairingInformation()
                                                        BluetoothFailureReason.LinkSetupFailed,
                                                        BluetoothFailureReason.AuthenticationFailure ->
                                                            brokenRingPairing.onLinkSetupFailed()
                                                        BluetoothFailureReason.Unknown -> null
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    //logger.d { "Handled satellite status ${satelliteStatus::class.simpleName} in $dur" }
                                }
                            delay(SCAN_INTERVAL)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            logger.e(e) { "Error in Ring sync collector: ${e.message}" }
                            delay(SCAN_ERROR_BACKOFF)
                        }
                    }
                } else {
                    logger.d { "No paired or failsafe ring, sync loop disabled" }
                }
            }
        }
    }

    suspend fun sendBugReportPrompt(
        context: String,
        reportText: String,
    ) {
        indexNotificationManager.sendBugReportPrompt(
            getString(Res.string.ring_sync_bug_prompt_title),
            getString(Res.string.ring_sync_bug_prompt_body),
            context = context,
            reportText = reportText
        )
    }

    fun stop() {
        syncJob?.cancel()
    }

    /** Whether a connection (transfer, firmware update or programming) started, progressed or ended recently. */
    fun hadRecentConnection(): Boolean =
        lastConnectionActivity?.let { it.elapsedNow() < RECENT_CONNECTION_WINDOW } == true

    suspend fun lastRingSummary(): String? = lastRing.value?.let {
        val state = it.state.value
        buildString {
            appendLine()
            appendLine("Ring Summary")
            appendLine("ID: ${it.id}")
            appendLine("MAC: ${state?.serialNumber}")
            appendLine("Serial: ${state?.programmedSerialNumber}")
            appendLine("Name: ${it.name}")
            appendLine("Last Seen: ${it.lastAdvertisement?.timestamp}")
            appendLine("Last RSSI: ${it.lastAdvertisement?.rssi} (measured ${it.lastAdvertisement?.rssiTimestamp})")
            appendLine("Last RX RSSI: ${state?.rxRSSI} (measured ${state?.rxRSSITimestamp})")
            appendLine("Battery Voltage: ${batteryVoltage.replayCache.firstOrNull()?.second ?: "<unknown>"} mV")
            appendLine("isInCollectionState: ${state?.isInCollectionState}")
            appendLine("isNearby: ${state?.isNearby}")
            appendLine("isInFailsafeMode: ${state?.isInFailsafeMode}")
            appendLine("firmwareVersion: ${state?.firmwareVersion}")
            appendLine("truncatedCollectionCount: ${state?.truncatedCollectionCount}")
            appendLine("pairingKeyHash: ${it.lastAdvertisement?.pairingKeyHash?.toPairingKeyHex()}")
            appendLine("expectedPairingKeyHash: ${prefs.ringPairingKeyHash.value?.toPairingKeyHex()}")
        }
    }
}
