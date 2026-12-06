package bed.core

import bed.core.BedCommand.FLAT
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.MASSAGE_TIMER
import bed.core.BedCommand.MASSAGE_TOGGLE
import bed.core.BedCommand.STOP
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** AC-10: PARAR stops motors and turns massage off (absolute frame), never toggling it. */
class StopAllTest {
    private lateinit var rig: Rig
    private val stopHex = STOP.hex.lowercase()
    private val offHex = "05020200000000"
    private val toggleHex = MASSAGE_TOGGLE.hex.lowercase()

    @Before
    fun setUp() {
        rig = Rig(Timing())
    }

    /** Calls stopAll(true) at [t] and checks: STOP + ALL_MASSAGE_OFF inside the call, STOP 105 ms later, nothing else. */
    private fun assertStopAllSequence(t: Long) {
        rig.sched.advanceTo(t)
        val before = rig.sink.sent().size
        rig.ctl.stopAll(massageOff = true)
        assertEquals(listOf(t to stopHex, t to offHex), rig.sink.sent().drop(before), "STOP then massage off, inside the call")
        rig.sched.advanceTo(t + 60_000)
        val expected = listOf(t to stopHex, t to offHex, t + 105 to stopHex)
        assertEquals(expected, rig.sink.sent().drop(before), "then one STOP 105 ms later and nothing else")
        assertNull(rig.ctl.active)
    }

    private fun assertNoToggle() {
        assertFalse(rig.sink.attempts.any { it.hex == toggleHex }, "MASSAGE_TOGGLE must never be sent: ${rig.sink.attempts}")
    }

    @Test
    fun `AC-10 the all-massage-off frame is 05020200000000`() {
        assertEquals(offHex, Frames.ALL_MASSAGE_OFF.lowercase())
    }

    @Test
    fun `AC-10 stopAll with massageOff when idle sends STOP, ALL_MASSAGE_OFF, then STOP 105 ms later`() {
        assertStopAllSequence(1000)
        assertNoToggle()
    }

    @Test
    fun `AC-10 stopAll with massageOff while a motor is held stops it and turns massage off`() {
        rig.ctl.press(HEAD_UP)
        assertStopAllSequence(500)
        assertEquals(repeated(HEAD_UP, 0L..300L step 300), rig.sink.sent().take(2))
        assertNoToggle()
    }

    @Test
    fun `AC-10 stopAll with massageOff during a one-shot drops its pending STOP`() {
        rig.ctl.press(FLAT)
        assertStopAllSequence(50)
        assertEquals(frames(0L to FLAT), rig.sink.sent().take(1))
        assertNoToggle()
    }

    @Test
    fun `AC-10 stopAll with massageOff during a massage one-shot never toggles`() {
        rig.ctl.press(MASSAGE_TIMER)
        assertStopAllSequence(20)
        assertNoToggle()
    }

    @Test
    fun `AC-10 AC-41 stopAll with massageOff right after a release sends its sequence and nothing else`() {
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(400)
        rig.ctl.release(HEAD_UP)
        assertStopAllSequence(450)
    }

    @Test
    fun `AC-10 pressing PARAR twice keeps massage off and never toggles`() {
        assertStopAllSequence(1000)
        assertStopAllSequence(62_000)
        assertStopAllSequence(123_000)
        assertNoToggle()
    }

    @Test
    fun `AC-10 stopAll without massageOff behaves exactly like cancel`() {
        val scenarios: List<(BedController) -> Unit> = listOf(
            {},
            { it.press(HEAD_UP) },
            { it.press(FLAT) },
            { it.press(MASSAGE_TIMER) },
            { c -> c.press(HEAD_UP); c.release(HEAD_UP) },
        )
        scenarios.forEachIndexed { i, setup ->
            val a = Rig(Timing())
            val b = Rig(Timing())
            for (r in listOf(a, b)) {
                setup(r.ctl)
                r.sched.advanceTo(50)
            }
            a.ctl.stopAll(massageOff = false)
            b.ctl.cancel()
            a.sched.advanceTo(60_000)
            b.sched.advanceTo(60_000)
            assertEquals(b.sink.sent(), a.sink.sent(), "scenario $i: frames")
            assertEquals(b.events, a.events, "scenario $i: events")
            assertNull(a.ctl.active)
        }
    }

    @Test
    fun `AC-10 stopAll reports Stopped like cancel`() {
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(100)
        rig.ctl.stopAll(massageOff = true)
        rig.sched.advanceTo(1000)
        assertTrue(ControllerEvent.Stopped in rig.events, "events: ${rig.events}")
    }
}
