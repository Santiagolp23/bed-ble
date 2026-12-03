package bed.core

import org.junit.Test
import kotlin.test.assertEquals

/**
 * AC-40 (hub v0.1.52, bug 1): after a STOP the shown position stayed on the last periodic value for 0.5-1.6 s and
 * then jumped (49 -> 52). A status query must follow every STOP (release, cap, cancel, PARAR) by ~200 ms.
 */
class StopQueryTest {
    private val rig = Rig(Timing())
    private val queries = mutableListOf<Long>()
    private lateinit var ctl: BedController
    private val q = HoldQueries(rig.sched, holding = { ctl.active?.kind == Kind.MOTOR }) { queries += rig.sched.now() }

    init {
        ctl = BedController(rig.sink, rig.sched, Timing(), onMotorFrame = { q.onMotorFrame() }, onStopSent = { q.onStop() })
    }

    @Test
    fun `AC-40 AC-41 a query 200 ms after the release STOP, which goes out at the release`() {
        ctl.press(BedCommand.HEAD_UP)
        rig.sched.advanceTo(1_000)
        ctl.release(BedCommand.HEAD_UP) // STOP at 1000 (AC-41: no release delay)
        rig.sched.advanceTo(3_000)
        assertEquals(1_200L, queries.last())
    }

    @Test
    fun `AC-40 a query after the cap STOP and after cancel`() {
        ctl.press(BedCommand.FOOT_UP)
        rig.sched.advanceTo(61_000) // cap STOP at 60 000
        assertEquals(60_200L, queries.last())
        ctl.press(BedCommand.FOOT_DOWN)
        rig.sched.advanceTo(62_000)
        ctl.cancel() // STOP at 62 000
        rig.sched.advanceTo(63_000)
        assertEquals(62_200L, queries.last())
    }

    @Test
    fun `AC-40 several STOPs close together give one query`() {
        ctl.cancel(); ctl.cancel(); ctl.cancel()
        rig.sched.advanceTo(1_000)
        assertEquals(listOf(200L), queries)
    }
}
