package bed.core

import org.junit.Test
import kotlin.test.assertEquals

/**
 * B-3 (review of spec 004, round 1): replies must not be paired with queries by count. The bed sometimes
 * sends two replies for one query (capture 20:10:28.764) and a notification can be lost; either would shift
 * a first-in-first-out pairing for the rest of the connection.
 */
class MassageStateMatchingTest {
    private var now = 0L
    private val state = MassageState(clock = { now })
    private val a = MassageStatus(true, 10, 1, 1, 590, 1)
    private val b = MassageStatus(true, 10, 3, 1, 588, 1)

    @Test
    fun `B-3 a lost reply does not delay later confirmations`() {
        state.onQuerySent() // its reply is lost
        state.onQuerySent()
        state.onReply(a)
        state.onKey(BedCommand.MASSAGE_HEAD_UP)
        now = 150; state.onQuerySent()
        now = 250; state.onReply(b)
        assertEquals(b to MassageState.Source.BED, state.status to state.source)
    }

    @Test
    fun `B-3 a duplicated reply does not make a later stale reply look fresh`() {
        state.onQuerySent()
        state.onReply(a)
        state.onReply(a) // the bed answered twice
        now = 1000; state.onQuerySent() // periodic query, in flight when the key is pressed
        now = 1010; state.onKey(BedCommand.MASSAGE_HEAD_UP)
        val predicted = state.status
        now = 1060; state.onReply(a) // answer to the pre-key query: old state, must not flicker back
        assertEquals(predicted to MassageState.Source.PREDICTED, state.status to state.source)
        now = 1160; state.onQuerySent()
        now = 1220; state.onReply(b)
        assertEquals(b to MassageState.Source.BED, state.status to state.source)
    }
}
