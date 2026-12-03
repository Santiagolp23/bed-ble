package bed.core

import org.junit.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * INV-7 (spec 013): random press / add / release / cancel / time steps over the 8 motor keys (fixed seeds, 400 runs),
 * checked against a trivially-correct model of the held set (AC-54..AC-59, A-36 cap from the first key). Every motor
 * frame sent equals the combined frame of the keys held at that moment (so never a bit of a key not held), at most 2
 * keys are ever held, and once no key is held (or the held pair cancels) only STOP goes out.
 */
class MultiHoldPropertyTest {
    private val runs = 400
    private val capMs = 60_000L

    private inner class Run(seed: Int) {
        val rnd = Random(seed)
        val sched = FakeScheduler()
        var model = emptySet<BedCommand>()
        var capAt: Long? = null
        val log = mutableListOf<String>()
        val sink = FrameSink { frame -> onFrame(frame.toHex()) }
        val ctl = BedController(sink, sched, Timing())

        /** The cap fires when its time comes (A-36: counted from the first key of the multi-hold). */
        fun syncCap() {
            val at = capAt ?: return
            if (sched.now() >= at) {
                model = emptySet()
                capAt = null
                log += "cap@$at"
            }
        }

        fun onFrame(hex: String) {
            syncCap()
            if (!isMotorFrame(hex)) return
            val want = modelBits(model)
            if (want != sentBits(hex)) fail("t=${sched.now()} sent $hex, held $model wants ${want?.let(::motorHex)}")
        }

        fun start(k: BedCommand) {
            model = setOf(k)
            capAt = sched.now() + capMs
        }

        fun end() {
            model = emptySet()
            capAt = null
        }
    }

    @Test
    fun `INV-7 every motor frame is the combination of the held keys, at most 2 held, only STOP after the end`() {
        for (seed in 0 until runs) {
            val run = Run(seed)
            try {
                repeat(1 + run.rnd.nextInt(80)) { step(run) }
                run.sched.advanceBy(70_000)
                run.syncCap()
                assertEquals(emptySet(), run.ctl.held, "still held after 70 s")
            } catch (e: AssertionError) {
                fail("seed $seed: ${e.message}\nops: ${run.log.joinToString("; ")}")
            }
        }
    }

    @Test
    fun `INV-7 the generator exercises every operation, opposite pairs, third keys and the cap`() {
        val seen = mutableSetOf<String>()
        for (seed in 0 until runs) {
            val run = Run(seed)
            repeat(1 + run.rnd.nextInt(80)) { step(run) }
            run.sched.advanceBy(70_000)
            run.syncCap()
            seen += run.log.map { it.substringBefore('(').substringBefore('@') }
        }
        val expected = setOf("press", "add", "addFirst", "addSame", "addOpposite", "addThird", "release", "releaseOne",
            "releaseLast", "cancel", "wait", "cap")
        assertEquals(expected, seen)
    }

    private fun step(run: Run) {
        val roll = run.rnd.nextInt(100)
        when {
            roll < 15 -> press(run)
            roll < 45 -> add(run)
            roll < 65 -> release(run)
            roll < 70 -> cancel(run)
            else -> {
                val ms = if (run.rnd.nextInt(12) == 0) run.rnd.nextLong(65_000) else run.rnd.nextLong(1_000)
                run.log += "wait($ms)"
                run.sched.advanceBy(ms)
            }
        }
        run.syncCap()
        assertEquals(run.model, run.ctl.held, "held after ${run.log.last()} at ${run.sched.now()}")
        assertTrue(run.ctl.held.size <= 2, "more than 2 held: ${run.ctl.held}")
    }

    private fun key(run: Run) = MOTORS[run.rnd.nextInt(MOTORS.size)]

    private fun press(run: Run) {
        val k = key(run)
        run.log += "press(${k.name})"
        run.start(k)
        run.ctl.press(k)
    }

    private fun add(run: Run) {
        val k = key(run)
        val m = run.model
        val label = when {
            m.isEmpty() -> "addFirst"
            k in m -> "addSame"
            m.size == 2 -> "addThird"
            modelBits(m + k) == null -> "addOpposite"
            else -> "add"
        }
        run.log += "$label(${k.name})"
        when (label) {
            "addFirst" -> run.start(k)
            "addSame" -> Unit
            "addThird" -> run.end()
            else -> run.model = m + k
        }
        run.ctl.add(k)
    }

    private fun release(run: Run) {
        val held = run.model.toList()
        val k = if (held.isNotEmpty() && run.rnd.nextInt(4) > 0) held[run.rnd.nextInt(held.size)] else key(run)
        val label = when {
            k !in run.model -> "release"
            run.model.size == 2 -> "releaseOne"
            else -> "releaseLast"
        }
        run.log += "$label(${k.name})"
        run.model = run.model - k
        if (run.model.isEmpty()) run.capAt = null
        run.ctl.release(k)
    }

    private fun cancel(run: Run) {
        run.log += "cancel"
        run.end()
        run.ctl.cancel()
    }
}
