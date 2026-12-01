package io.rebble.libpebblecommon.services

import TestPebbleProtocolHandler
import io.rebble.libpebblecommon.LibPebbleConfig
import io.rebble.libpebblecommon.WatchConfigFlow
import io.rebble.libpebblecommon.connection.PhoneCapabilities
import io.rebble.libpebblecommon.connection.PlatformFlags
import io.rebble.libpebblecommon.di.ConnectionCoroutineScope
import io.rebble.libpebblecommon.packets.TimeMessage
import io.rebble.libpebblecommon.protocolhelpers.PebblePacket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class SystemServiceTimeSyncTest {
    private suspend fun TestScope.hourlySync(watchOffset: Duration?): List<PebblePacket> {
        val sent = mutableListOf<PebblePacket>()
        val handler = TestPebbleProtocolHandler { packet ->
            sent += packet
            if (packet is TimeMessage.GetTimeRequest && watchOffset != null) {
                val watchTime = Clock.System.now() + watchOffset
                receivePacket(TimeMessage.GetTimeResponse(watchTime.epochSeconds.toUInt()))
            }
        }
        val service = SystemService(
            handler,
            ConnectionCoroutineScope(backgroundScope.coroutineContext),
            PhoneCapabilities(emptySet()),
            PlatformFlags(0u),
            WatchConfigFlow(MutableStateFlow(LibPebbleConfig())),
        )
        service.init()
        runCurrent()
        service.updateTime()
        sent.clear()
        advanceTimeBy(1.hours + 1.seconds)
        runCurrent()
        advanceTimeBy(30.seconds)
        runCurrent()
        return sent
    }

    @Test
    fun watchInSyncIsNotSet() = runTest {
        val sent = hourlySync(watchOffset = Duration.ZERO)
        assertEquals(listOf(TimeMessage.GetTimeRequest::class), sent.map { it::class })
    }

    @Test
    fun watchBehindIsSet() = runTest {
        val sent = hourlySync(watchOffset = -5.minutes)
        assertEquals(
            listOf(TimeMessage.GetTimeRequest::class, TimeMessage.SetUTC::class),
            sent.map { it::class },
        )
    }

    @Test
    fun noReplyIsNotSet() = runTest {
        val sent = hourlySync(watchOffset = null)
        assertEquals(listOf(TimeMessage.GetTimeRequest::class), sent.map { it::class })
    }
}
