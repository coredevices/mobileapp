package coredevices.ring.service

import co.touchlab.kermit.Logger
import coredevices.analytics.CoreAnalytics
import coredevices.haversine.KMPHaversineDebugDelegate
import coredevices.haversine.KMPHaversineDebugInfo
import coredevices.haversine.KMPHaversineSatellite
import coredevices.haversine.KMPRSSIMeasurement
import coredevices.ring.bugreport.IndexRebootLogStore
import coredevices.ring.bugreport.RingRssiStatistics
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.auth.auth
import dev.gitlive.firebase.firestore.Timestamp
import dev.gitlive.firebase.firestore.firestore
import dev.gitlive.firebase.firestore.fromMilliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.time.TimeMark
import kotlin.time.TimeSource

class FirestoreRingDebugDelegate(
    private val analytics: CoreAnalytics,
    private val rebootLogStore: IndexRebootLogStore,
    private val rssiStatistics: RingRssiStatistics,
): KMPHaversineDebugDelegate {
    companion object {
        private val logger = Logger.withTag("FirestoreRingDebugDelegate")
        private val RX_RSSI_INTERVAL = 1.minutes
    }
    private val pendingUploads = mutableListOf<KMPHaversineDebugInfo>()
    private var waitForAuthJob: Job? = null
    private var lastRxRssiReadTime: Instant? = null

    private fun waitForAuth() {
        if (Firebase.auth.currentUser != null) return
        if (waitForAuthJob != null && waitForAuthJob?.isActive == true) return
        waitForAuthJob = GlobalScope.launch(Dispatchers.IO) {
            val authFlow = Firebase.auth.authStateChanged.filterNotNull().first()
            logger.i { "Authenticated user detected, uploading pending debug info (${pendingUploads.size} items)." }
            val uploads = pendingUploads.toList()
            pendingUploads.clear()
            uploads.forEach { info ->
                upload(info)
            }
        }
    }

    override fun handleHaversineDebugInfo(info: KMPHaversineDebugInfo) {
        GlobalScope.launch(Dispatchers.IO) {
            rebootLogStore.record(info.timestamp, info.dump.rebootReasons)
        }
        upload(info)
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun upload(info: KMPHaversineDebugInfo) {
        if (Firebase.auth.currentUser == null) {
            logger.w { "No authenticated user, adding to pending uploads." }
            pendingUploads.add(info)
            waitForAuth()
            return
        }
        val userId = Firebase.auth.currentUser?.uid ?: return
        val debugCollection = Firebase.firestore.collection("index_dumps")
            .document(userId)
            .collection("index_01")
        GlobalScope.launch(Dispatchers.IO) {
            try {
                val doc = info.toJson()
                val docRef = debugCollection.add(doc)
                logger.i { "Uploaded Haversine debug info to Firestore: ${docRef.id}" }
            } catch (e: Exception) {
                logger.e(e) { "Failed to upload Haversine debug info to Firestore." }
            }
        }
    }

    override fun shouldReadRxRSSI(satellite: KMPHaversineSatellite): Boolean {
        val now = Clock.System.now()
        val elapsed = lastRxRssiReadTime?.let { now - it }
        if (elapsed == null || elapsed >= RX_RSSI_INTERVAL) {
            lastRxRssiReadTime = now
            return true
        } else {
            return false
        }
    }

    override fun handleRxRSSI(measurement: KMPRSSIMeasurement, satellite: KMPHaversineSatellite) {
        val rssi = measurement.rxRSSI
        val linkRssi = measurement.phoneRSSI
        val advertisement = satellite.lastAdvertisement
        val txRssi = advertisement?.rssi
        val txAge = advertisement?.rssiTimestamp?.let { Clock.System.now() - it }
        val asymmetry = linkRssi?.let { it - rssi }
        logger.i {
            buildString {
                append("Received Rx RSSI: $rssi for satellite ${satellite.name} (${satellite.id}) ")
                linkRssi?.let {
                    append("tx link = $linkRssi, ")
                }
                txRssi?.let {
                    append("tx advert = $txRssi, ")
                }
                txAge?.let {
                    append("adv age = ${txAge}, ")
                }
                append("asymmetry = $asymmetry")
            }
        }
        val state = satellite.state.value
        val serial = state?.programmedSerialNumber ?: state?.serialNumber ?: satellite.id
        if (linkRssi != null) {
            GlobalScope.launch(Dispatchers.IO) {
                try {
                    rssiStatistics.record(ringSerial = serial, ringRxRssi = rssi, phoneRssi = txRssi, phoneLinkRssi = linkRssi)
                } catch (e: Exception) {
                    logger.w(e) { "Failed to persist Rx RSSI reading" }
                }
            }
        }
        analytics.logEvent(
            "ring.rssi_measurement",
            mapOf(
                "ring_serial" to (state?.programmedSerialNumber ?: state?.serialNumber ?: "<none>"),
                "ring_mac" to (state?.serialNumber ?: "<none>"),
                "ring_rssi" to rssi,
                "phone_rssi" to (linkRssi ?: "<none>"),
                "rssi_diff" to (asymmetry ?: "<none>")
            )
        )
    }

    private fun KMPHaversineDebugInfo.toJson(): FirestoreHaversineDebugInfo = FirestoreHaversineDebugInfo(
        timestamp = Timestamp.fromMilliseconds(timestamp.toEpochMilliseconds().toDouble()),
        satelliteId = satelliteId,
        satelliteName = satelliteName,
        satelliteVersion = satelliteVersion,
        satelliteSerial = satelliteSerial,
        satelliteProgrammedSerial = satelliteProgrammedSerial,
        dump = FirestoreHaversineDebugDump(
            coreDump = dump.coreDump?.let { Base64.encode(it) },
            rebootReasons = dump.rebootReasons.map { reason ->
                FirestoreHaversineDebugRebootReason(
                    code = reason.code,
                    context = reason.context,
                    description = reason.description
                )
            }
        )
    )
}

@Serializable
private data class FirestoreHaversineDebugInfo(
    val timestamp: Timestamp,
    val satelliteId: String,
    val satelliteName: String,
    val satelliteVersion: String,
    val satelliteSerial: String,
    val satelliteProgrammedSerial: String? = null,
    val dump: FirestoreHaversineDebugDump
)

@Serializable
private data class FirestoreHaversineDebugDump(
    val coreDump: String?,
    val rebootReasons: List<FirestoreHaversineDebugRebootReason>
)

@Serializable
private data class FirestoreHaversineDebugRebootReason(
    val code: UInt,
    val context: UInt,
    val description: String?
)