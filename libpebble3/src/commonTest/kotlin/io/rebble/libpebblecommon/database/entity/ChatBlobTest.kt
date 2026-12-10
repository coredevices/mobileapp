package io.rebble.libpebblecommon.database.entity

import io.rebble.libpebblecommon.LibPebbleConfig
import io.rebble.libpebblecommon.LibPebbleConfigFlow
import io.rebble.libpebblecommon.database.dao.ValueParams
import io.rebble.libpebblecommon.metadata.WatchType
import io.rebble.libpebblecommon.services.FirmwareVersion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val PARAMS = ValueParams(
    platform = WatchType.EMERY,
    capabilities = emptySet(),
    firmwareVersion = FirmwareVersion(
        stringVersion = "v0.0.0",
        timestamp = Instant.DISTANT_PAST,
        major = 0,
        minor = 0,
        patch = 0,
        suffix = null,
        gitHash = "",
        isRecovery = false,
        isDualSlot = false,
        isSlot0 = false,
    ),
    libPebbleConfigFlow = LibPebbleConfigFlow(MutableStateFlow(LibPebbleConfig())),
)

private val ID = Uuid.parse("00112233-4455-6677-8899-aabbccddeeff")
private val ID_BYTES = ID.toByteArray().toUByteArray()

class ChatBlobTest {
    /** Layout from the firmware's contacts_db.h / attributes_address.c. */
    @Test
    fun contactRecord() {
        val bytes = ChatContact(ID, "Al", "+1", position = 3).value(PARAMS)
        val expected = ID_BYTES +
            ubyteArrayOf(0u, 0u, 0u, 0u) + // flags
            ubyteArrayOf(1u, 1u) + // 1 attribute, 1 address
            ubyteArrayOf(1u, 2u, 0u) + "Al".encodeToByteArray().toUByteArray() + // Title
            ID_BYTES + ubyteArrayOf(1u, 1u) + // address: phone number, 1 attribute
            ubyteArrayOf(39u, 2u, 0u) + "+1".encodeToByteArray().toUByteArray() // Address
        assertContentEquals(expected, bytes)
        assertContentEquals(ID_BYTES, ChatContact(ID, "Al", "+1", 3).key())
    }

    @Test
    fun positionDoesNotResync() {
        assertEquals(ChatContact(ID, "Al", "+1", 0).recordHashCode(), ChatContact(ID, "Al", "+1", 5).recordHashCode())
    }

    /** `SerializedSendTextPrefs` in the firmware's send_text/prefs.h. */
    @Test
    fun sendTextPrefs() {
        val other = Uuid.random()
        val otherBytes = other.toByteArray().toUByteArray()
        val expected = ubyteArrayOf(2u) + ID_BYTES + ID_BYTES + ubyteArrayOf(1u) + otherBytes + otherBytes + ubyteArrayOf(1u)
        assertContentEquals(expected, sendTextPrefsBytes(listOf(ID, other)))
        assertContentEquals(ubyteArrayOf(0u), sendTextPrefsBytes(emptyList()))
    }

    @Test
    fun repliesRecord() {
        val entry = ChatRepliesEntry(ChatRepliesEntry.KEY, listOf("Yes", "No"))
        assertContentEquals("com.pebble.sendText".encodeToByteArray().toUByteArray(), entry.key())
        val replies = "Yes\u0000No".encodeToByteArray().toUByteArray()
        val expected = ubyteArrayOf(0u, 0u, 0u, 0u) + // flags
            ubyteArrayOf(0u, 1u) + // no attributes, 1 action
            ubyteArrayOf(0u, 3u, 1u) + // action id 0, Response, 1 attribute
            ubyteArrayOf(8u, replies.size.toUByte(), 0u) + replies // CannedResponse
        assertContentEquals(expected, entry.value(PARAMS))
    }
}
