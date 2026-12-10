package bed.core

import org.junit.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * INV-10 (spec 019): random fingers (up to three), PARAR, massage keys, light, stops, drops, reconnections, refused writes
 * from 5 ms to 12 s, status queries and phone sleep (fixed seeds). [PararArrivesOracle] judges every frame:
 * (a) after PARAR no motor, preset or massage frame until a fresh press; (b) while PARAR insists nothing but STOP and
 * massage-off; (c) nothing of it after it expired or arrived; (d) a third finger: none of the three moves the bed;
 * (e) connected and with Bluetooth free within its 10 s, massage-off does reach the bed.
 */
class PararArrivesPropertyTest {
    private val runs = 1_000

    private class Run(seed: Int) {
        private val rnd = Random(seed)
        private val rig = RemoteRig()
        val oracle = PararArrivesOracle(rig.looper::now) { rig.looper.now() + rig.elapsedAhead }
        private var linkUp = true // as last asked for
        private var dieAtNextWrite = false

        init {
            rig.onAttempt = oracle::attempt
            rig.onWrite = { if (dieAtNextWrite) die() }
        }

        fun play(): Run {
            var t = 0L
            repeat(8 + rnd.nextInt(28)) {
                t += gap()
                rig.looper.ui(t) { step() }
            }
            rig.looper.runTo(t + 13_000)
            oracle.checkLiveness()
            return this
        }

        private fun gap(): Long = when (rnd.nextInt(100)) {
            in 0 until 12 -> 0
            in 12 until 55 -> rnd.nextLong(1, 25)
            in 55 until 82 -> rnd.nextLong(25, 400)
            in 82 until 97 -> rnd.nextLong(1_000, 4_000)
            else -> rnd.nextLong(9_000, 12_000)
        }

        private fun step() {
            val roll = rnd.nextInt(100)
            if (!linkUp && roll < 25) return reconnect()
            when {
                roll < 44 -> down()
                roll < 66 -> up()
                roll < 68 -> cancel()
                roll < 73 -> stop()
                roll < 79 -> drop()
                roll < 82 -> dieAtNextWrite = linkUp
                roll < 93 -> refuse()
                roll < 98 -> { oracle.query(); rig.query() }
                else -> nap()
            }
        }

        private fun key(): BedCommand? = when (rnd.nextInt(100)) {
            in 0 until 26 -> MOTORS.random(rnd)
            in 26 until 44 -> PRESETS.random(rnd)
            in 44 until 60 -> MASSAGE_KEYS.random(rnd)
            in 60 until 66 -> BedCommand.LIGHT
            in 66 until 88 -> BedCommand.STOP
            else -> null
        }

        private fun down() {
            val free = (0..2).filter { it !in oracle.fingersDown }
            if (free.isEmpty()) return up()
            val id = free.random(rnd)
            val k = key()
            oracle.down(id, k)
            rig.down(id, k)
            if (k in MASSAGE_KEYS) {
                oracle.massageQueued++
                rig.looper.post { oracle.massageQueued-- }
            }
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
            val why = listOf("gesture", "focus", "pause", "screen-off").random(rnd)
            oracle.stop(why)
            rig.remote.stop(why)
        }

        private fun drop() {
            if (!linkUp) return
            linkUp = false
            rig.looper.post { if (rig.ready) oracle.dropped() }
            rig.drop()
        }

        /** The link dies right after a frame went out: the next one fails before the BLE thread is told. */
        private fun die() {
            dieAtNextWrite = false
            if (!linkUp) return
            oracle.seen += "link dies between two frames"
            linkUp = false
            rig.ready = false
            oracle.dropped()
            rig.drop()
        }

        private fun reconnect() {
            linkUp = true
            rig.looper.post { oracle.reconnected() }
            rig.reconnect()
        }

        private fun refuse() {
            val ms = when (rnd.nextInt(10)) {
                in 0 until 5 -> rnd.nextLong(5, 90)
                in 5 until 8 -> rnd.nextLong(90, 1_500)
                else -> rnd.nextLong(1_500, 12_000)
            }
            val until = rig.looper.now() + ms
            val only = listOf(null, null, OFF_HEX, STOP_HEX).random(rnd)
            oracle.refuse(if (only == null) "all" else if (only == OFF_HEX) "massage-off" else "STOP", until)
            if (only == null) rig.refuseUntil = until else rig.refuseIf = { it == only && rig.looper.now() < until }
        }

        private fun nap() {
            val ms = rnd.nextLong(1_000, 12_000)
            oracle.nap(ms)
            rig.elapsedAhead += ms
        }
    }

    @Test
    fun `INV-10 after PARAR nothing moves nor massages until a fresh press, pending it only stops, expired it is gone`() {
        val bad = (0 until runs).map { it to Run(it).play().oracle }.filter { it.second.violation != null }
        if (bad.isEmpty()) return
        val (seed, o) = bad.minByOrNull { it.second.log.size }!!
        val kinds = bad.groupingBy { it.second.violation!!.take(3) }.eachCount().toSortedMap()
        fail("${bad.size} of $runs seeds broke INV-10 $kinds; shortest, seed $seed: ${o.violation}\nops: ${o.log.joinToString("; ")}")
    }

    @Test
    fun `INV-10 the generator reaches every ingredient`() {
        val seen = (0 until runs).flatMapTo(mutableSetOf()) { Run(it).play().oracle.seen }
        val expected = setOf(
            "down:motor", "down:preset", "down:massage", "down:light", "down:PARAR", "down:empty", "cancel", "stop",
            "third finger", "PARAR with no connection", "PARAR with a massage key waiting", "PARAR again while pending",
            "key touched while pending", "key touched while pending, lifted", "stop while pending", "pending at reconnect",
            "expired", "expired at reconnect", "drop before the closing STOP", "drop while insisting",
            "link dies between two frames", "massage-off refused", "refuse:all", "refuse:massage-off", "refuse:STOP",
            "refuse for seconds", "phone sleep", "phone sleep while pending", "status query while insisting", "arrived after a refused try",
            "fresh motor after PARAR", "fresh preset after PARAR", "fresh massage after PARAR",
        )
        assertEquals(emptySet(), expected - seen, "never happened")
    }
}
