package bed.core

import bed.core.BedCommand.FOOT_UP
import bed.core.BedCommand.HEAD_UP
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * AC-43 (spec 011), disconnect: after `linkLost` mid-hold nothing more is sent, ever: no repeat, no cap STOP,
 * no release STOP, and the screen watch (AC-42) does not fire a STOP on a dead link either.
 */
class HoldEndTest {
    private val rig = Rig(Timing())
    private var screen = true
    private val watch = HoldWatch(
        scheduler = rig.sched,
        holding = { rig.ctl.active?.kind == Kind.MOTOR },
        screenOn = { screen },
        onScreenOff = rig.ctl::cancel,
    )

    private fun hold(cmd: BedCommand) {
        rig.ctl.press(cmd)
        watch.onHoldStart()
    }

    @Test
    fun `AC-43 after linkLost mid-hold nothing more is sent, ever`() {
        hold(HEAD_UP)
        rig.sched.advanceTo(1_150)
        val before = rig.sink.attempts.size
        rig.ctl.linkLost()
        assertNull(rig.ctl.active)
        rig.sched.advanceTo(71_150)
        assertEquals(emptyList(), rig.sink.attempts.drop(before), "sent after linkLost")
    }

    @Test
    fun `AC-43 after linkLost a late release or the screen going off sends nothing`() {
        hold(FOOT_UP)
        rig.sched.advanceTo(400)
        val before = rig.sink.attempts.size
        rig.ctl.linkLost()
        rig.sched.advanceTo(450)
        rig.ctl.release(FOOT_UP)
        screen = false
        rig.sched.advanceTo(70_450)
        assertEquals(emptyList(), rig.sink.attempts.drop(before), "sent after linkLost")
    }
}
