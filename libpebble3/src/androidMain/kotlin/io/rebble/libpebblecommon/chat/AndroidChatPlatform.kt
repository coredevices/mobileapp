package io.rebble.libpebblecommon.chat

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import co.touchlab.kermit.Logger
import io.rebble.libpebblecommon.connection.AppContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.cancellation.CancellationException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds

internal actual fun chatSupported(): Boolean = true

internal class AndroidChatPlatform(
    private val appContext: AppContext,
) : ChatPlatform {
    private val logger = Logger.withTag("AndroidChatPlatform")
    private val context: Context get() = appContext.context
    private val sendSeq = AtomicInteger(0)
    private val _availability = MutableStateFlow(currentAvailability())
    override val availability: StateFlow<ChatAvailability> = _availability.asStateFlow()
    private val _canReadSms = MutableStateFlow(granted(Manifest.permission.READ_SMS))
    val canReadSms: StateFlow<Boolean> = _canReadSms.asStateFlow()
    val canReadContacts: Boolean get() = granted(Manifest.permission.READ_CONTACTS)

    private fun granted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun currentAvailability() =
        if (granted(Manifest.permission.SEND_SMS)) ChatAvailability.Ready else ChatAvailability.NeedsPermission

    override fun refresh() {
        _availability.value = currentAvailability()
        _canReadSms.value = granted(Manifest.permission.READ_SMS)
    }

    /** Succeeds once the radio confirms every part, or if it doesn't answer in time (the message may still be queued). */
    override suspend fun send(number: String, text: String): Boolean {
        refresh()
        if (!granted(Manifest.permission.SEND_SMS)) return false
        val sms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java) ?: return false
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        }
        val parts = sms.divideMessage(text)
        val action = "io.rebble.libpebblecommon.CHAT_SMS_SENT." + sendSeq.incrementAndGet()
        val results = Channel<Int>(parts.size)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                results.trySend(resultCode)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            val sentIntents = ArrayList(parts.indices.map {
                PendingIntent.getBroadcast(context, it, Intent(action).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE)
            })
            sms.sendMultipartTextMessage(number, null, parts, sentIntents, null)
            var failure: Int? = null
            withTimeoutOrNull(SEND_WAIT) {
                repeat(parts.size) {
                    val result = results.receive()
                    if (result != Activity.RESULT_OK) {
                        failure = result
                        return@withTimeoutOrNull
                    }
                }
            }
            failure?.let { logger.w { "SMS not sent: result $it" } }
            return failure == null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e(e) { "SMS send failed" }
            return false
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    override suspend fun phoneNumbers(lookupKey: String): List<ChatPhoneNumber> = withContext(Dispatchers.IO) {
        if (!canReadContacts) return@withContext emptyList()
        context.contentResolver.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.NUMBER, Phone.TYPE, Phone.LABEL),
            "${Phone.LOOKUP_KEY} = ?",
            arrayOf(lookupKey),
            "${Phone.IS_SUPER_PRIMARY} DESC",
        )?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val number = cursor.getString(0) ?: continue
                    val label = Phone.getTypeLabel(context.resources, cursor.getInt(1), cursor.getString(2)).toString()
                    add(ChatPhoneNumber(number, label))
                }
            }.distinctBy { it.number.filter { c -> c.isDigit() || c == '+' } }
        }.orEmpty()
    }

    override suspend fun starredContacts(): List<Pair<String, String>>? =
        if (canReadContacts) contacts(Phone.CONTENT_URI, "${Phone.STARRED} = 1") else null

    /** (name, number) of the contacts whose name or number matches [query]. */
    suspend fun findContacts(query: String): List<Pair<String, String>> =
        if (canReadContacts) contacts(Uri.withAppendedPath(Phone.CONTENT_FILTER_URI, Uri.encode(query)), null) else emptyList()

    /** Each contact's primary number, else its mobile number, else its first. */
    private suspend fun contacts(uri: Uri, selection: String?): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        context.contentResolver.query(
            uri,
            arrayOf(Phone.LOOKUP_KEY, Phone.DISPLAY_NAME, Phone.NUMBER, Phone.TYPE, Phone.IS_SUPER_PRIMARY),
            selection,
            null,
            Phone.DISPLAY_NAME,
        )?.use { cursor ->
            data class Row(val key: String, val name: String, val number: String, val rank: Int)
            buildList {
                while (cursor.moveToNext()) {
                    val key = cursor.getString(0) ?: continue
                    val number = cursor.getString(2) ?: continue
                    val rank = when {
                        cursor.getInt(4) != 0 -> 0
                        cursor.getInt(3) == Phone.TYPE_MOBILE -> 1
                        else -> 2
                    }
                    add(Row(key, cursor.getString(1) ?: number, number, rank))
                }
            }.groupBy { it.key }.values.map { rows -> rows.minBy { it.rank } }.map { it.name to it.number }
        }.orEmpty()
    }

    companion object {
        private val SEND_WAIT = 30.seconds
    }
}
