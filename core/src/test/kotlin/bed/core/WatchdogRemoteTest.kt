package bed.core

import bed.core.BedCommand.FOOT_UP
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.STOP
import bed.core.TouchAction.POINTER_UP
import bed.core.TouchAction.UP
import org.junit.Test
import kotlin.test.assertEquals

/** AC-79 (spec 018): a finger that vanished without its end reaching the controller is noticed at the next 300 ms tick. */
class WatchdogRemoteTest {
    private val pastTheCap = 70_000L

    @Test
    fun `AC-79 finger gone with no end reported - STOP at the next tick and no motor frame`() {
        val rig = SilentRig()
        rig.endsLost = true
        rig.at(0) { hold(0, HEAD_UP) }
        rig.at(700) { touch(UP, 0) }
        val expected = frames(0L to HEAD_UP, 300L to HEAD_UP, 600L to HEAD_UP, 900L to STOP)
        assertEquals(expected, rig.run(pastTheCap).sent)
    }

    @Test
    fun `AC-79 two keys held and either finger gone - STOP at the next tick for both`() {
        val both = motorHex(0x05)
        for (gone in listOf(0, 1)) {
            val rig = SilentRig()
            rig.endsLost = true
            rig.at(0) { hold(0, HEAD_UP) }
            rig.at(100) { hold(1, FOOT_UP) } // the 300 ms cadence restarts here
            rig.at(450) { touch(POINTER_UP, gone) }
            val expected = listOf(0L to HEAD_UP.lower(), 100L to both, 400L to both, 700L to STOP_HEX)
            assertEquals(expected, rig.run(pastTheCap).sent, "finger $gone gone")
        }
    }
}
