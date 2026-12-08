package bed.core

import bed.core.BedCommand.FOOT_UP
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.STOP
import bed.core.TouchAction.CANCEL
import bed.core.TouchAction.DOWN
import bed.core.TouchAction.POINTER_DOWN
import bed.core.TouchAction.POINTER_UP
import bed.core.TouchAction.UP
import org.junit.Test
import kotlin.test.assertEquals

/** AC-80 (spec 018): the raw touch stream alone ends a hold at once, with no `release` or `stop` from the screen. */
class RawTouchEndTest {
    /** One hold of HEAD_UP from [from], cut 410 ms later by [cut]; afterwards no finger is left down. */
    private fun SilentRig.cutHold(from: Long, cut: SilentRig.() -> Unit, after: SilentRig.() -> Unit) {
        at(from) { hold(0, HEAD_UP) }
        at(from + 410, cut)
        at(from + 500, after)
    }

    /** The hold is cut twice in a row: the second cut must work like the first. */
    private fun assertStopsTwice(after: SilentRig.() -> Unit = {}, cut: SilentRig.() -> Unit) {
        val rig = SilentRig()
        rig.cutHold(0, cut, after)
        rig.cutHold(1_000, cut, after)
        val expected = frames(
            0L to HEAD_UP, 300L to HEAD_UP, 410L to STOP,
            1_000L to HEAD_UP, 1_300L to HEAD_UP, 1_410L to STOP,
        )
        assertEquals(expected, rig.run(5_000).sent)
    }

    @Test
    fun `AC-80 the lift stops at once, twice in a row`() = assertStopsTwice { touch(UP, 0) }

    @Test
    fun `AC-80 a cancel stops at once, twice in a row`() = assertStopsTwice { touch(CANCEL, 0) }

    @Test
    fun `AC-80 a second finger elsewhere stops at once, twice in a row`() =
        assertStopsTwice(after = { touch(POINTER_UP, 1); touch(UP, 0) }) { touch(POINTER_DOWN, 1) }

    @Test
    fun `AC-80 a new gesture with the same finger id stops at once, twice in a row`() =
        assertStopsTwice(after = { touch(UP, 0) }) { touch(DOWN, 0) }

    @Test
    fun `AC-80 one cancel of two held keys sends one STOP, twice in a row`() {
        val both = motorHex(0x05)
        val rig = SilentRig()
        for (from in listOf(0L, 1_000L)) {
            rig.at(from) { hold(0, HEAD_UP) }
            rig.at(from + 100) { hold(1, FOOT_UP) }
            rig.at(from + 250) { touch(CANCEL, 0) }
        }
        val expected = listOf(0L, 1_000L).flatMap {
            listOf(it to HEAD_UP.lower(), it + 100 to both, it + 250 to STOP_HEX)
        }
        assertEquals(expected, rig.run(5_000).sent)
    }
}
