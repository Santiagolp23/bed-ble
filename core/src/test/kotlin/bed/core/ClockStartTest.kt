package bed.core

import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.STOP
import org.junit.Test
import kotlin.test.assertEquals

/** AC-83 (spec 018): a phone's clock is far from 0 when a hold starts; every other hold test starts it at 0. */
class ClockStartTest {
    @Test
    fun `AC-83 a hold repeats every 300 ms up to the 60 s cap when the clock starts at 1000000`() {
        val start = 1_000_000L
        val sched = FakeScheduler(start)
        val sink = RecordingSink { sched.now() }
        BedController(sink, sched).press(HEAD_UP)
        sched.advanceTo(start + 70_000)
        val expected = repeated(HEAD_UP, start until start + 60_000 step 300) + frames(start + 60_000 to STOP)
        assertEquals(expected, sink.sent())
    }
}
