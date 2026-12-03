package bed.core

import bed.core.BedCommand.FLAT
import bed.core.BedCommand.FOOT_UP
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.STOP
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** AC-4, AC-6, AC-7: stopping, one-shots and pre-emption. */
class BedControllerStopTest {
    private lateinit var rig: Rig
    private val stopHex = STOP.hex.lowercase()

    @Before
    fun setUp() {
        rig = Rig(Timing())
    }

    /** Asserts that [stopNow] sent STOP synchronously at [t] and that nothing follows it. */
    private fun assertStopsAtOnce(t: Long, stopNow: () -> Unit) {
        rig.sched.advanceTo(t)
        val before = rig.sink.sent().size
        stopNow()
        assertEquals(frames(t to STOP), rig.sink.sent().drop(before), "STOP must go out inside the call")
        assertNull(rig.ctl.active)
        rig.sched.advanceTo(t + 60_000)
        assertEquals(frames(t to STOP), rig.sink.sent().drop(before), "pending frames/STOPs must be dropped")
    }

    @Test
    fun `AC-4 cancel while a motor is held sends STOP at once`() {
        rig.ctl.press(HEAD_UP)
        assertStopsAtOnce(500) { rig.ctl.cancel() }
        assertEquals(repeated(HEAD_UP, 0L..300L step 300), rig.sink.sent().dropLast(1))
    }

    @Test
    fun `AC-4 cancel while a one-shot is pending sends STOP at once and drops its STOP`() {
        rig.ctl.press(FLAT)
        assertStopsAtOnce(50) { rig.ctl.cancel() }
        assertEquals(frames(0L to FLAT, 50L to STOP), rig.sink.sent())
    }

    @Test
    fun `AC-4 cancel with nothing active still sends STOP`() {
        assertStopsAtOnce(10) { rig.ctl.cancel() }
    }

    @Test
    fun `AC-4 AC-41 cancel right after a release still sends STOP at once and nothing is left pending`() {
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(400)
        rig.ctl.release(HEAD_UP)
        assertStopsAtOnce(450) { rig.ctl.cancel() }
    }

    @Test
    fun `AC-4 pressing the STOP button acts like cancel`() {
        rig.ctl.press(HEAD_UP)
        assertStopsAtOnce(700) { rig.ctl.press(STOP) }
    }

    @Test
    fun `AC-4 pressing STOP during a one-shot or with nothing active sends STOP at once`() {
        rig.ctl.press(FLAT)
        assertStopsAtOnce(30) { rig.ctl.press(STOP) }
        assertStopsAtOnce(90_000) { rig.ctl.press(STOP) }
    }

    @Test
    fun `AC-6 one-shot sends one frame then STOP 105 ms later`() {
        rig.ctl.press(FLAT)
        rig.sched.advanceTo(2000)
        assertEquals(frames(0L to FLAT, 105L to STOP), rig.sink.sent())
        assertNull(rig.ctl.active)
    }

    @Test
    fun `AC-6 every ONESHOT command behaves the same`() {
        val oneshots = BedCommand.entries.filter { it.kind == Kind.ONESHOT }
        assertEquals(15, oneshots.size)
        for (cmd in oneshots) {
            val r = Rig(Timing())
            r.sched.advanceTo(1000)
            r.ctl.press(cmd)
            r.sched.advanceTo(3000)
            assertEquals(frames(1000L to cmd, 1105L to STOP), r.sink.sent(), cmd.name)
        }
    }

    @Test
    fun `AC-6 release of a one-shot changes nothing`() {
        rig.ctl.press(FLAT)
        rig.sched.advanceTo(50)
        rig.ctl.release(FLAT)
        rig.sched.advanceTo(500)
        rig.ctl.release(FLAT)
        rig.sched.advanceTo(2000)
        assertEquals(frames(0L to FLAT, 105L to STOP), rig.sink.sent())
    }

    @Test
    fun `AC-7 pressing another motor sends STOP first then the new frame`() {
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(400)
        val before = rig.sink.sent().size
        rig.ctl.press(FOOT_UP)
        rig.sched.advanceTo(400)
        val after = rig.sink.sent().drop(before).map { it.second }
        assertTrue(after.size >= 2, "expected STOP then FOOT_UP, got $after")
        assertEquals(listOf(stopHex, FOOT_UP.hex.lowercase()), after.take(2))
        assertEquals(FOOT_UP, rig.ctl.active)
    }

    @Test
    fun `AC-7 only the new motor repeats after pre-emption`() {
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(400)
        rig.ctl.press(FOOT_UP)
        rig.sched.advanceTo(2000)
        val afterPress = rig.sink.sentAfter(399).map { it.second }
        assertEquals(stopHex, afterPress.first())
        val rest = afterPress.drop(1)
        assertTrue(rest.size >= 5, "FOOT_UP should keep repeating: $rest")
        assertTrue(rest.all { it == FOOT_UP.hex.lowercase() }, "only FOOT_UP after the STOP: $rest")
    }

    @Test
    fun `AC-7 a late release of the pre-empted motor is ignored`() {
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(400)
        rig.ctl.press(FOOT_UP)
        rig.sched.advanceTo(1000)
        val before = rig.sink.sent().size
        rig.ctl.release(HEAD_UP)
        rig.sched.advanceTo(3000)
        val later = rig.sink.sent().drop(before).map { it.second }
        assertTrue(later.size >= 5, "FOOT_UP should keep repeating: $later")
        assertTrue(later.all { it == FOOT_UP.hex.lowercase() }, "no STOP after a stale release: $later")
        assertEquals(FOOT_UP, rig.ctl.active)
    }
}
