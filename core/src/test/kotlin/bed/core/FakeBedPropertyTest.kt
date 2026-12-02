package bed.core

import org.junit.Test
import kotlin.random.Random
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * INV-4: in FakeBed, for any frame sequence, no motor position changes more than 320 ms after the last frame of
 * that motor (or after a STOP), and positions stay in 0..100. Fixed seeds; time moves in 10 ms samples.
 * Presets move without motor frames, so the dead-man part runs on sequences without presets; the range part
 * runs with everything.
 */
class FakeBedPropertyTest {
    private val runs = 80
    private val sample = 10L
    private val others = listOf(
        BedCommand.LIGHT, BedCommand.MASSAGE_TOGGLE, BedCommand.MASSAGE_TIMER, BedCommand.MASSAGE_HEAD_UP,
        BedCommand.MASSAGE_MODE_NEXT,
    )

    private class Run(seed: Int, val presets: Boolean) {
        val rnd = Random(seed)
        val rig = SimRig()
        val log = mutableListOf<String>()
        val lastFrame = mutableMapOf<Axis, Pair<Long, Int>>() // (time, order) of the last frame moving the axis
        var lastStop = -1L to -1 // (time, order) of the last STOP
        var order = 0
        var changes = 0
    }

    private fun send(run: Run, cmd: BedCommand) {
        run.rig.send(cmd)
        val stamp = run.rig.now to run.order++
        MOTOR_AXES[cmd]?.first?.forEach { run.lastFrame[it] = stamp }
        if (cmd == BedCommand.STOP) run.lastStop = stamp
    }

    /** Moves time by [ms] in 10 ms samples, checking every sample. */
    private fun advance(run: Run, ms: Long) {
        val end = run.rig.now + ms
        while (run.rig.now < end) {
            val before = run.rig.pos()
            run.rig.waitMs(sample)
            check(run, before, run.rig.pos())
        }
    }

    private fun check(run: Run, before: Pos, after: Pos) {
        val t = run.rig.now
        for (axis in Axis.entries) {
            val v = after.of(axis)
            assertTrue(v in 0.0..100.0, "$axis = $v at $t")
            if (run.presets || v == before.of(axis)) continue
            run.changes++
            // The change happened in (t - 10, t]: something moved it no later than 320 ms after its last frame.
            val last = run.lastFrame[axis] ?: fail("$axis moved at $t without any frame for it")
            assertTrue(t - sample - last.first < 320, "$axis moved at $t, last frame for it at ${last.first}")
            val stoppedBefore = run.lastStop.second > last.second && run.lastStop.first <= t - sample
            assertTrue(!stoppedBefore, "$axis moved at $t after STOP at ${run.lastStop.first}")
        }
    }

    private fun pick(run: Run): BedCommand {
        val pool = MOTOR_AXES.keys.toList() + BedCommand.STOP + others + (if (run.presets) PRESETS else emptyList())
        return pool[run.rnd.nextInt(pool.size)]
    }

    private fun step(run: Run) {
        when (run.rnd.nextInt(6)) {
            0, 1 -> pick(run).let { run.log += "send($it)"; send(run, it) }
            2 -> {
                val cmd = MOTOR_AXES.keys.random(run.rnd)
                val ms = run.rnd.nextLong(1, 36) * 1000
                val period = 10 * run.rnd.nextLong(20, 33)
                run.log += "hold($cmd, $ms, $period)"
                val end = run.rig.now + ms
                while (run.rig.now < end) {
                    send(run, cmd)
                    advance(run, period)
                }
            }
            3 -> run.log.add("query").also { run.rig.sendHex(Frames.STATUS_QUERY) }
            else -> (10 * run.rnd.nextLong(1, 100)).let { run.log += "wait($it)"; advance(run, it) }
        }
    }

    private fun exercise(presets: Boolean): Int {
        var changes = 0
        for (seed in 0 until runs) {
            val run = Run(seed, presets)
            try {
                repeat(1 + run.rnd.nextInt(25)) { step(run) }
                advance(run, 2000)
            } catch (e: Throwable) {
                fail("seed $seed: ${e.message}\nops: ${run.log.joinToString("; ")}", e)
            }
            changes += run.changes
        }
        return changes
    }

    @Test
    fun `INV-4 no motor moves more than 320 ms after its last frame or after a STOP`() {
        val changes = exercise(presets = false)
        assertTrue(changes > 1000, "the generator barely moved the motors: $changes changes")
    }

    @Test
    fun `INV-4 positions stay in 0 to 100 for any frame sequence, presets included`() {
        exercise(presets = true)
    }
}
