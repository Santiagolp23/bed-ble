package bed.core

import bed.core.BedCommand.FOOT_DOWN
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.STOP
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** AC-2, AC-41 (supersedes AC-3's 200 ms, spec 011), AC-5 and A-1: hold-to-move timing. */
class BedControllerHoldTest {
    private lateinit var rig: Rig

    @Before
    fun setUp() {
        rig = Rig(Timing())
    }

    @Test
    fun `AC-2 holding repeats every 300 ms`() {
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(1000)
        assertEquals(repeated(HEAD_UP, 0L..900L step 300), rig.sink.sent())
        assertEquals(HEAD_UP, rig.ctl.active)
    }

    @Test
    fun `AC-2 every motor button repeats while held`() {
        for (cmd in MOTORS) {
            val r = Rig(Timing())
            r.ctl.press(cmd)
            r.sched.advanceTo(1000)
            assertEquals(repeated(cmd, 0L..900L step 300), r.sink.sent(), cmd.name)
        }
    }

    @Test
    fun `AC-41 release sends STOP inside the call, not 200 ms later`() {
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(1000)
        rig.ctl.release(HEAD_UP)
        val expected = repeated(HEAD_UP, 0L..900L step 300) + frames(1000L to STOP)
        assertEquals(expected, rig.sink.sent(), "STOP must go out at the release time, before the clock moves")
        assertNull(rig.ctl.active)
        rig.sched.advanceTo(5000)
        assertEquals(expected, rig.sink.sent())
    }

    @Test
    fun `AC-41 no motor frame after release and exactly one STOP`() {
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(1000)
        val before = rig.sink.sent().size
        rig.ctl.release(HEAD_UP)
        rig.sched.advanceTo(60_000)
        assertEquals(frames(1000L to STOP), rig.sink.sent().drop(before))
        assertTrue(!rig.ctl.busy, "nothing owed after the release STOP")
    }

    @Test
    fun `AC-41 release at any phase of the 300 ms tick sends STOP at once, for every motor`() {
        for (cmd in MOTORS) {
            for (phase in listOf(1L, 150L, 299L, 300L, 301L, 599L)) {
                val r = Rig(Timing())
                r.ctl.press(cmd)
                r.sched.advanceTo(phase)
                val before = r.sink.sent().size
                r.ctl.release(cmd)
                assertEquals(frames(phase to STOP), r.sink.sent().drop(before), "${cmd.name} released at $phase")
                r.sched.advanceTo(phase + 70_000)
                assertEquals(frames(phase to STOP), r.sink.sent().drop(before), "${cmd.name} released at $phase: later frames")
            }
        }
    }

    @Test
    // Owner decision 2026-12-01 (spec 009): the cap is 60 s, not 30 s (a full raise took longer than 30 s).
    fun `AC-5 hold is capped at 60 s`() {
        rig.ctl.press(FOOT_DOWN)
        rig.sched.advanceTo(70_000)
        val expected = repeated(FOOT_DOWN, 0L..59_700L step 300) + frames(60_000L to STOP)
        assertEquals(expected, rig.sink.sent())
        assertNull(rig.ctl.active)
    }

    @Test
    fun `AC-5 cap emits CapReached`() {
        rig.ctl.press(FOOT_DOWN)
        rig.sched.advanceTo(70_000)
        assertEquals(1, rig.events.count { it == ControllerEvent.CapReached(FOOT_DOWN) }, "events: ${rig.events}")
    }

    @Test
    fun `AC-5 release after the cap sends nothing`() {
        rig.ctl.press(FOOT_DOWN)
        rig.sched.advanceTo(61_000)
        val before = rig.sink.attempts.size
        rig.ctl.release(FOOT_DOWN)
        rig.sched.advanceTo(70_000)
        assertEquals(before, rig.sink.attempts.size, "sent after late release: ${rig.sink.sentAfter(61_000)}")
        assertNull(rig.ctl.active)
    }

    @Test
    // Owner decision 2026-12-02 (spec 011, AC-41): the 200 ms release delay copied from the OKIN app is gone.
    fun `A-1 AC-41 default timing is 300 ms repeat, 105 ms one-shot STOP, 60 s cap and STOP at release`() {
        assertEquals(Timing(300, 105, 60_000), Timing())
        val r = Rig(timing = null) // BedController's own default timing
        r.ctl.press(HEAD_UP)
        r.sched.advanceTo(600)
        r.ctl.release(HEAD_UP)
        r.sched.advanceTo(2000)
        assertEquals(repeated(HEAD_UP, 0L..600L step 300) + frames(600L to STOP), r.sink.sent())
        r.ctl.press(BedCommand.FLAT)
        r.sched.advanceTo(3000)
        assertEquals(frames(2000L to BedCommand.FLAT, 2105L to STOP), r.sink.sentAfter(1999))
        r.ctl.press(FOOT_DOWN)
        r.sched.advanceTo(70_000)
        val last = r.sink.sent().last()
        assertEquals(63_000L to STOP.hex.lowercase(), last)
        assertTrue(r.sink.sent().filter { it.second == FOOT_DOWN.hex.lowercase() }.all { it.first < 63_000 })
    }
}
