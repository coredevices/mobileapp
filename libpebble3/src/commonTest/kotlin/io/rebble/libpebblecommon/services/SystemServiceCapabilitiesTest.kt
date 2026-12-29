package io.rebble.libpebblecommon.services

import TestPebbleProtocolHandler
import io.rebble.libpebblecommon.LibPebbleConfig
import io.rebble.libpebblecommon.WatchConfig
import io.rebble.libpebblecommon.WatchConfigFlow
import io.rebble.libpebblecommon.connection.PhoneCapabilities
import io.rebble.libpebblecommon.connection.PlatformFlags
import io.rebble.libpebblecommon.di.ConnectionCoroutineScope
import io.rebble.libpebblecommon.packets.PhoneAppVersion
import io.rebble.libpebblecommon.packets.ProtocolCapsFlag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SystemServiceCapabilitiesTest {
    private val all = setOf(
        ProtocolCapsFlag.SupportsSendTextApp,
        ProtocolCapsFlag.SupportsNotificationWindowState,
        ProtocolCapsFlag.SupportsChatHistory,
    )

    private suspend fun TestScope.sentCapabilities(config: WatchConfig): Set<ProtocolCapsFlag> {
        var sent = emptySet<ProtocolCapsFlag>()
        val handler = TestPebbleProtocolHandler { packet ->
            if (packet is PhoneAppVersion.AppVersionResponse) sent = ProtocolCapsFlag.fromFlags(packet.protocolCaps.get())
        }
        SystemService(
            handler,
            ConnectionCoroutineScope(backgroundScope.coroutineContext),
            PhoneCapabilities(all),
            PlatformFlags(0u),
            WatchConfigFlow(MutableStateFlow(LibPebbleConfig(watchConfig = config))),
        ).sendPhoneVersionResponse()
        return sent
    }

    @Test
    fun chatHistoryIsSupportedWhileItsSyncIsOff() = runTest {
        assertEquals(all, sentCapabilities(WatchConfig(notificationWindowState = true, syncChatHistory = false)))
    }

    @Test
    fun notificationWindowStateFollowsItsSetting() = runTest {
        val config = WatchConfig(notificationWindowState = false, syncChatHistory = true)
        assertEquals(all - ProtocolCapsFlag.SupportsNotificationWindowState, sentCapabilities(config))
    }
}
