package io.rebble.libpebblecommon.chat

import com.russhwolf.settings.MapSettings
import io.rebble.libpebblecommon.LibPebbleConfig
import io.rebble.libpebblecommon.LibPebbleConfigFlow
import io.rebble.libpebblecommon.LibPebbleStrings
import io.rebble.libpebblecommon.LibPebbleStringsFlow
import io.rebble.libpebblecommon.RealLibPebbleAnalytics
import io.rebble.libpebblecommon.database.asMillisecond
import io.rebble.libpebblecommon.database.entity.ChatRepliesEntry
import io.rebble.libpebblecommon.database.entity.MuteState
import io.rebble.libpebblecommon.database.entity.NotificationAppItem
import io.rebble.libpebblecommon.database.inMemoryDatabase
import io.rebble.libpebblecommon.di.LibPebbleCoroutineScope
import io.rebble.libpebblecommon.packets.ProtocolCapsFlag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class ChatManagerTest {
    private val db = inMemoryDatabase()
    private val config = MutableStateFlow(LibPebbleConfig())
    private val job = Job()
    private val platform = object : ChatPlatform {
        override val availability = MutableStateFlow(ChatAvailability.Unsupported)
        override suspend fun send(number: String, text: String) = false
    }
    private val manager = ChatManager(
        db.chatContactDao(), db.chatRepliesDao(), db.appPrefsDao(), db.notificationAppDao(), db.timelineNotificationDao(),
        platform, LibPebbleConfigFlow(config), LibPebbleStringsFlow(MutableStateFlow(LibPebbleStrings())), MapSettings(),
        LibPebbleCoroutineScope(Dispatchers.Default + job), RealLibPebbleAnalytics(),
    )

    @After
    fun close() {
        runBlocking { job.cancelAndJoin() }
        db.close()
    }

    private suspend fun addMessagesPrefs() = db.notificationAppDao().insertOrReplace(
        NotificationAppItem(
            packageName = ChatRepliesEntry.MESSAGES_APP_ID, name = "Messages", muteState = MuteState.Never,
            channelGroups = emptyList(), stateUpdated = Instant.DISTANT_PAST.asMillisecond(),
            lastNotified = Instant.DISTANT_PAST.asMillisecond(), vibePatternName = null, colorName = null, iconCode = null,
        )
    )

    /** Changes when watches get them again. */
    private suspend fun prefsHash() = db.notificationAppDao().getEntry(ChatRepliesEntry.MESSAGES_APP_ID)!!.recordHashCode()

    @Test
    fun aWatchWhichGainsChatHistoryGetsTheMessagesPrefsAgain() = runBlocking {
        addMessagesPrefs()
        val before = prefsHash()
        val chat = setOf(ProtocolCapsFlag.SupportsChatHistory)
        manager.onWatchConnected(emptySet(), emptySet())
        manager.onWatchConnected(chat, previousCapabilities = chat)
        assertEquals(before, prefsHash())
        manager.onWatchConnected(chat, previousCapabilities = emptySet())
        val first = prefsHash()
        assertNotEquals(before, first)
        // Another watch.
        delay(5.milliseconds)
        manager.onWatchConnected(chat, previousCapabilities = emptySet())
        assertNotEquals(first, prefsHash())
    }

    @Test
    fun changingSyncHistorySendsTheMessagesPrefsAgain() = runBlocking {
        addMessagesPrefs()
        manager.init()
        delay(300.milliseconds)
        val before = prefsHash()
        config.value = config.value.copy(watchConfig = config.value.watchConfig.copy(syncChatHistory = false))
        withTimeout(5.seconds) { while (prefsHash() == before) delay(10.milliseconds) }
    }
}
