package io.rebble.libpebblecommon.chat

import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import co.touchlab.kermit.Logger
import io.rebble.libpebblecommon.connection.AppContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

internal data class SmsThread(val id: Long, val date: Instant, val recipients: List<String>)

internal data class SmsRow(val id: Long, val date: Instant, val outgoing: Boolean, val address: String?, val body: String)

/** RCS messages are stored like this too. [date] only has whole seconds. */
internal data class MmsRow(
    val id: Long,
    val date: Instant,
    val outgoing: Boolean,
    val parts: List<MmsPart>,
    /** Null if not known, or not asked for. */
    val from: String?,
    val to: List<String>,
)

internal data class MmsPart(val contentType: String, val text: String?)

/** The phone's SMS and MMS database, and the lookups needed to show it. Reads throw if they aren't allowed. */
internal interface SmsProvider {
    val canRead: Boolean

    /** Emits at the start, then when it or [canRead] changes. */
    val changes: Flow<Unit>
    suspend fun threads(): List<SmsThread>

    /** Unread messages by thread id. */
    suspend fun unread(): Map<Long, Int>

    /** The [limit] newest sent and received messages, up to [until] if set. */
    suspend fun sms(threadIds: List<Long>, until: Instant?, limit: Int): List<SmsRow>

    /** As [sms]. The addresses take another query for each message. */
    suspend fun mms(threadIds: List<Long>, until: Instant?, limit: Int, withAddresses: Boolean): List<MmsRow>

    /** (name, number) for every number in the phone's contacts. */
    suspend fun contacts(): List<Pair<String, String>>

    /** (name, number) of contacts whose name or number matches [query]. */
    suspend fun findContacts(query: String, limit: Int): List<Pair<String, String>>

    /** [number] with its country code, or null if it isn't a valid phone number here. */
    fun e164(number: String): String?
    fun ownNumber(): String?
}

internal class AndroidSmsProvider(
    private val appContext: AppContext,
    private val platform: AndroidChatPlatform,
) : SmsProvider {
    private val logger = Logger.withTag("AndroidSmsProvider")
    private val context: Context get() = appContext.context
    private val telephony: TelephonyManager? get() = context.getSystemService(TelephonyManager::class.java)

    override val canRead: Boolean get() = platform.canReadSms.value

    override val changes: Flow<Unit> = platform.canReadSms.flatMapLatest { if (it) observe() else flowOf(Unit) }
        .debounce(CHANGE_DEBOUNCE)

    private fun observe(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        try {
            context.contentResolver.registerContentObserver(MMS_SMS_URI, true, observer)
        } catch (e: SecurityException) {
            logger.e(e) { "Can't watch for messages" }
        }
        trySend(Unit)
        awaitClose { context.contentResolver.unregisterContentObserver(observer) }
    }

    private suspend fun <T> query(
        uri: Uri,
        columns: List<String>,
        selection: String? = null,
        order: String? = null,
        limit: Int = Int.MAX_VALUE,
        row: (Cursor) -> T,
    ): List<T> {
        currentCoroutineContext().ensureActive()
        return withContext(Dispatchers.IO) {
            val cursor = checkNotNull(context.contentResolver.query(uri, columns.toTypedArray(), selection, null, order)) {
                "No answer from ${uri.authority}"
            }
            cursor.use {
                buildList { while (size < limit && it.moveToNext()) add(row(it)) }
            }
        }
    }

    override suspend fun threads(): List<SmsThread> {
        val addresses = query(ADDRESSES_URI, listOf("_id", "address")) { it.getLong(0) to it.getString(1) }.toMap()
        return query(THREADS_URI, listOf("_id", "date", "recipient_ids"), order = "date DESC") {
            SmsThread(
                id = it.getLong(0),
                date = Instant.fromEpochMilliseconds(it.getLong(1)),
                recipients = it.getString(2).orEmpty().split(' ').mapNotNull { id ->
                    addresses[id.toLongOrNull()]?.takeIf(String::isNotBlank)
                },
            )
        }
    }

    override suspend fun unread(): Map<Long, Int> =
        (query(SMS_URI, listOf("thread_id"), "read = 0 AND type = $BOX_INBOX") { it.getLong(0) } +
            query(MMS_URI, listOf("thread_id"), "read = 0 AND msg_box = $BOX_INBOX AND $IS_MMS_MESSAGE") { it.getLong(0) })
            .groupingBy { it }.eachCount()

    override suspend fun sms(threadIds: List<Long>, until: Instant?, limit: Int): List<SmsRow> = query(
        SMS_URI,
        listOf("_id", "date", "type", "address", "body"),
        "thread_id IN (${threadIds.joinToString()}) AND type IN ($BOX_INBOX, $BOX_SENT)" +
            until?.let { " AND date <= ${it.toEpochMilliseconds()}" }.orEmpty(),
        "date DESC, _id DESC",
        limit,
    ) {
        SmsRow(
            id = it.getLong(0),
            date = Instant.fromEpochMilliseconds(it.getLong(1)),
            outgoing = it.getInt(2) == BOX_SENT,
            address = it.getString(3),
            body = it.getString(4).orEmpty(),
        )
    }

    override suspend fun mms(threadIds: List<Long>, until: Instant?, limit: Int, withAddresses: Boolean): List<MmsRow> {
        val messages = query(
            MMS_URI,
            listOf("_id", "date", "msg_box"),
            "thread_id IN (${threadIds.joinToString()}) AND msg_box IN ($BOX_INBOX, $BOX_SENT) AND $IS_MMS_MESSAGE" +
                until?.let { " AND date <= ${it.epochSeconds}" }.orEmpty(),
            "date DESC, _id DESC",
            limit,
        ) { MmsRow(it.getLong(0), Instant.fromEpochSeconds(it.getLong(1)), it.getInt(2) == BOX_SENT, emptyList(), null, emptyList()) }
        if (messages.isEmpty()) return emptyList()
        val parts = query(
            PARTS_URI,
            listOf("mid", "ct", "text"),
            "mid IN (${messages.joinToString { it.id.toString() }})",
            "seq, _id",
        ) { it.getLong(0) to MmsPart(it.getString(1).orEmpty(), it.getString(2)) }.groupBy({ it.first }, { it.second })
        return messages.map { message ->
            val addresses = if (withAddresses) addresses(message.id) else emptyList()
            message.copy(
                parts = parts[message.id].orEmpty(),
                from = addresses.firstOrNull { (type) -> type == ADDRESS_FROM }?.second,
                to = addresses.filter { (type) -> type != ADDRESS_FROM }.map { it.second },
            )
        }
    }

    private suspend fun addresses(mmsId: Long): List<Pair<Int, String>> =
        query(Uri.parse("content://mms/$mmsId/addr"), listOf("type", "address")) { it.getInt(0) to it.getString(1).orEmpty() }
            .filter { (_, address) -> address.isNotBlank() && address != OWN_ADDRESS_TOKEN }

    override suspend fun contacts(): List<Pair<String, String>> {
        if (!platform.canReadContacts) return emptyList()
        return query(Phone.CONTENT_URI, listOf(Phone.DISPLAY_NAME, Phone.NUMBER)) {
            it.getString(0).orEmpty() to it.getString(1).orEmpty()
        }.filter { (name, number) -> name.isNotBlank() && number.isNotBlank() }
    }

    override suspend fun findContacts(query: String, limit: Int): List<Pair<String, String>> =
        platform.findContacts(query).take(limit)

    override fun e164(number: String): String? {
        val region = telephony?.simCountryIso?.ifEmpty { null } ?: Locale.getDefault().country
        return PhoneNumberUtils.formatNumberToE164(number, region)
    }

    // Often unknown, or not allowed on a device without a SIM.
    @Suppress("DEPRECATION", "MissingPermission")
    override fun ownNumber(): String? = try {
        telephony?.line1Number?.ifBlank { null }
    } catch (_: SecurityException) {
        null
    } catch (_: UnsupportedOperationException) {
        null
    }

    private companion object {
        val MMS_SMS_URI: Uri = Uri.parse("content://mms-sms/")
        val THREADS_URI: Uri = Uri.parse("content://mms-sms/conversations?simple=true")
        val ADDRESSES_URI: Uri = Uri.parse("content://mms-sms/canonical-addresses")
        val SMS_URI: Uri = Uri.parse("content://sms")
        val MMS_URI: Uri = Uri.parse("content://mms")
        val PARTS_URI: Uri = Uri.parse("content://mms/part")

        // The same in both tables. Drafts, and messages which failed or are still being sent, are in others.
        const val BOX_INBOX = 1
        const val BOX_SENT = 2

        /** Sent or downloaded, unlike the notification of an MMS that hasn't been downloaded. */
        const val IS_MMS_MESSAGE = "m_type IN (128, 132)"
        const val ADDRESS_FROM = 137
        const val OWN_ADDRESS_TOKEN = "insert-address-token"
        val CHANGE_DEBOUNCE = 1.seconds
    }
}
