package io.rebble.libpebblecommon.connection.qemu

import co.touchlab.kermit.Logger
import io.ktor.network.selector.SelectorManager
import io.ktor.network.sockets.Socket
import io.ktor.network.sockets.aSocket
import io.ktor.network.sockets.isClosed
import io.ktor.network.sockets.openReadChannel
import io.ktor.network.sockets.openWriteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.writeByteArray
import io.ktor.utils.io.writeFully
import io.rebble.libpebblecommon.connection.ConnectionFailureReason
import io.rebble.libpebblecommon.connection.KnownWatchProperties
import io.rebble.libpebblecommon.connection.PebbleConnectionResult
import io.rebble.libpebblecommon.connection.PebbleProtocolStreams
import io.rebble.libpebblecommon.connection.PebbleSocketIdentifier
import io.rebble.libpebblecommon.connection.TransportConnector
import io.rebble.libpebblecommon.di.ConnectionCoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.seconds

/**
 * Talks Pebble Protocol to a PebbleOS QEMU emulator over TCP, in place of a watch: a session on
 * the emulator's serial console port, in [QemuFraming] frames on channel P.
 */
internal class QemuTransport(
    private val identifier: PebbleSocketIdentifier,
    private val pebbleProtocolStreams: PebbleProtocolStreams,
    private val connectionCoroutineScope: ConnectionCoroutineScope,
) : TransportConnector {
    private val logger = Logger.withTag("QemuTransport-${identifier.address}")
    private val _disconnected = CompletableDeferred<ConnectionFailureReason>()
    private var socket: Socket? = null
    private var selector: SelectorManager? = null
    private var write: ByteWriteChannel? = null
    private val writeLock = Mutex()
    private val opened = CompletableDeferred<Unit>()
    private val acked = MutableStateFlow<Int?>(null)
    private var seq = 0
    private var lastReceivedSeq: Int? = null

    override suspend fun connect(
        knownWatchProperties: KnownWatchProperties?,
        lastError: ConnectionFailureReason?,
    ): PebbleConnectionResult {
        val host = identifier.address.substringBeforeLast(':')
        val port = identifier.address.substringAfterLast(':').toIntOrNull()
        if (host.isBlank() || port == null) {
            logger.w { "malformed address, expected host:port" }
            return PebbleConnectionResult.Failed(ConnectionFailureReason.SocketConnectionFailed)
        }

        val selectorManager = SelectorManager(Dispatchers.Default)
        selector = selectorManager
        val connected = try {
            withContext(Dispatchers.Default) {
                aSocket(selectorManager).tcp().connect(host, port) { noDelay = true }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "failed to connect" }
            selectorManager.close()
            return PebbleConnectionResult.Failed(ConnectionFailureReason.SocketConnectionFailed)
        }
        socket = connected
        write = connected.openWriteChannel(autoFlush = false)
        connectionCoroutineScope.launch { readLoop(connected.openReadChannel()) }

        val open = try {
            // OPEN on an open session does nothing, so end any session a killed client left behind.
            writeFrame(QemuFraming.CHANNEL_PP, 0, byteArrayOf(QemuFraming.PP_CLOSE))
            // Repeats are harmless (seq 0), and so the answer can get lost too.
            withTimeoutOrNull(OPEN_TIMEOUT) {
                while (!opened.isCompleted) {
                    writeFrame(QemuFraming.CHANNEL_PP, 0, byteArrayOf(QemuFraming.PP_OPEN))
                    withTimeoutOrNull(RESEND_INTERVAL) { opened.await() }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "session open failed" }
            null
        }
        if (open == null) {
            logger.w { "no answer to the session open" }
            cleanup()
            return PebbleConnectionResult.Failed(ConnectionFailureReason.SocketConnectionFailed)
        }
        connectionCoroutineScope.launch { writeLoop() }
        return PebbleConnectionResult.Success(null)
    }

    private suspend fun readLoop(read: ByteReadChannel) {
        val parser = QemuFrameParser()
        val buffer = ByteArray(4096)
        try {
            while (true) {
                val count = read.readAvailable(buffer)
                if (count < 0) break
                if (count == 0) continue
                for (frame in parser.feed(buffer.copyOf(count))) {
                    when (frame.channel) {
                        QemuFraming.CHANNEL_ACK -> frame.payload.firstOrNull()?.let { acked.value = it.toInt() and 0xFF }
                        QemuFraming.CHANNEL_PP -> if (!handlePebbleProtocol(frame)) return
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "read loop ended" }
        } finally {
            cleanup()
        }
    }

    /** Returns false once the firmware has closed the session. */
    private suspend fun handlePebbleProtocol(frame: QemuFrame): Boolean {
        // Leftovers of an earlier client's session.
        if (!opened.isCompleted && frame.payload.firstOrNull() != QemuFraming.PP_OPEN) return true
        if (frame.seq != 0) {
            writeFrame(QemuFraming.CHANNEL_ACK, 0, byteArrayOf(frame.seq.toByte()))
            // A lost acknowledgment gets the frame repeated.
            if (frame.seq == lastReceivedSeq) return true
            lastReceivedSeq = frame.seq
        }
        when (frame.payload.firstOrNull()) {
            QemuFraming.PP_OPEN -> opened.complete(Unit)
            QemuFraming.PP_DATA -> {
                pebbleProtocolStreams.inboundPPBytes.writeByteArray(frame.payload.copyOfRange(1, frame.payload.size))
                pebbleProtocolStreams.inboundPPBytes.flush()
            }
            QemuFraming.PP_CLOSE -> {
                logger.i { "the firmware ended the session" }
                return false
            }
        }
        return true
    }

    private suspend fun writeLoop() {
        try {
            pebbleProtocolStreams.outboundPPBytes.consumeAsFlow().collect { bytes ->
                var offset = 0
                while (offset < bytes.size) {
                    val end = minOf(offset + QemuFraming.MTU - 1, bytes.size)
                    sendAcked(byteArrayOf(QemuFraming.PP_DATA) + bytes.copyOfRange(offset, end))
                    offset = end
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "write loop ended" }
        } finally {
            cleanup()
        }
    }

    /** The firmware takes one frame at a time: send, and repeat until acknowledged. */
    private suspend fun sendAcked(payload: ByteArray) {
        seq = seq % 255 + 1
        val frameSeq = seq
        acked.value = null
        val done = withTimeoutOrNull(SEND_TIMEOUT) {
            while (true) {
                writeFrame(QemuFraming.CHANNEL_PP, frameSeq, payload)
                if (withTimeoutOrNull(RESEND_INTERVAL) { acked.first { it == frameSeq } } != null) break
            }
        }
        if (done == null) throw IllegalStateException("frame $frameSeq not acknowledged")
    }

    private suspend fun writeFrame(channel: Char, seq: Int, payload: ByteArray) = writeLock.withLock {
        val channelOut = write ?: throw IllegalStateException("socket closed")
        channelOut.writeFully(QemuFraming.frame(channel, seq, payload))
        channelOut.flush()
    }

    /**
     * Idempotent: the socket outlives [disconnect] when the peer goes away and the connection
     * scope is cancelled instead, so whichever of the two loops ends first closes it.
     */
    private fun cleanup() {
        write = null
        runCatching { socket?.takeIf { !it.isClosed }?.close() }
        runCatching { selector?.close() }
        // Last, so a reconnect doesn't find the single-client console still taken.
        _disconnected.complete(ConnectionFailureReason.SocketDisconnected)
    }

    override suspend fun disconnect() {
        try {
            if (opened.isCompleted) {
                withTimeoutOrNull(RESEND_INTERVAL) {
                    writeFrame(QemuFraming.CHANNEL_PP, 0, byteArrayOf(QemuFraming.PP_CLOSE))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.d(e) { "session close not sent" }
        } finally {
            cleanup()
        }
    }

    override val disconnected: Deferred<ConnectionFailureReason> = _disconnected

    private companion object {
        val OPEN_TIMEOUT = 10.seconds
        val RESEND_INTERVAL = 1.seconds
        val SEND_TIMEOUT = 20.seconds
    }
}
