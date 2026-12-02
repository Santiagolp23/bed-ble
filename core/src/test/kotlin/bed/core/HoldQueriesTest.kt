package bed.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * AC-39 (spec 009): while a motor is held, a status query goes out at most once a second, 150 ms after a motor
 * frame (half-way to the next one), so positions update during the hold and the 300 ms frame cadence is untouched.
 */
class HoldQueriesTest {
    private val rig = Rig(Timing())
    private val queries = mutableListOf<Long>()
    private lateinit var ctl: BedController
    private val holdQueries = HoldQueries(rig.sched, holding = { ctl.active?.kind == Kind.MOTOR }) {
        queries += rig.sched.now()
        rig.sink.send(Frames.bytes(Frames.STATUS_QUERY))
    }

    init {
        ctl = BedController(rig.sink, rig.sched, Timing(), onMotorFrame = { holdQueries.onMotorFrame() })
    }

    @Test
    fun `AC-39 one query a second between frames, frames still every 300 ms`() {
        ctl.press(BedCommand.HEAD_UP)
        rig.sched.advanceTo(5_000)
        ctl.release(BedCommand.HEAD_UP)
        rig.sched.advanceTo(8_000)
        assertEquals(listOf(150L, 1_350L, 2_550L, 3_750L, 4_950L), queries)
        val motor = rig.sink.sent().filter { it.second == BedCommand.HEAD_UP.hex.lowercase() }.map { it.first }
        assertEquals((0L..4_800L step 300).toList(), motor, "motor frames must stay exactly every 300 ms")
    }

    @Test
    fun `AC-39 no query after the hold ends`() {
        ctl.press(BedCommand.HEAD_UP)
        rig.sched.advanceTo(1_210) // frame at 1200 schedules a query for 1350
        ctl.release(BedCommand.HEAD_UP)
        rig.sched.advanceTo(5_000)
        assertTrue(queries.none { it > 1_210 }, "query after release: $queries")
    }

}
