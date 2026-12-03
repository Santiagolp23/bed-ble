package bed.core

import bed.core.BedCommand.FOOT_DOWN
import bed.core.BedCommand.HEAD_DOWN
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.STOP
import bed.core.BedCommand.TILT_UP
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Spec 013 AC-54 / AC-55 / A-35 / AC-56 / AC-58: two motor keys held at once in [BedController]. */
class MultiHoldControllerTest {
    private lateinit var rig: Rig
    private val stopHex = STOP.hex.lowercase()
    private val hu = HEAD_UP.hex.lowercase()

    @Before
    fun setUp() {
        rig = Rig(Timing())
    }

    private fun hexesAfter(t: Long) = rig.sink.sentAfter(t).map { it.second }

    /** Holds [a] from 0, adds [b] at [addAt]. */
    private fun twoHeld(a: BedCommand, b: BedCommand, addAt: Long = 400, r: Rig = rig) {
        r.ctl.press(a)
        r.sched.advanceTo(addAt)
        r.ctl.add(b)
    }

    @Test
    fun `AC-54 HEAD_UP plus FOOT_DOWN sends 09 at once and every 300 ms from it`() {
        twoHeld(HEAD_UP, FOOT_DOWN)
        rig.sched.advanceTo(1500)
        val combined = motorHex(0x09)
        val expected = listOf(0L to hu, 300L to hu, 400L to combined, 700L to combined, 1000L to combined, 1300L to combined)
        assertEquals(expected, rig.sink.sent(), "no STOP between, cadence restarts at the add")
        assertEquals(setOf(HEAD_UP, FOOT_DOWN), rig.ctl.held)
    }

    @Test
    fun `AC-54 every pair of the table sends its byte while both are held`() {
        for ((a, b, byte) in MOVING_PAIRS) {
            for ((first, second) in listOf(a to b, b to a)) {
                val r = Rig(Timing())
                twoHeld(first, second, addAt = 100, r = r)
                r.sched.advanceTo(1100)
                val after = r.sink.sentAfter(99)
                assertEquals(listOf(100L, 400L, 700L, 1000L).map { it to motorHex(byte) }, after, "$first then $second")
                assertEquals(setOf(first, second), r.ctl.held, "$first then $second")
            }
        }
    }

    @Test
    fun `AC-54 add with no motor held is a press`() {
        rig.ctl.add(HEAD_UP)
        rig.sched.advanceTo(700)
        assertEquals(repeated(HEAD_UP, 0L..600L step 300), rig.sink.sent())
        assertEquals(setOf(HEAD_UP), rig.ctl.held)
        assertEquals(HEAD_UP, rig.ctl.active)
    }

    @Test
    fun `AC-54 add of the key already held changes nothing`() {
        rig.ctl.press(HEAD_UP)
        rig.sched.advanceTo(100)
        rig.ctl.add(HEAD_UP)
        rig.sched.advanceTo(700)
        assertEquals(repeated(HEAD_UP, 0L..600L step 300), rig.sink.sent())
        assertEquals(setOf(HEAD_UP), rig.ctl.held)
    }

    @Test
    fun `AC-54 held is the one key of a single hold and empty when idle or after a one-shot`() {
        assertEquals(emptySet(), rig.ctl.held)
        rig.ctl.press(HEAD_UP)
        assertEquals(setOf(HEAD_UP), rig.ctl.held)
        rig.ctl.release(HEAD_UP)
        assertEquals(emptySet(), rig.ctl.held)
        rig.ctl.press(BedCommand.FLAT)
        assertEquals(emptySet(), rig.ctl.held)
    }

    @Test
    fun `AC-54 press still pre-empts two held keys with STOP then the new key alone`() {
        twoHeld(HEAD_UP, FOOT_DOWN)
        rig.sched.advanceTo(500)
        rig.ctl.press(TILT_UP)
        rig.sched.advanceTo(1200)
        val after = hexesAfter(499)
        assertEquals(stopHex, after.first())
        assertTrue(after.drop(1).isNotEmpty() && after.drop(1).all { it == TILT_UP.hex.lowercase() }, "after: $after")
        assertEquals(setOf(TILT_UP), rig.ctl.held)
    }

    @Test
    fun `AC-55 opposite keys of one motor send one STOP at once and no motor frame while both are held`() {
        for ((a, b) in CANCEL_PAIRS) {
            val r = Rig(Timing())
            twoHeld(a, b, r = r)
            r.sched.advanceTo(5_000)
            assertEquals(listOf(400L to stopHex), r.sink.sentAfter(399), "$a+$b: one STOP at the add, nothing after")
            assertEquals(setOf(a, b), r.ctl.held, "$a+$b: the keys stay held")
        }
    }

    @Test
    fun `AC-55 ticks keep asking mayContinue while an opposite pair is held`() {
        var asks = 0
        var ok = true
        val r = Rig(Timing())
        val ctl = BedController(r.sink, r.sched, mayContinue = { asks++; ok })
        ctl.press(HEAD_UP)
        r.sched.advanceTo(400)
        ctl.add(HEAD_DOWN)
        val before = asks
        r.sched.advanceTo(2_000)
        assertTrue(asks > before, "no mayContinue check while the opposite pair is held")
        ok = false
        r.sched.advanceTo(3_000)
        assertEquals(emptySet(), ctl.held, "mayContinue false ends the opposite hold too")
        assertTrue(r.sink.sentAfter(399).none { isMotorFrame(it.second) }, "motor frame: ${r.sink.sentAfter(399)}")
    }

    @Test
    fun `A-35 releasing one of two opposite keys brings the other's motor back at once`() {
        twoHeld(HEAD_UP, HEAD_DOWN)
        rig.sched.advanceTo(1000)
        rig.ctl.release(HEAD_DOWN)
        assertEquals(listOf(1000L to hu), rig.sink.sentAfter(999), "HEAD_UP frame inside the release call")
        rig.sched.advanceTo(2000)
        val later = hexesAfter(999)
        assertTrue(later.size >= 4 && later.all { it == hu }, "HEAD_UP must keep repeating: $later")
        assertEquals(setOf(HEAD_UP), rig.ctl.held)
        assertTrue(ControllerEvent.Released(HEAD_DOWN) in rig.events, "events: ${rig.events}")
    }

    @Test
    fun `A-35 adding the opposite key again cancels again with one STOP`() {
        twoHeld(HEAD_UP, HEAD_DOWN)
        rig.sched.advanceTo(1000)
        rig.ctl.release(HEAD_DOWN)
        rig.sched.advanceTo(1500)
        rig.ctl.add(HEAD_DOWN)
        rig.sched.advanceTo(4000)
        assertEquals(listOf(1500L to stopHex), rig.sink.sentAfter(1499))
    }

    @Test
    fun `AC-56 releasing one of two sends the other key's frame in the same call and never the released one`() {
        for ((a, b, _) in MOVING_PAIRS) {
            for ((keep, drop) in listOf(a to b, b to a)) {
                for (phase in listOf(1L, 150L, 299L, 300L, 301L)) checkReleaseOne(keep, drop, phase)
            }
        }
    }

    private fun checkReleaseOne(keep: BedCommand, drop: BedCommand, phase: Long) {
        val r = Rig(Timing())
        twoHeld(keep, drop, addAt = 100, r = r)
        val at = 100 + phase
        r.sched.advanceTo(at)
        val before = r.sink.sent().size
        r.ctl.release(drop)
        val what = "$keep+$drop, release $drop at $at"
        assertEquals(listOf(at to keep.hex.lowercase()), r.sink.sent().drop(before), "$what: frame inside the call")
        assertEquals(setOf(keep), r.ctl.held, what)
        r.sched.advanceTo(at + 3_000)
        val later = r.sink.sent().drop(before)
        assertTrue(later.all { it.second == keep.hex.lowercase() }, "$what: only $keep after: $later")
        assertTrue(later.zipWithNext().all { (x, y) -> y.first - x.first <= 300 }, "$what: gaps over 300 ms: $later")
        assertTrue(ControllerEvent.Released(drop) in r.events, "$what: events ${r.events}")
    }

    @Test
    fun `AC-56 releasing the last key sends STOP at once and nothing after`() {
        twoHeld(HEAD_UP, FOOT_DOWN)
        rig.sched.advanceTo(800)
        rig.ctl.release(FOOT_DOWN)
        rig.sched.advanceTo(1250)
        val before = rig.sink.sent().size
        rig.ctl.release(HEAD_UP)
        assertEquals(listOf(1250L to stopHex), rig.sink.sent().drop(before), "STOP inside the call")
        rig.sched.advanceTo(70_000)
        assertEquals(listOf(1250L to stopHex), rig.sink.sent().drop(before))
        assertEquals(emptySet(), rig.ctl.held)
    }

    @Test
    fun `AC-56 releasing a key that is not held changes nothing`() {
        twoHeld(HEAD_UP, FOOT_DOWN)
        rig.sched.advanceTo(500)
        val before = rig.sink.sent().size
        rig.ctl.release(TILT_UP)
        assertEquals(before, rig.sink.sent().size)
        assertEquals(setOf(HEAD_UP, FOOT_DOWN), rig.ctl.held)
    }

    @Test
    fun `AC-58 add with two keys already held is cancel - STOP at once, nothing held, nothing after`() {
        twoHeld(HEAD_UP, FOOT_DOWN)
        rig.sched.advanceTo(900)
        val before = rig.sink.sent().size
        rig.ctl.add(TILT_UP)
        assertEquals(listOf(900L to stopHex), rig.sink.sent().drop(before))
        assertEquals(emptySet(), rig.ctl.held)
        rig.sched.advanceTo(70_000)
        assertEquals(listOf(900L to stopHex), rig.sink.sent().drop(before), "no motor frame after the third key")
    }

    @Test
    fun `AC-58 A-32 a third key on an opposite pair also cancels`() {
        twoHeld(HEAD_UP, HEAD_DOWN)
        rig.sched.advanceTo(900)
        rig.ctl.add(FOOT_DOWN)
        rig.sched.advanceTo(70_000)
        assertTrue(rig.sink.sentAfter(399).none { isMotorFrame(it.second) }, "sent: ${rig.sink.sentAfter(399)}")
        assertEquals(stopHex, rig.sink.sent().last().second)
        assertEquals(emptySet(), rig.ctl.held)
    }
}
