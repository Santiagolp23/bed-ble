package bed.core

import bed.core.BedCommand.FOOT_DOWN
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.STOP
import bed.core.TouchAction.DOWN
import bed.core.TouchAction.POINTER_DOWN
import bed.core.TouchAction.POINTER_UP
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Spec 013 AC-59 / A-36: every end that is not a release stops the whole multi-hold; the 60 s cap. */
class MultiHoldEndTest {
    private val stopHex = STOP.hex.lowercase()

    /** A controller whose mayContinue reads [ok], with HEAD_UP from 0 and FOOT_DOWN added at 400. */
    private class Two(val ok: () -> Boolean = { true }) {
        val rig = Rig(Timing())
        val events = mutableListOf<ControllerEvent>()
        val ctl = BedController(rig.sink, rig.sched, mayContinue = { ok() }, listener = { events += it })

        init {
            ctl.press(HEAD_UP)
            rig.sched.advanceTo(400)
            ctl.add(FOOT_DOWN)
        }
    }

    private fun assertNoMotorAfter(sink: RecordingSink, t: Long) {
        val after = sink.sentAfter(t)
        assertTrue(after.none { isMotorFrame(it.second) }, "motor frame after $t: $after")
    }

    @Test
    fun `AC-59 cancel stops both keys at once`() {
        val two = Two()
        two.rig.sched.advanceTo(850)
        val before = two.rig.sink.sent().size
        two.ctl.cancel()
        assertEquals(listOf(850L to stopHex), two.rig.sink.sent().drop(before), "STOP inside the call")
        two.rig.sched.advanceTo(70_000)
        assertEquals(listOf(850L to stopHex), two.rig.sink.sent().drop(before))
        assertEquals(emptySet(), two.ctl.held)
    }

    @Test
    fun `AC-59 screen off or watchdog - mayContinue false ends both on the next tick with no motor frame`() {
        var ok = true
        val two = Two { ok }
        two.rig.sched.advanceTo(850)
        ok = false
        two.rig.sched.advanceTo(5_000)
        val after = two.rig.sink.sentAfter(850)
        assertEquals(listOf(1000L to stopHex), after, "STOP at the tick that saw it, nothing else: $after")
        assertEquals(emptySet(), two.ctl.held)
    }

    @Test
    fun `AC-59 HoldWatch - screen off during a multi-hold sends STOP within the watch period`() {
        var screen = true
        val two = Two()
        val watch = HoldWatch(two.rig.sched, holding = { two.ctl.held.isNotEmpty() }, screenOn = { screen }, onScreenOff = two.ctl::cancel)
        watch.onHoldStart()
        two.rig.sched.advanceTo(810)
        screen = false
        two.rig.sched.advanceTo(5_000)
        val after = two.rig.sink.sentAfter(810)
        assertEquals(1, after.size, "one STOP only: $after")
        assertEquals(stopHex, after[0].second)
        assertTrue(after[0].first - 810 <= 25, "STOP ${after[0].first - 810} ms after screen off")
        assertEquals(emptySet(), two.ctl.held)
    }

    @Test
    fun `AC-59 send failure of a combined frame stops everything - one STOP attempt, no motor frame after`() {
        val rig = Rig(Timing())
        val combined = motorHex(0x09)
        var combinedSeen = 0
        rig.sink.failWhen = { _, hex -> hex == combined && ++combinedSeen == 3 }
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(400)
        rig.ctl.add(FOOT_DOWN)
        rig.sched.advanceTo(5_000)
        val failAt = rig.sink.attempts.indexOfFirst { !it.ok }
        assertTrue(failAt >= 0, "the third combined frame should have failed: ${rig.sink.attempts}")
        val after = rig.sink.attempts.drop(failAt + 1)
        assertEquals(listOf(stopHex), after.map { it.hex }, "one STOP attempt after the failure, nothing else")
        assertEquals(1, rig.events.count { it is ControllerEvent.SendFailed }, "events: ${rig.events}")
        assertEquals(emptySet(), rig.ctl.held)
    }

    @Test
    fun `AC-59 watchdog through TouchGuard - one held finger gone ends both`() {
        val rig = Rig(Timing())
        val guard = TouchGuard { _, _ -> } // ends lost: only the watchdog is left
        lateinit var ctl: BedController
        ctl = BedController(rig.sink, rig.sched, mayContinue = { guard.held().containsAll(ctl.held) })
        guard.onTouch(DOWN, 0, onMotorKey = true)
        assertTrue(guard.bind(HEAD_UP, guard.current()))
        ctl.press(HEAD_UP)
        rig.sched.advanceTo(400)
        guard.onTouch(POINTER_DOWN, 1, onMotorKey = true)
        assertTrue(guard.bind(FOOT_DOWN, guard.current(), alongside = true))
        ctl.add(FOOT_DOWN)
        rig.sched.advanceTo(850)
        guard.onTouch(POINTER_UP, 1)
        rig.sched.advanceTo(5_000)
        val after = rig.sink.sentAfter(850)
        assertEquals(listOf(1000L to stopHex), after, "STOP at the next tick, no motor frame: $after")
        assertEquals(emptySet(), ctl.held)
    }

    @Test
    fun `AC-59 A-36 cap counts from the first key - adding a second does not restart it`() {
        val rig = Rig(Timing())
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(20_000)
        rig.ctl.add(FOOT_DOWN)
        rig.sched.advanceTo(90_000)
        assertCapAt(rig, 60_000)
    }

    @Test
    fun `A-36 releasing one of two does not restart the cap`() {
        val rig = Rig(Timing())
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(20_000)
        rig.ctl.add(FOOT_DOWN)
        rig.sched.advanceTo(40_000)
        rig.ctl.release(FOOT_DOWN)
        rig.sched.advanceTo(90_000)
        assertCapAt(rig, 60_000)
    }

    @Test
    fun `A-36 releasing the first key keeps the cap of the first key for the second`() {
        val rig = Rig(Timing())
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(30_000)
        rig.ctl.add(FOOT_DOWN)
        rig.sched.advanceTo(40_000)
        rig.ctl.release(HEAD_UP)
        rig.sched.advanceTo(90_000)
        assertCapAt(rig, 60_000)
        assertTrue(rig.sink.sent().filter { it.first in 40_001L..59_999L }.all { it.second == FOOT_DOWN.hex.lowercase() })
    }

    /** One STOP at [capAt], one CapReached, motor frames before it and nothing after. */
    private fun assertCapAt(rig: Rig, capAt: Long) {
        val sent = rig.sink.sent()
        val stops = sent.filter { it.second == stopHex }
        assertEquals(listOf(capAt to stopHex), stops, "one STOP, at the cap")
        assertTrue(sent.filter { isMotorFrame(it.second) }.all { it.first < capAt }, "motor frame at or after the cap")
        assertTrue(sent.any { isMotorFrame(it.second) && it.first >= capAt - 300 }, "the hold should run until the cap")
        assertEquals(1, rig.events.count { it is ControllerEvent.CapReached }, "events: ${rig.events}")
        assertEquals(emptySet(), rig.ctl.held)
        assertNoMotorAfter(rig.sink, capAt)
    }
}
