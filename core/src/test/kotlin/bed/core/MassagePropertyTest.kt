package bed.core

import org.junit.Test
import kotlin.random.Random
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * INV-2: random stopAll/press/release/cancel/time sequences with massage keys mixed in (fixed seeds).
 * A MASSAGE_TOGGLE frame is only ever sent inside a press(MASSAGE_TOGGLE) call, at most once per call.
 */
class MassagePropertyTest {
    private val runs = 400
    private val toggleHex = BedCommand.MASSAGE_TOGGLE.hex.lowercase()
    private val massageKeys = BedCommand.entries.filter { it.name.startsWith("MASSAGE") }

    private class Run(seed: Int) {
        val rnd = Random(seed)
        val rig = Rig(Timing())
        val log = mutableListOf<String>()

        /** Attempt-index ranges produced by each press(MASSAGE_TOGGLE) call. */
        val togglePressSpans = mutableListOf<IntRange>()
    }

    private fun pick(run: Run): BedCommand {
        val pool = if (run.rnd.nextInt(3) == 0) BedCommand.entries else massageKeys
        return pool[run.rnd.nextInt(pool.size)]
    }

    private fun step(run: Run) {
        val ctl = run.rig.ctl
        when (run.rnd.nextInt(7)) {
            0, 1 -> {
                val cmd = pick(run)
                run.log += "press($cmd)"
                val from = run.rig.sink.attempts.size
                ctl.press(cmd)
                if (cmd == BedCommand.MASSAGE_TOGGLE) run.togglePressSpans += from until run.rig.sink.attempts.size
            }
            2 -> pick(run).let { run.log += "release($it)"; ctl.release(it) }
            3 -> run.log.add("cancel()").also { ctl.cancel() }
            4 -> run.rnd.nextBoolean().let { run.log += "stopAll($it)"; ctl.stopAll(massageOff = it) }
            else -> run.rnd.nextLong(1, 1500).let { run.log += "wait($it)"; run.rig.sched.advanceBy(it) }
        }
    }

    private fun check(run: Run) {
        val toggles = run.rig.sink.attempts.withIndex().filter { it.value.hex == toggleHex }.map { it.index }
        for (i in toggles) {
            assertTrue(run.togglePressSpans.any { i in it }, "MASSAGE_TOGGLE at attempt $i outside a press(MASSAGE_TOGGLE)")
        }
        for (span in run.togglePressSpans) {
            assertTrue(toggles.count { it in span } <= 1, "more than one MASSAGE_TOGGLE in one press: $span")
        }
    }

    @Test
    fun `INV-2 no MASSAGE_TOGGLE frame except from press(MASSAGE_TOGGLE)`() {
        for (seed in 0 until runs) {
            val run = Run(seed)
            run.rig.sink.failWhen = { i, _ -> seed % 5 == 0 && i % 17 == 16 }
            try {
                repeat(1 + run.rnd.nextInt(80)) { step(run) }
                run.rig.sched.advanceBy(40_000)
                check(run)
            } catch (e: AssertionError) {
                fail("seed $seed: ${e.message}\nops: ${run.log.joinToString("; ")}")
            }
        }
    }

    @Test
    fun `INV-2 the generator exercises stopAll and massage presses`() {
        val seen = mutableSetOf<String>()
        for (seed in 0 until runs) {
            val run = Run(seed)
            repeat(1 + run.rnd.nextInt(80)) { step(run) }
            seen += run.log
        }
        assertTrue("stopAll(true)" in seen && "stopAll(false)" in seen, "stopAll not exercised")
        assertTrue("press(MASSAGE_TOGGLE)" in seen && "press(MASSAGE_TIMER)" in seen, "massage presses not exercised")
    }
}
