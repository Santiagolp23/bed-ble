package bed.core

import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.STOP
import org.junit.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * AC-42 (spec 011): while a motor is held, [HoldWatch] asks "is the screen on?" every 25 ms; the first check that
 * sees it off ends the hold (STOP, no motor frame after). It never checks while idle.
 * Hub v0.1.55: power button mid-hold gave STOP after ~0.6 s and 2 motor frames, waiting for Android's pause.
 */
class HoldWatchTest {
    private class Watched(var holding: Boolean = true, var screen: Boolean = true) {
        val sched = FakeScheduler()
        val screenChecks = mutableListOf<Long>()
        val offs = mutableListOf<Long>()
        val watch = HoldWatch(
            scheduler = sched,
            holding = { holding },
            screenOn = { screenChecks += sched.now(); screen },
            onScreenOff = { offs += sched.now() },
            periodMs = 25,
        )
    }

    @Test
    fun `AC-42 checks the screen every 25 ms while holding`() {
        val w = Watched()
        w.watch.onHoldStart()
        w.sched.advanceTo(1_000)
        assertTrue(w.screenChecks.size in 40..41, "checks in 1 s: ${w.screenChecks.size}")
        val gaps = w.screenChecks.zipWithNext { a, b -> b - a }
        assertTrue(gaps.all { it == 25L }, "gaps between checks: ${gaps.toSet()}")
        assertTrue(w.screenChecks.first() <= 25, "first check at ${w.screenChecks.first()}")
        assertEquals(emptyList(), w.offs)
    }

    @Test
    fun `AC-42 the default period is 25 ms`() {
        val sched = FakeScheduler()
        val checks = mutableListOf<Long>()
        val watch = HoldWatch(sched, holding = { true }, screenOn = { checks += sched.now(); true }, onScreenOff = {})
        watch.onHoldStart()
        sched.advanceTo(500)
        val gaps = checks.zipWithNext { a, b -> b - a }.toSet()
        assertEquals(setOf(25L), gaps)
    }

    @Test
    fun `AC-42 the first check that sees the screen off calls onScreenOff once and stops checking`() {
        val w = Watched()
        w.watch.onHoldStart()
        w.sched.advanceTo(310)
        w.screen = false
        w.sched.advanceTo(5_000)
        assertEquals(1, w.offs.size, "onScreenOff calls: ${w.offs}")
        assertTrue(w.offs.single() in 310..335, "seen off at ${w.offs.single()}, screen went off at 310")
        assertEquals(w.offs.single(), w.screenChecks.last(), "no check after the one that saw the screen off")
    }

    @Test
    fun `AC-42 never checks while not holding`() {
        val idle = Watched(holding = false)
        idle.sched.advanceTo(2_000)
        idle.watch.onHoldStart()
        idle.sched.advanceTo(4_000)
        assertEquals(emptyList(), idle.screenChecks, "checked while idle")
        assertEquals(emptyList(), idle.offs)
    }

    @Test
    fun `AC-42 stops checking when the hold ends`() {
        val w = Watched()
        w.watch.onHoldStart()
        w.sched.advanceTo(500)
        w.holding = false
        val checksAtEnd = w.screenChecks.size
        w.screen = false
        w.sched.advanceTo(10_000)
        assertEquals(checksAtEnd, w.screenChecks.size, "checked after the hold ended: ${w.screenChecks.drop(checksAtEnd)}")
        assertEquals(emptyList(), w.offs, "screen off after the hold must not fire")
    }

    @Test
    fun `AC-42 a new hold start restarts the watch after a screen off`() {
        val w = Watched()
        w.watch.onHoldStart()
        w.sched.advanceTo(100)
        w.screen = false
        w.sched.advanceTo(1_000)
        assertEquals(1, w.offs.size)
        w.screen = true
        w.watch.onHoldStart()
        w.sched.advanceTo(1_500)
        assertTrue(w.screenChecks.count { it > 1_000 } in 20..21, "checks after restart: ${w.screenChecks.filter { it > 1_000 }}")
        w.screen = false
        w.sched.advanceTo(2_000)
        assertEquals(2, w.offs.size, "second screen off: ${w.offs}")
        assertTrue(w.offs[1] in 1_500..1_525, "seen off at ${w.offs[1]}")
    }

    @Test
    fun `AC-42 calling onHoldStart again does not double the checks`() {
        val w = Watched()
        w.watch.onHoldStart()
        w.sched.advanceTo(10)
        w.watch.onHoldStart()
        w.sched.advanceTo(310)
        w.watch.onHoldStart()
        w.sched.advanceTo(1_010)
        assertTrue(w.screenChecks.size in 40..41, "checks in ~1 s: ${w.screenChecks.size}")
        assertEquals(w.screenChecks.size, w.screenChecks.toSet().size, "two checks at the same time")
        w.screen = false
        w.sched.advanceTo(2_000)
        assertEquals(1, w.offs.size, "onScreenOff calls: ${w.offs}")
    }

    /** A controller with the watch wired as the app does: hold = motor active, screen off = cancel. */
    private class Wired(seed: Int) {
        val rnd = Random(seed)
        val rig = Rig(Timing())
        var screenOffAt = Long.MAX_VALUE
        val watch = HoldWatch(
            scheduler = rig.sched,
            holding = { rig.ctl.active?.kind == Kind.MOTOR },
            screenOn = { rig.sched.now() < screenOffAt },
            onScreenOff = rig.ctl::cancel,
        )

        fun press(cmd: BedCommand) {
            rig.ctl.press(cmd)
            watch.onHoldStart()
        }
    }

    @Test
    fun `AC-42 wired to the controller, screen off mid-hold gives STOP within 25 ms and no motor frame after`() {
        val stopHex = STOP.hex.lowercase()
        for (seed in 0 until 200) {
            val w = Wired(seed)
            val cmd = MOTORS[w.rnd.nextInt(MOTORS.size)]
            w.rig.sched.advanceTo(w.rnd.nextLong(0, 1_000))
            w.press(cmd)
            w.screenOffAt = w.rig.sched.now() + w.rnd.nextLong(1, 20_000)
            w.rig.sched.advanceTo(w.screenOffAt)
            w.rig.sched.advanceBy(70_000)
            val sent = w.rig.sink.sent()
            val stops = sent.withIndex().filter { it.value.second == stopHex && it.value.first >= w.screenOffAt }
            assertEquals(1, stops.size, "seed $seed: STOPs after screen off at ${w.screenOffAt}: $stops")
            val (index, stop) = stops.single()
            assertTrue(stop.first - w.screenOffAt <= 25, "seed $seed: STOP ${stop.first - w.screenOffAt} ms after screen off")
            assertEquals(emptyList(), sent.drop(index + 1), "seed $seed: frames after the STOP")
            assertEquals(null, w.rig.ctl.active, "seed $seed")
        }
    }

    @Test
    fun `AC-42 wired to the controller, a released hold is not cancelled later by the screen going off`() {
        val w = Wired(0)
        w.press(HEAD_UP)
        w.rig.sched.advanceTo(700)
        w.rig.ctl.release(HEAD_UP)
        val before = w.rig.sink.sent().size
        w.screenOffAt = 800
        w.rig.sched.advanceTo(10_000)
        assertEquals(emptyList(), w.rig.sink.sent().drop(before), "the watch kept running after the release")
    }
}
