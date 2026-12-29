package io.rebble.libpebblecommon.chat

import io.rebble.libpebblecommon.LibPebbleAnalytics
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class ShortcutTaskQueueTest {
    private val posted = mutableListOf<String>()
    private val removed = mutableListOf<String>()
    private val abandoned = mutableListOf<String>()
    private val triggers get() = posted.size
    private val removals get() = removed.size
    private val analytics = RecordingAnalytics()
    private val queue = ShortcutTaskQueue(
        postTrigger = { posted += it },
        removeTrigger = { removed += it },
        abandonTrigger = { abandoned += it },
        analytics = analytics,
    )

    @Test
    fun pickedUpAndReported() = runTest {
        val result = async { queue.run(ChatShortcutTask.OP_SEND, "+15551234", "hi") }
        runCurrent()
        val task = queue.take()!!
        assertEquals(ChatShortcutTask.OP_SEND, task.op)
        assertEquals("+15551234", task.number)
        assertEquals("hi", task.text)
        val reported = ShortcutResult(success = true, shortcutVersion = 1, messages = listOf("m"))
        queue.report(task.id, reported)
        assertEquals(reported, result.await())
        assertEquals(1, triggers)
        assertEquals(1, removals)
        assertEquals(listOf("chat_shortcut.send.success"), analytics.counters)
        assertEquals(listOf("chat_shortcut.send.pickup", "chat_shortcut.send.run"), analytics.durations)
    }

    @Test
    fun reportedFailure() = runTest {
        val result = async { queue.run(ChatShortcutTask.OP_READ, messageLimit = 1) }
        runCurrent()
        val task = queue.take()!!
        assertEquals(1, task.messageLimit)
        queue.report(task.id, ShortcutResult(success = false, shortcutVersion = 1))
        assertFalse(result.await()!!.success)
        assertEquals(listOf("chat_shortcut.read.failed"), analytics.counters)
        assertEquals(listOf("chat_shortcut.read.pickup", "chat_shortcut.read.run"), analytics.durations)
    }

    @Test
    fun retriggersOnceThenGivesUp() = runTest {
        val result = async { queue.run(ChatShortcutTask.OP_PING) }
        advanceTimeBy(9.seconds)
        assertNull(result.await())
        assertEquals(2, triggers)
        assertEquals(0, removals)
        assertEquals(posted.distinct(), abandoned)
        assertNull(queue.take())
        assertEquals(listOf("chat_shortcut.ping.not_picked_up", "chat_shortcut.take_empty"), analytics.counters)
        assertEquals(emptyList(), analytics.durations)
    }

    @Test
    fun cancelledRunLeavesNothingQueued() = runTest {
        val result = async { queue.run(ChatShortcutTask.OP_PING) }
        runCurrent()
        result.cancel()
        runCurrent()
        assertNull(queue.take())
        assertEquals(posted, removed)
    }

    @Test
    fun pickedUpOnRetry() = runTest {
        val result = async { queue.run(ChatShortcutTask.OP_PING) }
        advanceTimeBy(5.seconds)
        val task = queue.take()!!
        queue.report(task.id, ShortcutResult(success = true, shortcutVersion = 1))
        assertEquals(true, result.await()?.success)
        assertEquals(2, triggers)
    }

    @Test
    fun pickedUpButNoReport() = runTest {
        val result = async { queue.run(ChatShortcutTask.OP_SEND, "1", "x") }
        runCurrent()
        val task = queue.take()!!
        advanceTimeBy(31.seconds)
        assertFalse(result.await()!!.success)
        queue.report(task.id, ShortcutResult(success = true, shortcutVersion = 1))
        assertEquals(listOf("chat_shortcut.send.timeout"), analytics.counters)
        assertEquals(listOf("chat_shortcut.send.pickup"), analytics.durations)
    }

    @Test
    fun eachTaskHasItsOwnTrigger() = runTest {
        val first = async { queue.run(ChatShortcutTask.OP_SEND, "1", "a") }
        val second = async { queue.run(ChatShortcutTask.OP_SEND, "2", "b") }
        runCurrent()
        val a = queue.take()!!
        assertEquals(listOf(a.id), removed)
        val b = queue.take()!!
        assertEquals(listOf(a.id, b.id), posted)
        assertEquals(listOf(a.id, b.id), removed)
        queue.report(a.id, ShortcutResult(success = true, shortcutVersion = 1))
        queue.report(b.id, ShortcutResult(success = true, shortcutVersion = 1))
        assertEquals(true, first.await()?.success)
        assertEquals(true, second.await()?.success)
    }

    @Test
    fun emptyQueue() {
        assertNull(queue.take())
        assertEquals(listOf("chat_shortcut.take_empty"), analytics.counters)
    }
}

private class RecordingAnalytics : LibPebbleAnalytics {
    val counters = mutableListOf<String>()
    val durations = mutableListOf<String>()
    override fun logEvent(name: String, parameters: Map<String, String>) {}
    override fun incrementHeartbeatCounter(name: String) {
        counters += name
    }
    override fun recordHeartbeatDuration(name: String, duration: Duration) {
        durations += name
    }
}
