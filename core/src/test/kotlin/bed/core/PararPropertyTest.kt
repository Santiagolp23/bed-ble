package bed.core

import org.junit.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * INV-9 (spec 017): random fingers, lifts, cancels, stops, drops, reconnections and refused writes at random times (fixed
 * seeds), most of them a few ms apart so they land inside a write's retries. [PararOracle] judges every frame written.
 */
class PararPropertyTest {
    private val runs = 600

    private class Run(seed: Int) {
        val rnd = Random(seed)
        val rig = RemoteRig()
        val oracle = PararOracle(rig.looper::now)
        private var linkUp = true // as last asked for

        init {
            rig.onAttempt = oracle::attempt
            rig.onEvent = { if (it is ControllerEvent.CapReached) oracle.capReached() }
        }

        fun play(): Run {
            var t = 0L
            repeat(10 + rnd.nextInt(31)) {
                t += gap()
                rig.looper.ui(t) { step() }
            }
            rig.looper.runTo(t + 2_000)
            return this
        }

        private fun gap(): Long = when (rnd.nextInt(100)) {
            in 0 until 15 -> 0
            in 15 until 72 -> rnd.nextLong(1, 25)
            in 72 until 97 -> rnd.nextLong(25, 400)
            else -> rnd.nextLong(60_000, 62_000)
        }

        private fun step() {
            val roll = rnd.nextInt(100)
            if (!linkUp && roll < 30) return reconnect()
            when {
                roll < 46 -> down()
                roll < 72 -> up()
                roll < 75 -> cancel()
                roll < 80 -> stop()
                roll < 84 -> drop()
                else -> refuse()
            }
        }

        private fun key(): BedCommand? = when (rnd.nextInt(100)) {
            in 0 until 45 -> MOTORS.random(rnd)
            in 45 until 65 -> PRESETS.random(rnd)
            in 65 until 72 -> BedCommand.MASSAGE_TOGGLE
            in 72 until 88 -> BedCommand.STOP
            else -> null
        }

        /** Any id not down now: also one that lifted earlier in this same gesture. */
        private fun down() {
            val free = (0..2).filter { it !in oracle.fingersDown }
            if (free.isEmpty()) return up()
            val id = free.random(rnd)
            val k = key()
            oracle.down(id, k)
            rig.down(id, k)
            if (k?.kind == Kind.MOTOR) markQueued()
        }

        private fun up() {
            val id = oracle.fingersDown.toList().randomOrNull(rnd) ?: return
            oracle.up(id)
            rig.up(id)
            markQueued()
        }

        private fun markQueued() {
            oracle.queued++
            rig.looper.post { oracle.queued-- }
        }

        private fun cancel() {
            if (oracle.fingersDown.isEmpty()) return
            oracle.cancelTouch()
            rig.cancelTouch()
        }

        private fun stop() {
            val why = listOf("gesture", "focus", "pause", "screen-off").random(rnd)
            oracle.stop("stop($why)")
            rig.remote.stop(why)
        }

        /** The disconnection is a stop when the BLE thread learns of it, not when it is queued. */
        private fun drop() {
            if (!linkUp) return
            linkUp = false
            rig.drop()
            rig.looper.post { oracle.dropped() }
        }

        private fun reconnect() {
            linkUp = true
            rig.reconnect()
            rig.looper.post { oracle.reconnected() }
        }

        /** 90 ms or more from a frame's first try makes the write fail. */
        private fun refuse() {
            val ms = if (rnd.nextInt(5) == 0) rnd.nextLong(90, 260) else rnd.nextLong(5, 75)
            oracle.refuse(ms)
            rig.refuseUntil = rig.looper.now() + ms
        }
    }

    @Test
    fun `INV-9 after a stop nothing moves the bed until a fresh press, and then only freshly pressed keys`() {
        val bad = (0 until runs).map { it to Run(it).play().oracle }.filter { it.second.violation != null }
        if (bad.isEmpty()) return
        val (seed, o) = bad.minByOrNull { it.second.log.size }!!
        fail("${bad.size} of $runs seeds broke INV-9; shortest, seed $seed: ${o.violation}\nops: ${o.log.joinToString("; ")}")
    }

    @Test
    fun `INV-9 the generator exercises every stop, retries, queued and fresh presses, and reconnections`() {
        val seen = (0 until runs).flatMapTo(mutableSetOf()) { Run(it).play().oracle.seen }
        val expected = setOf("down:motor", "down:preset", "down:massage", "down:PARAR", "down:empty", "up", "refuse", "reconnect",
            "stop:PARAR", "stop:ACTION_CANCEL", "stop:second finger", "stop:third finger", "stop:drop", "stop:cap",
            "stop:write failure", "stop:stop(gesture)", "stop:stop(focus)", "stop:stop(pause)", "stop:stop(screen-off)",
            "stop during a moving retry", "stop with a queued press", "reconnect with a finger down",
            "fresh motor after a stop", "fresh preset after a stop")
        assertEquals(emptySet(), expected - seen, "never happened")
    }
}
