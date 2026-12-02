package bed.core

import bed.core.BedCommand.MASSAGE_FOOT_DOWN
import bed.core.BedCommand.MASSAGE_FOOT_UP
import bed.core.BedCommand.MASSAGE_HEAD_DOWN
import bed.core.BedCommand.MASSAGE_HEAD_UP
import bed.core.BedCommand.MASSAGE_MODE_NEXT
import bed.core.BedCommand.MASSAGE_MODE_PREV
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * AC-32 (B2): after a mode or intensity key the screen keeps the last bed value and marks that key pending
 * ([MassageState.pending]) until the bed's reply is accepted.
 */
class MassagePendingTest {
    private var now = 0L
    private val state = MassageState(clock = { now })

    private val on10 = MassageStatus(true, 10, 1, 1, 599, 1)
    private val modeTwo = MassageStatus(true, 10, 1, 1, 598, 2)
    private val waitingKeys = listOf(MASSAGE_MODE_NEXT, MASSAGE_MODE_PREV, MASSAGE_HEAD_UP, MASSAGE_HEAD_DOWN, MASSAGE_FOOT_UP, MASSAGE_FOOT_DOWN)

    private fun at(t: Long, action: () -> Unit) {
        now = t
        action()
    }

    private fun replyAt(t: Long, s: MassageStatus) = at(t) {
        state.onQuerySent()
        state.onReply(s)
    }

    private fun fresh() = MassagePendingTest()

    @Test
    fun `AC-32 nothing is pending before any key`() {
        assertNull(state.pending)
        replyAt(0, on10)
        assertNull(state.pending, "after a reply")
    }

    @Test
    fun `AC-32 a mode or level key keeps the last bed value and is pending`() {
        for (key in waitingKeys) {
            val t = fresh()
            t.replyAt(0, on10)
            t.at(100) { t.state.onKey(key) }
            assertEquals(on10, t.state.status, "$key: status shown while waiting")
            assertEquals(key, t.state.pending, "$key: pending")
        }
    }

    @Test
    fun `AC-32 the reply to a query sent after the key clears pending and is shown`() {
        for (key in waitingKeys) {
            val t = fresh()
            t.replyAt(0, on10)
            t.at(100) { t.state.onKey(key) }
            t.replyAt(260, modeTwo)
            assertNull(t.state.pending, "$key: pending after the reply")
            assertEquals(modeTwo, t.state.status, "$key: the bed's reply is shown")
        }
    }

    @Test
    fun `AC-32 a reply to a query sent before the key leaves it pending`() {
        replyAt(0, on10)
        at(1000) { state.onQuerySent() }
        at(1020) { state.onKey(MASSAGE_MODE_NEXT) }
        at(1060) { state.onReply(on10) }
        assertEquals(MASSAGE_MODE_NEXT, state.pending, "pending after a pre-key reply")
        at(1170) { state.onQuerySent() }
        at(1230) { state.onReply(modeTwo) }
        assertNull(state.pending, "pending after the post-key reply")
    }

    @Test
    fun `AC-32 an unknown reply does not clear pending`() {
        replyAt(0, on10)
        at(100) { state.onKey(MASSAGE_HEAD_UP) }
        replyAt(260, MassageStatus.UNKNOWN)
        assertEquals(MASSAGE_HEAD_UP, state.pending)
        assertEquals(on10, state.status)
    }

    @Test
    fun `AC-32 the latest key is the pending one`() {
        replyAt(0, on10)
        at(100) { state.onKey(MASSAGE_MODE_NEXT) }
        at(200) { state.onKey(MASSAGE_FOOT_UP) }
        assertEquals(MASSAGE_FOOT_UP, state.pending)
        assertEquals(on10, state.status)
    }

    @Test
    fun `AC-32 a late reply after 1500 ms clears pending even without a new query`() {
        replyAt(0, on10)
        at(1000) { state.onQuerySent() }
        at(1010) { state.onKey(MASSAGE_MODE_PREV) }
        at(2600) { state.onReply(modeTwo) }
        assertNull(state.pending)
        assertEquals(modeTwo, state.status)
    }
}
