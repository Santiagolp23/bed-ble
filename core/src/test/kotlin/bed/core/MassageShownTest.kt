package bed.core

import bed.core.MassageState.Source
import org.junit.Test
import kotlin.test.assertEquals

/** AC-85 (spec 018): what PARAR, silence and the bed's replies do to the massage shown on screen. */
class MassageShownTest {
    private val offHex = Frames.ALL_MASSAGE_OFF
    private val looper = FakeLooper()
    private val state = MassageState(clock = looper::now)
    private val sent = mutableListOf<String>()
    private var told = 0

    private fun remote(massageOff: Boolean = true, ready: Boolean = true) = BedRemote(
        queue = looper,
        scheduler = looper,
        sink = { sent += it.toHex() },
        ready = { ready },
        massageOff = { massageOff },
        onAllOff = { told++; state.onAllOff() },
    ).also { it.onConnected(ready) }

    private fun parar(remote: BedRemote) {
        remote.stopAll()
        looper.runTo(looper.now() + 1_000)
    }

    private fun bedReplies(hex: String) = state.onReply(StatusDecoder.decode(hexToBytes(hex)))

    @Test
    fun `AC-85 PARAR with the massage-off frame tells the prediction once`() {
        parar(remote())
        assertEquals(listOf(STOP_HEX, offHex, STOP_HEX), sent)
        assertEquals(1, told)
    }

    @Test
    fun `AC-85 PARAR without the massage-off frame does not tell the prediction`() {
        parar(remote(massageOff = false))
        assertEquals(listOf(STOP_HEX), sent)
        assertEquals(0, told)
    }

    @Test
    fun `AC-85 PARAR with no connection does not tell the prediction`() {
        parar(remote(ready = false))
        assertEquals(emptyList(), sent)
        assertEquals(0, told)
    }

    @Test
    fun `AC-85 PARAR from unknown leaves the massage unknown`() {
        parar(remote())
        assertEquals(MassageStatus.UNKNOWN, state.status)
        assertEquals(Source.NONE, state.source)
    }

    @Test
    fun `AC-85 PARAR from on shows the massage off`() {
        bedReplies("a50b0e0002510103000000000c00000000") // on, mode 1, head 3
        assertEquals(true, state.status.on)
        parar(remote())
        assertEquals(MassageStatus(on = false, timerMin = 0, head = 0, foot = 0, remainingSec = 0, mode = 1), state.status)
        assertEquals(Source.PREDICTED, state.source)
    }

    @Test
    fun `AC-85 with no reply yet the 5 s of silence count from the start, whatever the clock`() {
        for (start in listOf(0L, 1_000_000L)) {
            var now = start
            val fresh = MassageState(clock = { now })
            now = start + 5_000
            fresh.tick()
            assertEquals(Source.NONE, fresh.source, "started at $start, 5000 ms later")
            now = start + 5_001
            fresh.tick()
            assertEquals(Source.STALE, fresh.source, "started at $start, 5001 ms later")
        }
    }

    /** Replies captured from the real bed (docs/captures/expected-states.md), head and foot different. */
    @Test
    fun `AC-85 head and foot levels read right`() {
        val replies = mapOf(
            "a50b0e0002510103000000000c00000000" to (3 to 0),
            "a50b0e0002550100010000000c00000000" to (0 to 1),
        )
        for ((hex, levels) in replies) {
            val status = StatusDecoder.decode(hexToBytes(hex))
            assertEquals(levels, status.head to status.foot, hex)
        }
    }
}
