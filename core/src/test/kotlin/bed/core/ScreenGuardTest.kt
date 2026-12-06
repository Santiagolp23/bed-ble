package bed.core

import bed.core.BedCommand.HEAD_UP
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * AC-42: the controller checks the screen right before each motor frame, so no frame goes out once the screen is off,
 * even if the screen goes off just before a frame is due (between two HoldWatch checks). Hub v0.1.55: 2 frames after
 * the power button.
 */
class ScreenGuardTest {
    @Test
    fun `AC-42 no motor frame once the screen is off, STOP instead`() {
        var screenOn = true
        val sched = FakeScheduler()
        val sink = RecordingSink { sched.now() }
        val ctl = BedController(sink, sched, mayContinue = { screenOn })
        ctl.press(HEAD_UP)
        sched.advanceTo(899) // frames at 0, 300, 600
        screenOn = false
        sched.advanceTo(5_000)
        val after = sink.attempts.filter { it.t >= 899 }.map { it.hex }
        assertEquals(listOf(BedCommand.STOP.hex.lowercase()), after.map { it.lowercase() }, "only a STOP after the screen went off")
        assertEquals(900L, sink.attempts.last().t, "STOP at the frame that was due")
        assertTrue(ctl.active == null)
    }
}
