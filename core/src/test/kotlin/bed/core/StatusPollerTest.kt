package bed.core

import bed.core.BedCommand.FLAT
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.MASSAGE_TOGGLE
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** AC-12: status queries every 2 s and 300 ms after a massage command, never while the controller is busy. */
class StatusPollerTest {
    private lateinit var sched: FakeScheduler
    private var busy = false
    private val queries = mutableListOf<Long>()
    private val busyAtQuery = mutableListOf<Boolean>()
    private lateinit var poller: StatusPoller

    @Before
    fun setUp() {
        sched = FakeScheduler()
        busy = false
        queries.clear()
        busyAtQuery.clear()
        poller = StatusPoller(sched, busy = { busy }, sendQuery = {
            queries += sched.now()
            busyAtQuery += busy
        })
    }

    /** Periodic ticks are anchored at [start]: start + k * 2000. */
    private fun periodic(start: Long, until: Long) = queries.filter { it in start..until && (it - start) % 2000 == 0L }

    @Test
    fun `AC-12 the status query frame is 00b0`() {
        assertEquals("00b0", Frames.STATUS_QUERY.lowercase())
    }

    @Test
    fun `AC-12 polling sends a query every 2000 ms`() {
        poller.start()
        sched.advanceTo(10_000)
        assertTrue(queries.size >= 5, "queries: $queries")
        assertTrue(queries.first() <= 2000, "first query within one period: $queries")
        assertTrue(queries.zipWithNext().all { (a, b) -> b - a == 2000L }, "2000 ms apart: $queries")
    }

    @Test
    fun `AC-12 one query 300 ms after a massage command`() {
        sched.advanceTo(100)
        poller.start()
        sched.advanceTo(500)
        val before = queries.toList()
        poller.afterMassageCommand()
        sched.advanceTo(1900)
        assertEquals(before + 800L, queries.toList(), "exactly one extra query at +300 ms")
    }

    @Test
    fun `AC-12 no query is sent while the controller is busy`() {
        poller.start()
        sched.advanceTo(1500)
        busy = true
        poller.afterMassageCommand()
        sched.advanceTo(2500)
        assertFalse(busyAtQuery.any { it }, "a query went out while busy: $queries")
        assertTrue(queries.none { it in 1500..2500 }, "queries: $queries")
    }

    @Test
    fun `AC-12 a skipped query waits for the next tick`() {
        poller.start()
        sched.advanceTo(1500)
        busy = true
        sched.advanceTo(2500)
        busy = false
        sched.advanceTo(3999)
        assertTrue(queries.none { it in 1500..3999 }, "no catch-up query before the next tick: $queries")
        sched.advanceTo(4000)
        assertEquals(4000L, queries.last(), "next tick sends it: $queries")
    }

    @Test
    fun `AC-12 a skipped after-command query waits for the next periodic tick`() {
        poller.start()
        sched.advanceTo(2100)
        busy = true
        poller.afterMassageCommand()
        sched.advanceTo(2450)
        busy = false
        sched.advanceTo(3999)
        assertTrue(queries.none { it in 2100..3999 }, "queries: $queries")
        sched.advanceTo(4000)
        assertEquals(4000L, queries.last())
    }

    @Test
    fun `AC-12 stop ends polling and drops pending queries`() {
        poller.start()
        sched.advanceTo(1000)
        poller.afterMassageCommand()
        sched.advanceTo(1100)
        val before = queries.toList()
        poller.stop()
        sched.advanceTo(20_000)
        assertEquals(before, queries.toList())
    }

    @Test
    fun `AC-12 polling can restart after stop`() {
        poller.start()
        sched.advanceTo(3000)
        poller.stop()
        sched.advanceTo(5000)
        poller.start()
        sched.advanceTo(15_000)
        assertTrue(periodic(5000, 15_000).size >= 5, "queries: $queries")
    }

    @Test
    fun `AC-12 controller busy while a motor is held or its release STOP is pending`() {
        val rig = Rig(Timing())
        assertFalse(rig.ctl.busy)
        rig.ctl.press(HEAD_UP)
        assertTrue(rig.ctl.busy)
        rig.sched.advanceTo(400)
        rig.ctl.release(HEAD_UP)
        assertTrue(rig.ctl.busy, "release STOP pending")
        rig.sched.advanceTo(599)
        assertTrue(rig.ctl.busy)
        rig.sched.advanceTo(600)
        assertFalse(rig.ctl.busy)
    }

    @Test
    fun `AC-12 controller busy during a one-shot until its STOP`() {
        val rig = Rig(Timing())
        rig.ctl.press(FLAT)
        assertTrue(rig.ctl.busy)
        rig.sched.advanceTo(104)
        assertTrue(rig.ctl.busy)
        rig.sched.advanceTo(105)
        assertFalse(rig.ctl.busy)
    }

    @Test
    fun `AC-12 controller busy while the PARAR STOP is owed, idle after cancel`() {
        val rig = Rig(Timing())
        rig.ctl.stopAll(massageOff = true)
        assertTrue(rig.ctl.busy)
        rig.sched.advanceTo(105)
        assertFalse(rig.ctl.busy)
        rig.ctl.press(HEAD_UP)
        rig.ctl.cancel()
        assertFalse(rig.ctl.busy)
    }

    @Test
    fun `AC-12 wired to a controller, queries never interleave with a hold or one-shot`() {
        val rig = Rig(Timing())
        val sent = mutableListOf<Pair<Long, Boolean>>()
        val p = StatusPoller(rig.sched, busy = { rig.ctl.busy }, sendQuery = { sent += rig.sched.now() to rig.ctl.busy })
        rig.ctl.press(HEAD_UP)
        p.start()
        rig.sched.advanceTo(4500)
        rig.ctl.release(HEAD_UP)
        rig.sched.advanceTo(5000)
        rig.ctl.press(MASSAGE_TOGGLE)
        p.afterMassageCommand()
        rig.sched.advanceTo(9000)
        assertTrue(sent.none { it.second }, "query while busy: $sent")
        assertTrue(sent.any { it.first == 5300L }, "after-command query at 5300: $sent")
        assertTrue(sent.none { it.first < 4700 }, "nothing during the hold: $sent")
    }
}
