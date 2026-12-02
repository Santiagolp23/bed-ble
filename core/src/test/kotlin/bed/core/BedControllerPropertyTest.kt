package bed.core

import org.junit.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * INV-1: random press/release/cancel/linkLost/time sequences (fixed seeds, 300+ runs).
 * (a) motor frames of two commands never interleave without a STOP between them;
 * (b) no motor frame is sent 30 000 ms or more after its press;
 * (c) after release/cancel of the active action and 1 s of quiet, the last frame is STOP
 *     (unless the link was lost and nothing was sent since, or nothing was ever sent).
 */
class BedControllerPropertyTest {
    private val runs = 400
    private val byHex by lazy { BedCommand.entries.associateBy { it.hex.lowercase() } }
    private val stopHex by lazy { BedCommand.STOP.hex.lowercase() }

    private class Run(seed: Int) {
        val rnd = Random(seed)
        val rig = Rig(Timing())
        val log = mutableListOf<String>()
        val presses = mutableListOf<Pair<BedCommand, Long>>()

        /** Indices into sink.attempts at which a linkLost happened (a new connection starts there). */
        val linkLostAt = mutableListOf<Int>()
    }

    @Test
    fun `INV-1 random sequences keep the safety properties`() {
        for (seed in 0 until runs) {
            val run = Run(seed)
            try {
                repeat(1 + run.rnd.nextInt(60)) { step(run) }
                run.rig.sched.advanceBy(40_000)
                checkNoInterleaving(run)
                checkHoldCap(run)
            } catch (e: AssertionError) {
                fail("seed $seed: ${e.message}\nops: ${run.log.joinToString("; ")}")
            }
        }
    }

    @Test
    fun `INV-1 the generator exercises every operation`() {
        val seen = mutableSetOf<String>()
        for (seed in 0 until runs) {
            val run = Run(seed)
            repeat(1 + run.rnd.nextInt(60)) { step(run) }
            seen += run.log.map { it.substringBefore('(') }
        }
        assertEquals(setOf("press", "release", "cancel", "linkLost", "wait"), seen)
    }

    private fun step(run: Run) {
        val ctl = run.rig.ctl
        val roll = run.rnd.nextInt(100)
        when {
            roll < 30 -> randomPress(run)
            roll < 50 -> randomRelease(run)
            roll < 58 -> {
                run.log += "cancel"
                ctl.cancel()
                checkStopAfterQuiet(run)
            }
            roll < 62 -> {
                run.log += "linkLost"
                run.linkLostAt += run.rig.sink.attempts.size
                ctl.linkLost()
            }
            else -> {
                val ms = if (run.rnd.nextInt(10) == 0) run.rnd.nextLong(35_000) else run.rnd.nextLong(1_500)
                run.log += "wait($ms)"
                run.rig.sched.advanceBy(ms)
            }
        }
    }

    private fun randomPress(run: Run) {
        val cmd = BedCommand.entries[run.rnd.nextInt(BedCommand.entries.size)]
        run.log += "press(${cmd.name})"
        if (cmd.kind == Kind.MOTOR) run.presses += cmd to run.rig.sched.now()
        run.rig.ctl.press(cmd)
    }

    private fun randomRelease(run: Run) {
        val ctl = run.rig.ctl
        val active = ctl.active
        val cmd = if (active != null && run.rnd.nextBoolean()) {
            active
        } else {
            BedCommand.entries[run.rnd.nextInt(BedCommand.entries.size)]
        }
        run.log += "release(${cmd.name})"
        ctl.release(cmd)
        if (cmd == active) checkStopAfterQuiet(run)
    }

    /** (c): 1 s of quiet after releasing/cancelling the active action leaves STOP as the last frame. */
    private fun checkStopAfterQuiet(run: Run) {
        run.rig.sched.advanceBy(1_000)
        run.log += "wait(1000)"
        val sink = run.rig.sink
        val sinceLinkLost = sink.attempts.drop(run.linkLostAt.lastOrNull() ?: 0).filter { it.ok }
        if (sinceLinkLost.isEmpty()) return
        val last = sinceLinkLost.last()
        assertEquals(stopHex, last.hex, "(c) last frame after 1 s quiet at t=${last.t} is ${byHex[last.hex]}")
    }

    /** (a): between two different motor commands there is always a STOP (a lost link starts afresh). */
    private fun checkNoInterleaving(run: Run) {
        var current: BedCommand? = null
        run.rig.sink.attempts.forEachIndexed { i, s ->
            if (i in run.linkLostAt) current = null
            if (!s.ok) return@forEachIndexed
            val cmd = byHex[s.hex]
            when {
                s.hex == stopHex -> current = null
                cmd?.kind == Kind.MOTOR -> {
                    val prev = current
                    assertTrue(prev == null || prev == cmd, "(a) ${cmd.name} at t=${s.t} follows ${prev?.name} with no STOP")
                    current = cmd
                }
            }
        }
    }

    /** (b): every motor frame is less than 30 000 ms after the latest press of that command. */
    private fun checkHoldCap(run: Run) {
        for (s in run.rig.sink.attempts.filter { it.ok }) {
            val cmd = byHex[s.hex] ?: continue
            if (cmd.kind != Kind.MOTOR) continue
            val latest = run.presses.filter { it.first == cmd && it.second <= s.t }.maxOfOrNull { it.second }
            val pressedAt = assertNotNull(latest, "(b) ${cmd.name} sent at t=${s.t} without a press")
            assertTrue(s.t - pressedAt < 30_000, "(b) ${cmd.name} sent at t=${s.t}, pressed at $pressedAt")
        }
    }
}
