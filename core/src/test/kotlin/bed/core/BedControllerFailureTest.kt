package bed.core

import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.STOP
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** AC-8 (send failure) and AC-9 (link lost). */
class BedControllerFailureTest {
    private lateinit var rig: Rig
    private val stopHex = STOP.hex.lowercase()

    @Before
    fun setUp() {
        rig = Rig(Timing())
    }

    private fun sendFailures() = rig.events.filterIsInstance<ControllerEvent.SendFailed>()

    @Test
    fun `AC-8 a failed repeat attempts one STOP and schedules nothing more`() {
        rig.sink.failWhen = { index, _ -> index == 2 } // the frame at t=600
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(60_000)
        val attempts = rig.sink.attempts.map { Triple(it.t, it.hex, it.ok) }
        val head = HEAD_UP.hex.lowercase()
        val expected = listOf(
            Triple(0L, head, true),
            Triple(300L, head, true),
            Triple(600L, head, false),
            Triple(600L, stopHex, true),
        )
        assertEquals(expected, attempts, "nothing may be sent after the STOP attempt (checked up to t=60000)")
        assertNull(rig.ctl.active)
    }

    @Test
    fun `AC-8 a failed send emits SendFailed with the error`() {
        rig.sink.failWhen = { index, _ -> index == 2 }
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(5000)
        val failures = sendFailures()
        assertEquals(1, failures.size, "events: ${rig.events}")
        assertSame(rig.sink.thrown.single(), failures.single().error)
    }

    @Test
    fun `AC-8 a failing STOP attempt is swallowed`() {
        rig.sink.failWhen = { index, _ -> index >= 2 } // the link is dead from t=600 on
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(60_000) // must not throw
        val after = rig.sink.attempts.drop(2)
        assertEquals(listOf(600L to HEAD_UP.hex.lowercase(), 600L to stopHex), after.map { it.t to it.hex })
        assertTrue(sendFailures().isNotEmpty(), "events: ${rig.events}")
        assertNull(rig.ctl.active)
    }

    @Test
    fun `AC-8 a failed first frame attempts one STOP and schedules nothing`() {
        rig.sink.failWhen = { index, _ -> index == 0 }
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(60_000)
        val attempts = rig.sink.attempts.map { Triple(it.t, it.hex, it.ok) }
        assertEquals(listOf(Triple(0L, HEAD_UP.hex.lowercase(), false), Triple(0L, stopHex, true)), attempts)
        assertEquals(1, sendFailures().size)
        assertNull(rig.ctl.active)
    }

    @Test
    fun `AC-9 link lost while holding sends nothing more`() {
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(500)
        val before = rig.sink.attempts.size
        rig.ctl.linkLost()
        assertNull(rig.ctl.active)
        rig.sched.advanceTo(60_000)
        assertEquals(before, rig.sink.attempts.size, "sent after linkLost: ${rig.sink.attempts.drop(before)}")
    }

    @Test
    fun `AC-9 release after link lost sends nothing`() {
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(500)
        rig.ctl.linkLost()
        val before = rig.sink.attempts.size
        rig.sched.advanceTo(800)
        rig.ctl.release(HEAD_UP)
        rig.sched.advanceTo(60_000)
        assertEquals(before, rig.sink.attempts.size)
        assertNull(rig.ctl.active)
    }
}
