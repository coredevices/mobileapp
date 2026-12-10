package coredevices.ring.external.indexwebhook

import com.russhwolf.settings.MapSettings
import coredevices.indexai.data.entity.LocalRecording
import coredevices.indexai.database.dao.LocalRecordingDao
import coredevices.ring.data.entity.room.CachedRecordingMetadata
import coredevices.ring.data.entity.room.IndexWebhookDeliveryEntity
import coredevices.ring.database.room.dao.IndexWebhookDeliveryDao
import coredevices.ring.database.room.repository.IndexWebhookDeliveryRepository
import coredevices.ring.service.RecordingBackgroundScope
import coredevices.ring.service.button.RingGesture
import coredevices.ring.storage.RecordingStorage
import coredevices.ring.storage.StagedRecordingUpload
import coredevices.util.Platform
import coredevices.util.queue.RecoverableTaskException
import coredevices.util.queue.TaskStatus
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class IndexWebhookDeliveryQueueTest {

    private val created = Instant.fromEpochMilliseconds(1_700_000_000_000)

    private fun delivery(fileId: String? = null, transcription: String? = "hello") = IndexWebhookDeliveryEntity(
        id = 1,
        created = created,
        deliveryId = fileId ?: "text-7",
        gesture = RingGesture.Hold,
        recordingId = 7,
        fileId = fileId,
        transcription = transcription,
    )

    private val runRepository = IndexWebhookRunRepository(MapSettings())

    private fun TestScope.queue(api: FakeWebhookApi) = testDeliveryQueue(backgroundScope, api, runRepository)

    @Test
    fun sendsTheQueuedPayload() = runTest {
        val api = FakeWebhookApi(result(ok = true))
        queue(api).processTask(delivery())

        val call = api.calls.single()
        assertEquals("text-7", call.recordingId)
        assertEquals("hello", call.transcription)
        assertNull(call.samples)
        assertEquals(RingGesture.Hold, call.gesture)
        // The recording is gone, so its capture time falls back to when the delivery was queued.
        assertEquals(created, call.recordedAt)
    }

    @Test
    fun readsAudioFromTheRecordingWhenSending() = runTest {
        val api = FakeWebhookApi(result(ok = true))
        queue(api).processTask(delivery(fileId = "rec-1", transcription = null))

        assertEquals(listOf<Short>(1, -2), api.calls.single().samples?.toList())
    }

    @Test
    fun retryableFailureIsRecoverable() = runTest {
        val api = FakeWebhookApi(result(ok = false, retryable = true))
        assertFailsWith<RecoverableTaskException> { queue(api).processTask(delivery()) }
    }

    @Test
    fun permanentFailureIsNotRecoverable() = runTest {
        val api = FakeWebhookApi(result(ok = false, retryable = false))
        assertFailsWith<IllegalStateException> { queue(api).processTask(delivery()) }
    }

    @Test
    fun runOffersRetryOnlyOnceTheDeliveryFailedForGood() = runTest {
        val retryable = FakeWebhookApi(result(ok = false, retryable = true))
        assertFailsWith<RecoverableTaskException> { queue(retryable).processTask(delivery()) }
        assertNull(runRepository.runs(RingGesture.Hold).first().single().retryDeliveryId)

        val lastAttempt = delivery().copy(attempts = IndexWebhookDeliveryQueue.MAX_ATTEMPTS - 1)
        assertFailsWith<IllegalStateException> { queue(retryable).processTask(lastAttempt) }
        assertEquals("text-7", runRepository.runs(RingGesture.Hold).first().first().retryDeliveryId)

        val permanent = FakeWebhookApi(result(ok = false, retryable = false))
        assertFailsWith<IllegalStateException> { queue(permanent).processTask(delivery(fileId = "rec-2")) }
        assertEquals("rec-2", runRepository.runs(RingGesture.Hold).first().first().retryDeliveryId)
    }

    @Test
    fun disabledWebhookIsDone() = runTest {
        val api = FakeWebhookApi(result = null)
        queue(api).processTask(delivery())
        assertEquals(1, api.calls.size)
    }

    @Test
    fun reportsEachAttemptsOutcome() = runTest {
        val failure = result(ok = false, retryable = true)
        val queue = queue(FakeWebhookApi(failure))
        val outcome = async(start = CoroutineStart.UNDISPATCHED) { queue.outcomes.first() }
        assertFailsWith<RecoverableTaskException> { queue.processTask(delivery()) }
        assertEquals(IndexWebhookDeliveryOutcome("text-7", failure, willRetry = true), outcome.await())

        val lastAttempt = delivery().copy(attempts = IndexWebhookDeliveryQueue.MAX_ATTEMPTS - 1)
        val finalOutcome = async(start = CoroutineStart.UNDISPATCHED) { queue.outcomes.first() }
        assertFailsWith<IllegalStateException> { queue.processTask(lastAttempt) }
        assertEquals(false, finalOutcome.await().willRetry)

        val off = queue(FakeWebhookApi(result = null))
        val offOutcome = async(start = CoroutineStart.UNDISPATCHED) { off.outcomes.first() }
        off.processTask(delivery())
        assertEquals(IndexWebhookDeliveryOutcome("text-7", result = null, willRetry = false), offOutcome.await())
    }

    @Test
    fun clickEventSendsAsAButtonEventWithItsPressTime() = runTest {
        val api = FakeWebhookApi(result(ok = true))
        val click = delivery().copy(deliveryId = "click-1", gesture = RingGesture.TripleClick, transcription = null)
        queue(api).processTask(click)

        assertEquals(listOf(FakeWebhookApi.ButtonCall(RingGesture.TripleClick, created, "click-1")), api.buttonCalls)
        assertTrue(api.calls.isEmpty())
    }

    @Test
    fun failedClickEventIsRetried() = runTest {
        val api = FakeWebhookApi(result(ok = false, retryable = true))
        val click = delivery().copy(deliveryId = "click-1", gesture = RingGesture.Click, transcription = null)
        assertFailsWith<RecoverableTaskException> { queue(api).processTask(click) }
        assertFalse(runRepository.runs(RingGesture.Click).first().single().ok)
    }

    @Test
    fun onlyTransientStatusesAreRetryable() {
        listOf(408, 429, 500, 502, 503, 504).forEach {
            assertTrue(HttpStatusCode.fromValue(it).isRetryableWebhookStatus(), "$it")
        }
        listOf(400, 401, 403, 404, 409, 413, 422).forEach {
            assertFalse(HttpStatusCode.fromValue(it).isRetryableWebhookStatus(), "$it")
        }
    }

    private fun result(ok: Boolean, retryable: Boolean = false) = IndexWebhookRunResult(
        ok = ok,
        status = if (ok) "200 OK" else "503 ERROR",
        detail = "",
        byteSize = 0,
        durationMs = 0,
        retryable = retryable,
    )
}

internal fun testDeliveryQueue(
    scope: CoroutineScope,
    api: IndexWebhookApi = FakeWebhookApi(result = null),
    runRepository: IndexWebhookRunRepository = IndexWebhookRunRepository(MapSettings()),
    dao: IndexWebhookDeliveryDao = FakeWebhookDeliveryDao(),
) = IndexWebhookDeliveryQueue(
    repository = IndexWebhookDeliveryRepository(dao),
    webhookApi = api,
    runRepository = runRepository,
    recordingStorage = FakeRecordingStorage,
    localRecordingDao = FakeLocalRecordingDao,
    scope = RecordingBackgroundScope(scope),
    settings = MapSettings(),
    platform = FakePlatform,
)

private class FakeWebhookApi(private val result: IndexWebhookRunResult?) : IndexWebhookApi {
    data class Call(
        val samples: ShortArray?,
        val recordingId: String,
        val transcription: String?,
        val recordedAt: Instant,
        val gesture: RingGesture,
    )

    val calls = mutableListOf<Call>()

    override suspend fun upload(
        samples: ShortArray?,
        sampleRate: Int,
        recordingId: String,
        transcription: String?,
        recordedAt: Instant,
        gesture: RingGesture,
    ): IndexWebhookRunResult? {
        calls += Call(samples, recordingId, transcription, recordedAt, gesture)
        return result
    }

    data class ButtonCall(val gesture: RingGesture, val pressedAt: Instant, val deliveryId: String)

    val buttonCalls = mutableListOf<ButtonCall>()

    override suspend fun sendButtonEvent(
        gesture: RingGesture,
        pressedAt: Instant,
        deliveryId: String,
    ): IndexWebhookRunResult? {
        buttonCalls += ButtonCall(gesture, pressedAt, deliveryId)
        return result
    }

    override suspend fun sendTestEvent(
        gesture: RingGesture,
        url: String,
        headers: Map<String, String>,
        signRequests: Boolean,
        signingSecret: String?,
        clickPayload: String,
        sendJson: Boolean,
        sendLocation: Boolean,
    ) = throw NotImplementedError("unused")
}

internal class FakeWebhookDeliveryDao : IndexWebhookDeliveryDao {
    val resetFailedIds = mutableListOf<String>()

    override suspend fun resetFailed(deliveryId: String): Int {
        resetFailedIds += deliveryId
        return 0
    }

    override suspend fun getIdByDeliveryId(deliveryId: String): Long? = TODO()
    override suspend fun insertTask(task: IndexWebhookDeliveryEntity): Long = TODO()
    override suspend fun getPendingTasks(): List<IndexWebhookDeliveryEntity> = emptyList()
    override suspend fun updateTaskStatus(taskId: Long, status: TaskStatus) = TODO()
    override suspend fun deleteTask(taskId: Long) = TODO()
    override suspend fun deleteCompletedTasksAttemptedBefore(before: Instant) = TODO()
    override suspend fun getTaskById(taskId: Long): IndexWebhookDeliveryEntity? = TODO()
    override suspend fun incrementAttempts(taskId: Long, currentTime: Instant) = TODO()
}

private object FakeLocalRecordingDao : LocalRecordingDao {
    override suspend fun getRecording(id: Long): LocalRecording? = null
    override suspend fun insertRecording(recording: LocalRecording): Long = TODO()
    override suspend fun updateRecording(recording: LocalRecording) = TODO()
    override suspend fun updateRecordingFirestoreId(id: Long, firestoreId: String) = TODO()
    override suspend fun deleteRecording(recording: LocalRecording) = TODO()
    override suspend fun getByFirestoreId(firestoreId: String): LocalRecording? = TODO()
    override fun getRecordingFlow(id: Long) = TODO()
    override fun getAllRecordings() = TODO()
    override fun getAllRecordingsAfter(timestamp: Instant) = TODO()
    override fun getRecordingsCount() = TODO()
    override suspend fun getMostRecentTimestamp(): LocalRecording? = TODO()
    override suspend fun getRecentRecordings(limit: Int): List<LocalRecording> = TODO()
    override suspend fun getAllFirestoreIds(): List<String> = TODO()
    override suspend fun deleteAll() = TODO()
    override suspend fun setUpdated(id: Long, updated: Instant) = TODO()
    override suspend fun setLastPushedUpdated(id: Long, updated: Long) = TODO()
}

private object FakeRecordingStorage : RecordingStorage {
    override suspend fun openRecordingSource(
        idNoSuffix: String,
        useOriginalAudio: Boolean,
    ) = Buffer().apply { write(byteArrayOf(1, 0, -2, -1)) } to RecordingStorage.RecordingSourceInfo(
        id = idNoSuffix,
        cachedMetadata = CachedRecordingMetadata(id = idNoSuffix, sampleRate = 16000, mimeType = "audio/raw"),
        size = 4,
    )

    override fun getCacheDirectory() = TODO()
    override suspend fun exportRecording(id: String, useOriginalAudio: Boolean) = TODO()
    override suspend fun openRecordingSink(id: String, sampleRate: Int, mimeType: String) = TODO()
    override suspend fun openOriginalRecordingSink(id: String, sampleRate: Int, mimeType: String) = TODO()
    override suspend fun openCachedRecordingSource(idNoSuffix: String, useOriginalAudio: Boolean) = TODO()
    override suspend fun statCachedRecordingSource(idNoSuffix: String, useOriginalAudio: Boolean): Long? = TODO()
    override suspend fun persistRecording(id: String) = TODO()
    override suspend fun uploadRecordingPcm(id: String, sampleRate: Int, pcmBytes: ByteArray, encryptionKey: String?) = TODO()
    override fun deleteRecording(id: String) = TODO()
    override fun deleteRecordingFromCache(id: String) = TODO()
    override fun recordingExists(id: String) = TODO()
    override suspend fun deleteAllCachedMetadata() = TODO()
    override fun clearCacheDirectory() = TODO()
    override suspend fun deleteFromFirebaseStorage(id: String) = TODO()
    override suspend fun uploadStagedRecording(upload: StagedRecordingUpload) = TODO()
    override fun deleteStagedRecording(id: String) = TODO()
}

private object FakePlatform : Platform {
    override val name = "Test"
    override val deviceModelName = "Test"
    override suspend fun openUrl(url: String) {}
    override suspend fun runWithBgTask(name: String, task: suspend () -> Unit) = task()
}
