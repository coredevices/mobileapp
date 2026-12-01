package io.rebble.libpebblecommon.calls

import android.content.ContentResolver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.ContactsContract.Contacts
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import co.touchlab.kermit.Logger
import io.rebble.libpebblecommon.LibPebbleStringsFlow
import io.rebble.libpebblecommon.NotificationConfigFlow
import io.rebble.libpebblecommon.connection.LibPebble
import io.rebble.libpebblecommon.connection.LibPebble3
import io.rebble.libpebblecommon.di.LibPebbleKoinComponent
import org.koin.core.component.inject
import kotlin.random.Random
import kotlin.random.nextUInt

internal class LibPebbleInCallService : InCallService(), LibPebbleKoinComponent {
    companion object {
        private val logger = Logger.withTag("LibPebbleInCallService")

        fun ContentResolver.resolveNameFromContacts(number: String?): String? {
            if (number == null) return null
            return try {
                val lookupUri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
                val cursor = query(
                    lookupUri,
                    arrayOf(Contacts.DISPLAY_NAME),
                    null,
                    null,
                    null
                )
                cursor?.use {
                    if (it.moveToFirst()) {
                        it.getString(it.getColumnIndexOrThrow(Contacts.DISPLAY_NAME))
                    } else {
                        null
                    }
                }
            } catch (e: SecurityException) {
                logger.w(e) { "Error getting contact name" }
                null
            }
        }
    }

    private val libPebble: LibPebble by inject()
    private val notificationConfig: NotificationConfigFlow by inject()
    private val strings: LibPebbleStringsFlow by inject()
    @Volatile
    private var speakerOnActiveCall: Call? = null

    override fun onCreate() {
        super.onCreate()
        logger.d { "onCreate()" }
        if (!LibPebble3.isCreated) return
        libPebble.currentCall.value = null
    }

    override fun onDestroy() {
        logger.d { "onDestroy()" }
        if (LibPebble3.isCreated) libPebble.currentCall.value = null
        super.onDestroy()
    }

    private inner class Callback(private val cookie: UInt) : Call.Callback() {
        override fun onDetailsChanged(
            call: Call?,
            details: Call.Details?,
        ) {
            logger.d { "Call details changed: $details / ${details?.extras?.dump()}" }
        }

        override fun onStateChanged(call: Call?, state: Int) {
            call ?: return
            logger.d { "Call state changed: ${call.state} (arg state: $state)" }
            if (state == Call.STATE_ACTIVE && call == speakerOnActiveCall) {
                speakerOnActiveCall = null
                routeToSpeakerIfNoHeadset()
            }
            libPebble.currentCall.value = createLibPebbleCall(call, cookie)
        }
    }

    override fun onCallAdded(call: Call?) {
        call ?: return
        if (!LibPebble3.isCreated) return
        if (calls.size > 1) {
            logger.w { "Multiple calls detected" }
        }
        val cookie = Random.nextUInt()
        val callback = Callback(cookie)
        calls.filter { it != call }.forEach {
            it.unregisterCallback(callback)
        }
        logger.d { "New call in state: ${call.state}" }
        call.registerCallback(callback)
        libPebble.currentCall.value = createLibPebbleCall(call, cookie)
    }

    override fun onCallRemoved(call: Call?) {
        call ?: return
        if (call == speakerOnActiveCall) speakerOnActiveCall = null
        if (!LibPebble3.isCreated) return
        libPebble.currentCall.value = null
    }

    @Suppress("DEPRECATION")
    private fun routeToSpeakerIfNoHeadset() {
        val audioState = callAudioState ?: run {
            logger.w { "Not routing to speaker: no call audio state" }
            return
        }
        val headsetRoutes = CallAudioState.ROUTE_BLUETOOTH or CallAudioState.ROUTE_WIRED_HEADSET
        if (audioState.supportedRouteMask and headsetRoutes != 0) {
            logger.d { "Not routing to speaker: headset available ($audioState)" }
            return
        }
        logger.d { "Routing answered call to speaker" }
        setAudioRoute(CallAudioState.ROUTE_SPEAKER)
    }

    private fun Call.resolveContactName(): String? {
        val contactName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            details.contactDisplayName
        } else {
            contentResolver.resolveNameFromContacts(details.handle?.schemeSpecificPart)
        }
        // Self-managed (VoIP) apps usually can't be matched to a contact and may put a placeholder in the
        // handle, but they report the caller's name via the display name. Prefer it over the handle.
        return contactName?.takeIf { it.isNotBlank() } ?: callerDisplayName()
    }

    private fun Call.callerDisplayName(): String? {
        if (details.callerDisplayNamePresentation != TelecomManager.PRESENTATION_ALLOWED) return null
        return details.callerDisplayName?.takeIf { it.isNotBlank() }
    }

    private fun Call.resolveContactNumber(): String {
        return this.details.handle?.schemeSpecificPart ?: strings.value.callUnknownNumber
    }

    private fun createLibPebbleCall(call: Call, cookie: UInt): io.rebble.libpebblecommon.calls.Call? =
        when (call.state) {
            Call.STATE_RINGING -> io.rebble.libpebblecommon.calls.Call.RingingCall(
                contactName = call.resolveContactName(),
                contactNumber = call.resolveContactNumber(),
                onCallEnd = { call.disconnect() },
                onCallAnswer = {
                    if (notificationConfig.value.answerCallsFromWatchOnSpeaker) speakerOnActiveCall = call
                    call.answer(VideoProfile.STATE_AUDIO_ONLY)
                },
                cookie = cookie,
            )
            Call.STATE_DIALING, Call.STATE_CONNECTING -> io.rebble.libpebblecommon.calls.Call.DialingCall(
                contactName = call.resolveContactName(),
                contactNumber = call.resolveContactNumber(),
                onCallEnd = { call.disconnect() },
                cookie = cookie,
            )
            Call.STATE_ACTIVE -> io.rebble.libpebblecommon.calls.Call.ActiveCall(
                contactName = call.resolveContactName(),
                contactNumber = call.resolveContactNumber(),
                onCallEnd = { call.disconnect() },
                cookie = cookie,
            )
            Call.STATE_HOLDING -> io.rebble.libpebblecommon.calls.Call.HoldingCall(
                contactName = call.resolveContactName(),
                contactNumber = call.resolveContactNumber(),
                onCallEnd = { call.disconnect() },
                cookie = cookie,
            )
            else -> {
                logger.w { "Unknown call state: ${call.state}" }
                null
            }
        }

    private fun Bundle.dump(): String {
        return keySet().joinToString(prefix = "\n", separator = "\n") {
            "$it = ${get(it)}"
        }
    }
}
