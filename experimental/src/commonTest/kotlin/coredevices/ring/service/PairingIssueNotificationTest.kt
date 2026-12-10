package coredevices.ring.service

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class PairingIssueDebounceTest {
    private val debounce = PairingIssueDebounce(30.minutes)
    private val t0 = Instant.fromEpochSeconds(1_000_000)

    @Test
    fun repeatedReportsSuppressedWithinWindow() {
        assertTrue(debounce.onPairingIssue(t0, staleBondRemovalFailed = false))
        assertFalse(debounce.onPairingIssue(t0 + 1.minutes, staleBondRemovalFailed = false))
        assertFalse(debounce.onPairingIssue(t0 + 29.minutes, staleBondRemovalFailed = false))
        assertTrue(debounce.onPairingIssue(t0 + 30.minutes, staleBondRemovalFailed = false))
    }

    @Test
    fun failedRemovalPostsDespiteEarlierPost() {
        assertTrue(debounce.onPairingIssue(t0, staleBondRemovalFailed = false))
        assertTrue(debounce.onPairingIssue(t0 + 1.minutes, staleBondRemovalFailed = true))
        // The fallback restarts the window for routine repeats.
        assertFalse(debounce.onPairingIssue(t0 + 2.minutes, staleBondRemovalFailed = false))
    }

    @Test
    fun failedRemovalPostsAfterEarlierStaleBondNotification() {
        assertTrue(debounce.onPairingIssue(t0, staleBondRemovalFailed = false))
        debounce.onStaleBondRemoved(t0 + 1.seconds)
        assertTrue(debounce.onPairingIssue(t0 + 5.minutes, staleBondRemovalFailed = true))
    }

    @Test
    fun staleBondNotificationIsNotReplacedByRoutineReport() {
        debounce.onStaleBondRemoved(t0)
        assertFalse(debounce.onPairingIssue(t0 + 1.seconds, staleBondRemovalFailed = false))
    }

    @Test
    fun repairClearsWindow() {
        assertTrue(debounce.onPairingIssue(t0, staleBondRemovalFailed = false))
        debounce.onRingPaired()
        assertTrue(debounce.onPairingIssue(t0 + 1.minutes, staleBondRemovalFailed = false))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PairingNotificationEventsTest {
    private val ring = "DD26BE252F6D"
    private val hold = 5.seconds

    private fun collect(block: suspend TestScope.(MutableSharedFlow<RingEvent>, List<RingEvent>) -> Unit) = runTest {
        val events = MutableSharedFlow<RingEvent>()
        val out = mutableListOf<RingEvent>()
        backgroundScope.launch { pairingNotificationEvents(events, hold).collect { out += it } }
        runCurrent()
        block(events, out)
    }

    @Test
    fun ordinaryPairingIssuePassesImmediately() = collect { events, out ->
        events.emit(RingEvent.BluetoothPeerPairingIssue(ring))
        runCurrent()
        assertEquals(listOf<RingEvent>(RingEvent.BluetoothPeerPairingIssue(ring)), out)
    }

    @Test
    fun heldPairingIssueDroppedWhenBondRemoved() = collect { events, out ->
        events.emit(RingEvent.BluetoothPeerPairingIssue(ring, awaitingStaleBondCheck = true))
        advanceTimeBy(1.seconds)
        events.emit(RingEvent.StaleBondRemoved(ring, ringWasReset = true))
        advanceTimeBy(10.seconds)
        assertEquals(listOf<RingEvent>(RingEvent.StaleBondRemoved(ring, ringWasReset = true)), out)
    }

    @Test
    fun heldPairingIssuePostedAfterHold() = collect { events, out ->
        val held = RingEvent.BluetoothPeerPairingIssue(ring, awaitingStaleBondCheck = true)
        events.emit(held)
        advanceTimeBy(4.seconds)
        assertEquals(emptyList(), out)
        advanceTimeBy(2.seconds)
        assertEquals(listOf<RingEvent>(held), out)
    }

    @Test
    fun heldPairingIssueReplacedByFailedRemoval() = collect { events, out ->
        events.emit(RingEvent.BluetoothPeerPairingIssue(ring, awaitingStaleBondCheck = true))
        advanceTimeBy(1.seconds)
        val failed = RingEvent.BluetoothPeerPairingIssue(ring, staleBondRemovalFailed = true)
        events.emit(failed)
        advanceTimeBy(10.seconds)
        assertEquals(listOf<RingEvent>(failed), out)
    }

    @Test
    fun otherEventsIgnored() = collect { events, out ->
        events.emit(RingEvent.CollectionsEvicted(ring, count = 1))
        events.emit(RingEvent.StaleBondRemoved(ring, ringWasReset = false))
        events.emit(RingEvent.BluetoothPeerPairingIssue(ring))
        runCurrent()
        assertEquals(
            listOf(RingEvent.StaleBondRemoved(ring, ringWasReset = false), RingEvent.BluetoothPeerPairingIssue(ring)),
            out
        )
    }
}

class PairingIssueNotificationTest {
    private val ring = "DD26BE252F6D"
    private val debounce = PairingIssueDebounce(30.minutes)
    private val t0 = Instant.fromEpochSeconds(1_000_000)

    @Test
    fun unclassifiedIssueIsDebounced() {
        val issue = RingEvent.BluetoothPeerPairingIssue(ring)
        assertEquals("Index 01 Pairing Issue", pairingIssueNotification(issue, debounce, t0)?.title)
        assertEquals(null, pairingIssueNotification(issue, debounce, t0 + 1.minutes))
    }

    @Test
    fun classifiedIssueIsAlwaysPosted() {
        val issue = RingEvent.BluetoothPeerPairingIssue(ring, reason = StaleBondReason.RingReset)
        assertEquals("Index 01 was reset", pairingIssueNotification(issue, debounce, t0)?.title)
        assertEquals("Index 01 was reset", pairingIssueNotification(issue, debounce, t0 + 1.minutes)?.title)
    }
}
