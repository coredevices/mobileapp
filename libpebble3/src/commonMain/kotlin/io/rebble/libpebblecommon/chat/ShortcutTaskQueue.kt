package io.rebble.libpebblecommon.chat

import co.touchlab.kermit.Logger
import io.rebble.libpebblecommon.LibPebbleAnalytics
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

/** What the shortcut reported: the lists are lines it formats, filled only by a read. */
internal data class ShortcutResult(
    val success: Boolean,
    val shortcutVersion: Int,
    val conversations: List<String> = emptyList(),
    val messages: List<String> = emptyList(),
)

/** Tasks waiting for the iOS shortcut, which is started by [postTrigger] (one per task id) and fetches them itself. */
internal class ShortcutTaskQueue(
    private val postTrigger: (taskId: String) -> Unit,
    private val removeTrigger: (taskId: String) -> Unit,
    /** Removes the trigger of a task the shortcut never picked up. */
    private val abandonTrigger: (taskId: String) -> Unit,
    private val analytics: LibPebbleAnalytics,
    private val pickupWait: Duration = 4.seconds,
    private val resultWait: Duration = 30.seconds,
) {
    private class Pending(val task: ChatShortcutTask) {
        val pickedUp = CompletableDeferred<Unit>()
        val result = CompletableDeferred<ShortcutResult>()
    }

    private val logger = Logger.withTag("ShortcutTaskQueue")
    private val lock = SynchronizedObject()
    private val queue = ArrayDeque<Pending>()
    private val inFlight = mutableMapOf<String, Pending>()

    /** Null if the shortcut never picked the task up; unsuccessful if it did but didn't report in time. */
    suspend fun run(
        op: String,
        number: String = "",
        text: String = "",
        bodyFilter: String = "",
        messageLimit: Int? = null,
        messagesBefore: Instant? = null,
        withRecipients: Boolean = false,
        pickupWait: Duration = this.pickupWait,
    ): ShortcutResult? {
        val task = ChatShortcutTask(
            Uuid.random().toString(), op, number, text, bodyFilter, messagesBefore = messagesBefore, withRecipients = withRecipients,
        )
        val pending = Pending(if (messageLimit != null) task.copy(messageLimit = messageLimit) else task)
        val started = TimeSource.Monotonic.markNow()
        synchronized(lock) { queue.addLast(pending) }
        try {
            val pickedUp = (1..TRIGGER_ATTEMPTS).any {
                // Under the lock, so take() always removes the trigger after it's posted.
                synchronized(lock) { if (pending in queue) postTrigger(pending.task.id) }
                withTimeoutOrNull(pickupWait) { pending.pickedUp.await() } != null
            }
            // take() can still win the race after the last wait times out.
            if (!pickedUp && synchronized(lock) { queue.remove(pending) }) {
                abandonTrigger(pending.task.id)
                logger.w { "Shortcut didn't pick up $op" }
                analytics.incrementHeartbeatCounter("chat_shortcut.$op.not_picked_up")
                return null
            }
            logger.d { "Shortcut picked up $op after ${started.elapsedNow()}" }
            analytics.recordHeartbeatDuration("chat_shortcut.$op.pickup", started.elapsedNow())
            val pickedUpAt = TimeSource.Monotonic.markNow()
            val result = withTimeoutOrNull(resultWait) { pending.result.await() }
            if (result != null) analytics.recordHeartbeatDuration("chat_shortcut.$op.run", pickedUpAt.elapsedNow())
            val outcome = when (result?.success) {
                true -> "success"
                false -> "failed"
                null -> "timeout"
            }
            analytics.incrementHeartbeatCounter("chat_shortcut.$op.$outcome")
            logger.d {
                "Shortcut $op done after ${started.elapsedNow()}: success=${result?.success} " +
                    "conversations=${result?.conversations?.size} messages=${result?.messages?.size}"
            }
            return result ?: ShortcutResult(success = false, shortcutVersion = 0)
        } finally {
            synchronized(lock) {
                // Cancelled before the shortcut picked it up.
                if (queue.remove(pending)) removeTrigger(pending.task.id)
                inFlight.remove(pending.task.id)
            }
        }
    }

    fun take(): ChatShortcutTask? {
        val pending = synchronized(lock) {
            queue.removeFirstOrNull()?.also { inFlight[it.task.id] = it }
        } ?: run {
            logger.w { "Shortcut asked for a task, but none is queued" }
            analytics.incrementHeartbeatCounter("chat_shortcut.take_empty")
            return null
        }
        removeTrigger(pending.task.id)
        pending.pickedUp.complete(Unit)
        return pending.task
    }

    fun report(taskId: String, result: ShortcutResult) {
        synchronized(lock) { inFlight.remove(taskId) }?.result?.complete(result)
    }

    companion object {
        private const val TRIGGER_ATTEMPTS = 2
    }
}
