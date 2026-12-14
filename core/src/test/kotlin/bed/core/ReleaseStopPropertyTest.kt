package bed.core

import org.junit.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * INV-11 (spec 024): random fingers (up to three) on motor keys, presets, massage, the light or nowhere; lifts, ACTION_CANCEL,
 * stops (focus, pause, screen off, gesture, background), the hold cap (3 s here so it comes often; the 60 s one is in
 * [ReleaseStopTest]), refused writes (all, or only STOP) from 5 ms to 12 s, drops, reconnections and phone sleep (fixed
 * seeds, no PARAR). [ReleaseStopOracle] judges every write and what the screen says.
 */
class ReleaseStopPropertyTest {
    private companion object {
        const val RUNS = 300
        const val CAP_MS = 3_000L

        /** Played once for both tests (fast tier budget). */
        val played: List<ReleaseStopOracle> by lazy { (0 until RUNS).map { Run(it).play().oracle } }
    }

    private class Run(seed: Int) {
        private val rnd = Random(seed)
        private val rig = RemoteRig(Timing(maxHoldMs = CAP_MS))
        val oracle = ReleaseStopOracle(rig.looper::now, { rig.looper.now() + rig.elapsedAhead }, CAP_MS)
        private var linkUp = true // as last asked for

        init {
            rig.onAttempt = oracle::attempt
        }

        private fun shown() = rig.stopNotSent.lastOrNull()?.second == true

        fun play(): Run {
            var t = 0L
            repeat(8 + rnd.nextInt(28)) {
                t += gap()
                rig.looper.ui(t) {
                    oracle.checkShownNow(shown())
                    step()
                }
            }
            rig.looper.runTo(t + 13_000)
            oracle.checkLiveness()
            oracle.checkShownAtEnd(shown())
            return this
        }

        private fun gap(): Long = when (rnd.nextInt(100)) {
            in 0 until 10 -> 0
            in 10 until 50 -> rnd.nextLong(1, 25)
            in 50 until 80 -> rnd.nextLong(25, 400)
            in 80 until 96 -> rnd.nextLong(1_000, 4_000)
            else -> rnd.nextLong(9_000, 12_000)
        }

        private fun step() {
            val roll = rnd.nextInt(100)
            if (!linkUp && roll < 25) return reconnect()
            when {
                roll < 45 -> down()
                roll < 70 -> up()
                roll < 72 -> cancel()
                roll < 78 -> stop()
                roll < 84 -> drop()
                roll < 97 -> refuse()
                else -> nap()
            }
        }

        private fun key(): BedCommand? = when (rnd.nextInt(100)) {
            in 0 until 55 -> MOTORS.random(rnd)
            in 55 until 65 -> PRESETS.random(rnd)
            in 65 until 70 -> MASSAGE_KEYS.random(rnd)
            in 70 until 75 -> BedCommand.LIGHT
            else -> null
        }

        private fun down() {
            val free = (0..2).filter { it !in oracle.fingersDown }
            if (free.isEmpty()) return up()
            val id = free.random(rnd)
            val k = key()
            oracle.down(id, k)
            rig.down(id, k)
        }

        private fun up() {
            val id = oracle.fingersDown.toList().randomOrNull(rnd) ?: return
            oracle.up(id)
            rig.up(id)
        }

        private fun cancel() {
            if (oracle.fingersDown.isEmpty()) return
            oracle.cancelTouch()
            rig.cancelTouch()
        }

        private fun stop() {
            val why = listOf("gesture", "focus", "pause", "screen-off", "background").random(rnd)
            oracle.stop(why)
            rig.remote.stop(why)
        }

        private fun drop() {
            if (!linkUp) return
            linkUp = false
            rig.looper.post { if (rig.ready) oracle.dropped() }
            rig.drop()
        }

        private fun reconnect() {
            linkUp = true
            rig.looper.post { oracle.reconnected() }
            rig.reconnect()
        }

        private fun refuse() {
            val ms = when (rnd.nextInt(10)) {
                in 0 until 4 -> rnd.nextLong(5, 90)
                in 4 until 7 -> rnd.nextLong(90, 1_500)
                else -> rnd.nextLong(1_500, 12_000)
            }
            val until = rig.looper.now() + ms
            if (rnd.nextInt(3) == 0) {
                oracle.refuse("STOP", until)
                rig.refuseIf = { it == STOP_HEX && rig.looper.now() < until }
            } else {
                oracle.refuse("all", until)
                rig.refuseUntil = until
            }
        }

        private fun nap() {
            val ms = rnd.nextLong(1_000, 12_000)
            oracle.nap(ms)
            rig.elapsedAhead += ms
        }
    }

    @Test
    fun `INV-11 H-12 between an end of a hold and its STOP nothing moves, no try after 10 s, the message exactly when it expired`() {
        val bad = played.withIndex().map { it.index to it.value }.filter { it.second.violation != null }
        if (bad.isEmpty()) return
        val (seed, o) = bad.minByOrNull { it.second.log.size }!!
        val kinds = bad.groupingBy { it.second.violation!!.take(3) }.eachCount().toSortedMap()
        fail("${bad.size} of $RUNS seeds broke INV-11 $kinds; shortest, seed $seed: ${o.violation}\nops: ${o.log.joinToString("; ")}")
    }

    @Test
    fun `INV-11 the generator reaches every ingredient`() {
        val seen = played.flatMapTo(mutableSetOf()) { it.seen }
        val expected = setOf(
            "insisting", "accepted after refused", "expired", "shown at the end", "hidden by an accepted frame",
            "key touched while insisting", "key touched while shown", "lift while insisting", "lift of a motor key",
            "stop while insisting", "stop", "cancel", "third finger", "two motor fingers", "STOP with a key held past the cap",
            "drop while insisting", "reconnect while insisting", "phone sleep while insisting", "refused motor frame",
            "refuse:all", "refuse:STOP", "insisting while shown",
        )
        assertEquals(emptySet(), expected - seen, "never happened")
    }
}
