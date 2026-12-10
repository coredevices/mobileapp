package io.rebble.libpebblecommon.chat

import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

class ShortcutTaskQueueTest {
    private val posted = mutableListOf<String>()
    private val removed = mutableListOf<String>()
    private val triggers get() = posted.size
    private val removals get() = removed.size
    private val queue = ShortcutTaskQueue(postTrigger = { posted += it }, removeTrigger = { removed += it })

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
    }

    @Test
    fun retriggersOnceThenGivesUp() = runTest {
        val result = async { queue.run(ChatShortcutTask.OP_PING) }
        advanceTimeBy(9.seconds)
        assertNull(result.await())
        assertEquals(2, triggers)
        assertEquals(1, removals)
        assertNull(queue.take())
    }

    @Test
    fun cancelledRunLeavesNothingQueued() = runTest {
        val result = async { queue.run(ChatShortcutTask.OP_PING) }
        runCurrent()
        result.cancel()
        runCurrent()
        assertNull(queue.take())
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
    }
}
