package bed.core

import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.LIGHT
import bed.core.BedCommand.STOP
import bed.core.TouchAction.UP
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** AC-81 (spec 018): the screen going off between two frames stops the bed; the 25 ms checks live only as long as the hold. */
class ScreenOffRemoteTest {
    @Test
    fun `AC-81 screen off between two frames - STOP within 25 ms and nothing more`() {
        for (off in listOf(301L, 310L, 324L, 326L, 470L, 570L)) { // the next motor frame is due at 600
            val rig = SilentRig()
            rig.at(0) { hold(0, HEAD_UP) }
            rig.at(off) { screenOn = false }
            rig.run(5_000)
            assertEquals(listOf(HEAD_UP, HEAD_UP, STOP).map { it.lower() }, rig.sent.map { it.second }, "off at $off")
            assertTrue(rig.sent.last().first in off..off + 25, "off at $off: ${rig.sent}")
        }
    }

    @Test
    fun `AC-81 no timer is left running once the key is lifted`() {
        val rig = SilentRig()
        rig.at(0) { hold(0, HEAD_UP) }
        rig.at(410) { touch(UP, 0) }
        rig.run(5_000)
        // The check already waiting at the lift may still run once, to find that the hold is over.
        assertEquals(emptyList(), rig.timersRun.filter { it > 410 + 25 })
    }

    @Test
    fun `AC-81 no timer is left running once the screen is off`() {
        val rig = SilentRig()
        rig.at(0) { hold(0, HEAD_UP) }
        rig.at(410) { screenOn = false }
        rig.run(5_000)
        assertEquals(emptyList(), rig.timersRun.filter { it > 410 + 25 })
    }

    @Test
    fun `AC-81 screen off after the hold sends nothing`() {
        val rig = SilentRig()
        rig.at(0) { hold(0, HEAD_UP) }
        rig.at(410) { touch(UP, 0) }
        rig.at(1_000) { screenOn = false }
        assertEquals(frames(0L to HEAD_UP, 300L to HEAD_UP, 410L to STOP), rig.run(5_000).sent)
    }

    @Test
    fun `AC-81 a key that is not a motor starts no checks`() {
        val rig = SilentRig()
        rig.at(0) { remote.press(LIGHT) }
        rig.run(5_000)
        assertEquals(frames(0L to LIGHT, 105L to STOP), rig.sent)
        assertEquals(listOf(105L), rig.timersRun, "only the light's own STOP")
    }
}
