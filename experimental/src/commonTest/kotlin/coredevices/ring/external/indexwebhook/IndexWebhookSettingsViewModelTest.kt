package coredevices.ring.external.indexwebhook

import com.russhwolf.settings.MapSettings
import coredevices.ring.database.PreferencesImpl
import coredevices.ring.service.button.GestureDestination
import coredevices.ring.service.button.GestureRoutingPreferences
import coredevices.ring.service.button.RingGesture
import coredevices.util.integrations.IntegrationTokenStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class IndexWebhookSettingsViewModelTest {

    @Test
    fun saveStoresOnlyTheSigningFlagInPreferencesAndSecretInSecureStorage() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val fixture = Fixture(backgroundScope)
            fixture.viewModel.openDialog(RingGesture.Hold)
            advanceUntilIdle()

            fixture.viewModel.updateUrlInput("https://example.com/hook")
            fixture.viewModel.updateSignRequests(true)
            fixture.viewModel.updateSigningSecret("exact secret value")
            fixture.viewModel.save()
            advanceUntilIdle()

            val config = fixture.preferences.configFor(RingGesture.Hold)
            assertTrue(config.signRequests)
            assertEquals("https://example.com/hook", config.url)
            assertEquals("exact secret value", fixture.secretStorage.get(RingGesture.Hold))
            assertFalse(fixture.settings.keys.any { key ->
                fixture.settings.getStringOrNull(key)?.contains("exact secret value") == true
            })
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun saveAndTestEventTrimWhitespaceAroundTheSigningSecret() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val fixture = Fixture(backgroundScope)
            fixture.viewModel.openDialog(RingGesture.Hold)
            advanceUntilIdle()

            fixture.viewModel.updateUrlInput("https://example.com/hook")
            fixture.viewModel.updateSignRequests(true)
            fixture.viewModel.updateSigningSecret(" \tpasted secret value\n")
            fixture.viewModel.sendTestEvent()
            advanceUntilIdle()

            assertEquals("pasted secret value", fixture.api.lastTestRequest?.signingSecret)

            fixture.viewModel.save()
            advanceUntilIdle()

            assertEquals("pasted secret value", fixture.secretStorage.get(RingGesture.Hold))
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun copyAndTestEventUseTheOtherGesturesSigningSecret() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val fixture = Fixture(backgroundScope)
            fixture.preferences.setConfig(
                RingGesture.ClickHold,
                IndexWebhookConfig(
                    url = "https://other.example/hook",
                    signRequests = true,
                    saved = true,
                ),
            )
            fixture.secretStorage.save(RingGesture.ClickHold, "other-secret")

            fixture.viewModel.openDialog(RingGesture.Hold)
            advanceUntilIdle()
            fixture.viewModel.copyFromOtherGesture()
            advanceUntilIdle()

            assertEquals("https://other.example/hook", fixture.viewModel.urlInput.value)
            assertTrue(fixture.viewModel.signRequestsInput.value)
            assertEquals("other-secret", fixture.viewModel.signingSecretInput.value)

            fixture.viewModel.sendTestEvent()
            advanceUntilIdle()

            assertEquals(
                TestRequest(
                    gesture = RingGesture.Hold,
                    url = "https://other.example/hook",
                    signRequests = true,
                    signingSecret = "other-secret",
                ),
                fixture.api.lastTestRequest,
            )
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun copyOnlyOffersGesturesOfTheSameKind() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val fixture = Fixture(backgroundScope)
            fixture.preferences.setConfig(
                RingGesture.Hold,
                IndexWebhookConfig(url = "https://hold.example/hook", saved = true),
            )

            fixture.viewModel.openDialog(RingGesture.Click)
            advanceUntilIdle()
            assertNull(fixture.viewModel.copyableGesture.value)

            fixture.preferences.setConfig(
                RingGesture.TripleClick,
                IndexWebhookConfig(url = "https://click.example/hook", saved = true),
            )
            advanceUntilIdle()
            assertEquals(RingGesture.TripleClick, fixture.viewModel.copyableGesture.value)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun removingWebhookAlsoDeletesItsSigningSecret() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val fixture = Fixture(backgroundScope)
            fixture.preferences.setConfig(
                RingGesture.Hold,
                IndexWebhookConfig(
                    url = "https://example.com/hook",
                    signRequests = true,
                    saved = true,
                ),
            )
            fixture.secretStorage.save(RingGesture.Hold, "secret")

            fixture.viewModel.openDialog(RingGesture.Hold)
            advanceUntilIdle()
            fixture.viewModel.removeCurrentGesture()
            advanceUntilIdle()

            assertEquals(IndexWebhookConfig(), fixture.preferences.configFor(RingGesture.Hold))
            assertNull(fixture.secretStorage.get(RingGesture.Hold))
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun retryHidesTheButtonAndRequeuesTheDelivery() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val fixture = Fixture(backgroundScope)
            fixture.runRepository.record(
                gesture = RingGesture.Hold,
                ok = false,
                status = "404 ERROR",
                detail = "Not Found",
                byteSize = 0,
                durationMs = 0,
                retryDeliveryId = "rec-1",
            )
            fixture.viewModel.openDialog(RingGesture.Hold)
            advanceUntilIdle()

            fixture.viewModel.retry(fixture.runRepository.runs(RingGesture.Hold).first().single())
            advanceUntilIdle()

            assertEquals(listOf("rec-1"), fixture.deliveryDao.resetFailedIds)
            assertNull(fixture.runRepository.runs(RingGesture.Hold).first().single().retryDeliveryId)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun transcribeInAppOnlyAppliesToAWebhookOnlyRecordingPayloadAndIsSaved() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val fixture = Fixture(backgroundScope)
            fixture.routing.setRoute(RingGesture.Hold, GestureDestination.IndexAgent)
            fixture.viewModel.openDialog(RingGesture.Hold)
            advanceUntilIdle()
            assertFalse(fixture.viewModel.transcribeInAppApplies.value)
            assertTrue(fixture.viewModel.transcribeInAppInput.value)

            fixture.routing.setRoute(RingGesture.Hold, GestureDestination.WebhookOnly)
            advanceUntilIdle()
            assertTrue(fixture.viewModel.transcribeInAppApplies.value)

            fixture.viewModel.updatePayloadMode(IndexWebhookPayloadMode.Both)
            advanceUntilIdle()
            assertFalse(fixture.viewModel.transcribeInAppApplies.value)

            fixture.viewModel.updatePayloadMode(IndexWebhookPayloadMode.RecordingOnly)
            fixture.viewModel.updateUrlInput("https://example.com/hook")
            fixture.viewModel.updateTranscribeInApp(false)
            fixture.viewModel.save()
            advanceUntilIdle()

            assertFalse(fixture.preferences.configFor(RingGesture.Hold).transcribeInApp)
            fixture.viewModel.openDialog(RingGesture.Hold)
            advanceUntilIdle()
            assertFalse(fixture.viewModel.transcribeInAppInput.value)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private class Fixture(scope: CoroutineScope) {
        val settings = MapSettings()
        val preferences = IndexWebhookPreferences(settings)
        private val tokenStorage = MemoryTokenStorage()
        val secretStorage = IndexWebhookSigningSecretStorage(tokenStorage)
        val api = FakeWebhookApi()
        val runRepository = IndexWebhookRunRepository(settings)
        val deliveryDao = FakeWebhookDeliveryDao()
        val routing = GestureRoutingPreferences(MapSettings(), PreferencesImpl(MapSettings()))
        val viewModel = IndexWebhookSettingsViewModel(
            preferences,
            api,
            runRepository,
            secretStorage,
            testDeliveryQueue(scope, dao = deliveryDao),
            routing,
        )
    }

    private data class TestRequest(
        val gesture: RingGesture,
        val url: String,
        val signRequests: Boolean,
        val signingSecret: String?,
    )

    private class FakeWebhookApi : IndexWebhookApi {
        var lastTestRequest: TestRequest? = null

        override suspend fun upload(
            samples: ShortArray?,
            sampleRate: Int,
            recordingId: String,
            transcription: String?,
            recordedAt: Instant,
            gesture: RingGesture,
        ): IndexWebhookRunResult? = null

        override suspend fun sendButtonEvent(gesture: RingGesture, pressedAt: Instant, deliveryId: String): IndexWebhookRunResult? = null

        override suspend fun sendTestEvent(
            gesture: RingGesture,
            url: String,
            headers: Map<String, String>,
            signRequests: Boolean,
            signingSecret: String?,
            clickPayload: String,
            sendJson: Boolean,
            sendLocation: Boolean,
        ): IndexWebhookRunResult {
            lastTestRequest = TestRequest(gesture, url, signRequests, signingSecret)
            return IndexWebhookRunResult(true, "200 OK", "test event", 0, 0)
        }
    }

    private class MemoryTokenStorage : IntegrationTokenStorage {
        private val values = mutableMapOf<String, String>()

        override suspend fun saveToken(key: String, token: String) {
            values[key] = token
        }

        override suspend fun getToken(key: String): String? = values[key]

        override suspend fun deleteToken(key: String) {
            values.remove(key)
        }
    }
}
