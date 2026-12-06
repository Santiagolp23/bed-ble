package bed.core

import org.junit.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * INV-5 (spec 011): random press / release / cancel / screen-off / time sequences (fixed seeds, 400 runs), with
 * [HoldWatch] wired as the app does. No motor frame is sent after the end of its hold (release of the active motor,
 * cancel, the first check that sees the screen off), and a STOP goes out at that end (screen off: within the
 * watch period, since the end is the check that sees it).
 */
class HoldEndPropertyTest {
    private val runs = 400
    private val periodMs = 25L
    private val stopHex by lazy { BedCommand.STOP.hex.lowercase() }
    private val motorHexes by lazy { MOTORS.map { it.hex.lowercase() }.toSet() }

    private inner class Run(seed: Int) {
        val rnd = Random(seed)
        val rig = Rig(Timing())
        var screen = true
        val log = mutableListOf<String>()

        /**
         * In the order they happened: (index into sink.attempts, true = motor press / false = end of a hold).
         * After an end, no motor frame may follow until the next motor press.
         */
        val marks = mutableListOf<Pair<Int, Boolean>>()
        val watch = HoldWatch(
            scheduler = rig.sched,
            holding = { rig.ctl.active?.kind == Kind.MOTOR },
            screenOn = { screen },
            onScreenOff = rig.ctl::cancel,
            periodMs = periodMs,
        )

        val motorHeld: Boolean get() = rig.ctl.active?.kind == Kind.MOTOR
        val now: Long get() = rig.sched.now()
        val size: Int get() = rig.sink.attempts.size
    }

    @Test
    fun `INV-5 no motor frame after the end of a hold, and STOP at that end`() {
        for (seed in 0 until runs) {
            val run = Run(seed)
            try {
                repeat(1 + run.rnd.nextInt(60)) { step(run) }
                run.rig.sched.advanceBy(70_000)
                checkNoMotorAfterEnd(run)
            } catch (e: AssertionError) {
                fail("seed $seed: ${e.message}\nops: ${run.log.joinToString("; ")}")
            }
        }
    }

    @Test
    fun `INV-5 the generator exercises every operation and every kind of end`() {
        val seen = mutableSetOf<String>()
        for (seed in 0 until runs) {
            val run = Run(seed)
            repeat(1 + run.rnd.nextInt(60)) { step(run) }
            seen += run.log.map { it.substringBefore('(') }
        }
        val expected = setOf("press", "release", "releaseEnd", "cancel", "cancelEnd", "screenOff", "screenOffEnd", "wait")
        assertEquals(expected, seen)
    }

    private fun step(run: Run) {
        val roll = run.rnd.nextInt(100)
        when {
            roll < 30 -> press(run)
            roll < 50 -> release(run)
            roll < 58 -> cancel(run)
            roll < 70 -> screenOff(run)
            else -> {
                val ms = if (run.rnd.nextInt(10) == 0) run.rnd.nextLong(65_000) else run.rnd.nextLong(1_500)
                run.log += "wait($ms)"
                run.rig.sched.advanceBy(ms)
            }
        }
    }

    private fun press(run: Run) {
        val pool = if (run.rnd.nextInt(4) == 0) BedCommand.entries else MOTORS
        val cmd = pool[run.rnd.nextInt(pool.size)]
        run.log += "press(${cmd.name})"
        if (cmd.kind == Kind.MOTOR) run.marks += run.size to true
        run.rig.ctl.press(cmd)
        if (cmd.kind == Kind.MOTOR) run.watch.onHoldStart()
    }

    private fun release(run: Run) {
        val active = run.rig.ctl.active
        val cmd = if (active != null && run.rnd.nextInt(3) > 0) active else BedCommand.entries[run.rnd.nextInt(BedCommand.entries.size)]
        val ends = cmd == active && active.kind == Kind.MOTOR
        run.log += if (ends) "releaseEnd(${cmd.name})" else "release(${cmd.name})"
        val before = run.size
        run.rig.ctl.release(cmd)
        if (ends) assertStopInsideCall(run, before, "release of ${cmd.name}")
    }

    private fun cancel(run: Run) {
        val ends = run.motorHeld
        run.log += if (ends) "cancelEnd" else "cancel"
        val before = run.size
        run.rig.ctl.cancel()
        assertStopInsideCall(run, before, "cancel")
    }

    /** The screen goes off now, stays off for a while, then the user wakes the phone. */
    private fun screenOff(run: Run) {
        val ends = run.motorHeld
        val offAt = run.now
        val offFor = run.rnd.nextLong(periodMs, 3 * periodMs + 1)
        run.log += if (ends) "screenOffEnd($offFor)" else "screenOff($offFor)"
        val before = run.size
        run.screen = false
        run.rig.sched.advanceBy(offFor)
        run.screen = true
        if (!ends) return
        val sinceOff = run.rig.sink.attempts.withIndex().drop(before).filter { it.value.ok }
        val stop = sinceOff.firstOrNull { it.value.hex == stopHex }
        assertTrue(stop != null, "screen off at $offAt during a hold: no STOP within $offFor ms")
        assertTrue(stop.value.t - offAt <= periodMs, "screen off at $offAt: STOP ${stop.value.t - offAt} ms later")
        run.marks += stop.index + 1 to false
        assertTrue(!run.motorHeld, "still holding after the screen was seen off")
    }

    private fun assertStopInsideCall(run: Run, before: Int, what: String) {
        val inCall = run.rig.sink.attempts.drop(before).filter { it.ok }.map { it.t to it.hex }
        assertEquals(listOf(run.now to stopHex), inCall, "$what at ${run.now}: STOP inside the call")
        run.marks += run.size to false
    }

    /** Walks every frame: after an end and before the next motor press, no motor frame. */
    private fun checkNoMotorAfterEnd(run: Run) {
        val marks = run.marks
        var allowed = false
        var m = 0
        run.rig.sink.attempts.forEachIndexed { i, s ->
            while (m < marks.size && marks[m].first <= i) allowed = marks[m++].second
            if (s.ok && s.hex in motorHexes) assertTrue(allowed, "motor frame at t=${s.t} (attempt $i) after its hold ended")
        }
    }
}
