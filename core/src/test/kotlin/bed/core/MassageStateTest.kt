package bed.core

import bed.core.BedCommand.MASSAGE_MODE_NEXT
import bed.core.BedCommand.MASSAGE_TIMER
import bed.core.BedCommand.MASSAGE_TOGGLE
import bed.core.MassageState.Source
import org.junit.Test
import kotlin.test.assertEquals

/** AC-22: which massage state is shown (prediction, bed reply, stale) and when onChange fires. */
class MassageStateTest {
    private var now = 0L
    private val changes = mutableListOf<Pair<MassageStatus, Source>>()
    private val state = MassageState(clock = { now }) { s, src -> changes += s to src }

    private val on10 = MassageStatus(true, 10, 1, 1, 599, 1)
    private val on10Later = MassageStatus(true, 10, 1, 1, 597, 1)
    private val on20 = MassageStatus(true, 20, 1, 1, 1199, 1)
    private val offReply = MassageStatus(false, 0, 0, 0, 0, 1)

    private fun at(t: Long, action: () -> Unit) {
        now = t
        action()
    }

    /** A query sent and its reply received at [t]. */
    private fun replyAt(t: Long, s: MassageStatus) = at(t) {
        state.onQuerySent()
        state.onReply(s)
    }

    private fun assertShows(status: MassageStatus, source: Source, what: String = "") {
        assertEquals(source, state.source, "source $what")
        assertEquals(status, state.status, "status $what")
    }

    @Test
    fun `AC-22 nothing received yet shows UNKNOWN with source NONE`() {
        assertShows(MassageStatus.UNKNOWN, Source.NONE)
    }

    @Test
    fun `AC-22 a reply is shown with source BED`() {
        replyAt(0, on10)
        assertShows(on10, Source.BED)
    }

    @Test
    fun `AC-22 a key shows its prediction at once`() {
        replyAt(0, on10)
        at(100) { state.onKey(MASSAGE_TIMER) }
        assertShows(MassagePredict.after(on10, MASSAGE_TIMER), Source.PREDICTED)
    }

    @Test
    fun `AC-22 PARAR shows the all-off prediction at once`() {
        replyAt(0, on10)
        at(100) { state.onAllOff() }
        assertShows(MassagePredict.allOff(on10), Source.PREDICTED)
    }

    @Test
    fun `AC-22 a reply to a query sent before the key is ignored`() {
        replyAt(0, on10)
        at(1000) { state.onQuerySent() }
        at(1020) { state.onKey(MASSAGE_TIMER) }
        val predicted = MassagePredict.after(on10, MASSAGE_TIMER)
        at(1060) { state.onReply(on10Later) } // answers the 1000 ms query: old news
        assertShows(predicted, Source.PREDICTED, "after the stale reply")
    }

    @Test
    fun `AC-22 the first reply to a query sent after the key replaces the prediction`() {
        replyAt(0, on10)
        at(1000) { state.onQuerySent() }
        at(1020) { state.onKey(MASSAGE_TIMER) }
        at(1060) { state.onReply(on10Later) }
        at(1170) { state.onQuerySent() }
        at(1230) { state.onReply(on20) }
        assertShows(on20, Source.BED)
    }

    @Test
    fun `AC-22 the bed's reply wins even when it disagrees with the prediction`() {
        replyAt(0, on10)
        at(100) { state.onKey(MASSAGE_MODE_NEXT) }
        replyAt(250, on10Later) // mode did not change on the bed
        assertShows(on10Later, Source.BED)
    }

    @Test
    fun `AC-22 a prediction older than 1500 ms gives way to any reply`() {
        replyAt(0, on10)
        at(1000) { state.onQuerySent() }
        at(1010) { state.onKey(MASSAGE_TOGGLE) }
        at(2400) { state.onReply(on10Later) } // 1390 ms: still ignored
        assertShows(MassagePredict.after(on10, MASSAGE_TOGGLE), Source.PREDICTED, "at 1390 ms")
        at(2600) { state.onReply(on10Later) } // 1590 ms, no query after the key: shown anyway
        assertShows(on10Later, Source.BED, "at 1590 ms")
    }

    @Test
    fun `AC-22 no reply for more than 5000 ms makes the source STALE and keeps the last status`() {
        replyAt(1000, on10)
        at(5900) { state.tick() }
        assertShows(on10, Source.BED, "4900 ms after the reply")
        at(6100) { state.tick() }
        assertShows(on10, Source.STALE, "5100 ms after the reply")
    }

    @Test
    fun `AC-22 a reply after STALE is shown with source BED again`() {
        replyAt(0, on10)
        at(6000) { state.tick() }
        replyAt(6500, offReply)
        assertShows(offReply, Source.BED)
        at(7000) { state.tick() }
        assertShows(offReply, Source.BED, "500 ms later")
    }

    @Test
    fun `AC-22 regular replies keep the source BED`() {
        for (t in 0L..20_000L step 2000) {
            replyAt(t, on10)
            at(t + 1999) { state.tick() }
            assertEquals(Source.BED, state.source, "at ${t + 1999}")
        }
    }

    @Test
    fun `AC-22 onChange fires once per change of what is shown, not for identical replies`() {
        replyAt(0, on10)
        replyAt(2000, on10)
        replyAt(4000, on10)
        assertEquals(listOf(on10 to Source.BED), changes.toList(), "identical replies")
        replyAt(6000, on10Later)
        at(6100) { state.onKey(MASSAGE_TIMER) }
        val predicted = MassagePredict.after(on10Later, MASSAGE_TIMER)
        replyAt(6300, on20)
        at(11_400) { state.tick() }
        at(11_500) { state.tick() }
        assertEquals(
            listOf(on10 to Source.BED, on10Later to Source.BED, predicted to Source.PREDICTED, on20 to Source.BED, on20 to Source.STALE),
            changes.toList(),
        )
    }

    @Test
    fun `AC-22 an ignored reply does not fire onChange`() {
        replyAt(0, on10)
        at(1000) { state.onQuerySent() }
        at(1010) { state.onKey(MASSAGE_TIMER) }
        val before = changes.size
        at(1050) { state.onReply(on10Later) }
        assertEquals(before, changes.size, "changes: $changes")
    }
}
