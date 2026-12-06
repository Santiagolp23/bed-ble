package bed.core

import bed.core.BedCommand.FLAT
import bed.core.BedCommand.FOOT_UP
import bed.core.BedCommand.HEAD_DOWN
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.STOP
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** AC-77 (spec 017): what must keep working, so "PARAR wins" never becomes "keys do nothing". */
class PararStaysTest {
    private val rig = RemoteRig()

    @Test
    fun `AC-77 a fresh motor key works while the stop is still queued`() {
        rig.busyWithLight()
        rig.at(20) { down(0, STOP) }
        rig.at(25) { up(0) }
        rig.at(30) { down(0, HEAD_UP) }
        assertEquals(setOf(HEAD_UP.lower()), rig.run(2_000).hexesMoving())
    }

    @Test
    fun `AC-77 a fresh preset works while the stop is still queued`() {
        rig.busyWithLight()
        rig.at(20) { remote.stop("focus") }
        rig.at(25) { down(0, FLAT) }
        rig.at(30) { up(0) }
        assertEquals(listOf(FLAT.lower()), rig.run(2_000).moving().map { it.second })
    }

    @Test
    fun `AC-77 a fresh key with the PARAR finger still down works, also once that one lifts`() {
        rig.busyWithLight()
        rig.at(10) { down(1, STOP) }
        rig.at(20) { down(0, HEAD_UP) }
        rig.at(30) { up(1) }
        assertEquals(setOf(HEAD_UP.lower()), rig.run(2_000).hexesMoving())
        assertTrue(rig.moving(1_500).isNotEmpty(), "still moving while held")
    }

    @Test
    fun `AC-77 stop queued and an old finger still on a key, only the fresh key moves`() {
        rig.busyWithLight()
        rig.at(10) { down(0, HEAD_UP) }
        rig.at(20) { down(1, STOP) }
        rig.at(25) { up(1) }
        rig.at(30) { down(1, FOOT_UP) }
        assertEquals(setOf(FOOT_UP.lower()), rig.run(2_000).hexesMoving())
    }

    /** The old key's retry ends because of PARAR; that must not count as one more stop that kills the fresh press. */
    @Test
    fun `AC-77 a fresh key pressed before the stopped retry wakes up works`() {
        rig.refuseUntil = 40
        rig.at(0) { down(0, HEAD_UP) }
        rig.at(8) { down(1, STOP) }
        rig.at(10) { up(1) }
        rig.at(11) { up(0) }
        rig.at(12) { down(0, FOOT_UP) }
        assertEquals(setOf(FOOT_UP.lower()), rig.run(2_000).hexesMoving())
    }

    @Test
    fun `AC-77 a fresh key or preset works with an old finger still down after PARAR`() {
        for (fresh in listOf(FOOT_UP, FLAT)) {
            val r = RemoteRig()
            r.at(0) { down(0, HEAD_UP) }
            r.at(500) { down(1, STOP) }
            r.at(600) { up(1) }
            r.at(800) { down(1, fresh) }
            r.at(1_000) { up(1) }
            assertEquals(setOf(fresh.lower()), r.run(3_000).hexesMoving(500), fresh.name)
        }
    }

    @Test
    fun `AC-77 after every stop, lifting and pressing again moves the bed`() {
        val dead = UI_STOPS.filter { stop ->
            val r = RemoteRig()
            r.at(0) { down(0, HEAD_UP) }
            stop.go(r, 1_000)
            r.at(1_500) { fingersDown.toList().forEach { up(it) } }
            r.at(2_000) { down(0, FOOT_UP) }
            FOOT_UP.lower() !in r.run(3_000).hexesMoving(2_000)
        }
        assertEquals(emptyList(), dead.map { it.name }, "a fresh press did nothing after these")
    }

    @Test
    fun `AC-77 a fresh press after the cap, a reconnection and a write failure moves the bed`() {
        val cap = RemoteRig()
        cap.at(0) { down(0, HEAD_UP) }
        cap.at(61_000) { up(0) }
        cap.at(62_000) { down(0, HEAD_UP) }
        assertTrue(cap.run(63_000).moving(62_000).isNotEmpty(), "cap")

        val link = RemoteRig()
        link.at(0) { drop() }
        link.at(500) { reconnect() }
        link.at(1_000) { down(0, HEAD_UP) }
        assertTrue(link.run(2_000).moving().isNotEmpty(), "reconnection")

        val failed = RemoteRig()
        failed.refuseUntil = 300
        failed.at(0) { down(0, HEAD_UP) }
        failed.at(400) { up(0) }
        failed.at(1_000) { down(0, HEAD_UP) }
        assertTrue(failed.run(2_000).moving(1_000).isNotEmpty(), "write failure")
    }

    @Test
    fun `AC-77 lifting one finger does not drop another finger's queued press`() {
        rig.busyWithLight()
        rig.at(10) { down(0, HEAD_UP) }
        rig.at(20) { down(1, FOOT_UP) }
        rig.at(30) { up(0) }
        rig.run(2_000)
        assertTrue(rig.moving(1_000).all { it.second == FOOT_UP.lower() }, "only the key still held")
        assertTrue(rig.moving(1_000).isNotEmpty(), "the finger still down moves the bed")

        val other = RemoteRig()
        other.busyWithLight()
        other.at(10) { down(0, HEAD_UP) }
        other.at(20) { down(1, FOOT_UP) }
        other.at(30) { up(1) }
        assertTrue(HEAD_UP.lower() in other.run(2_000).hexesMoving(), "the first finger's key goes out")
    }

    @Test
    fun `AC-77 lifting another finger does not drop a queued preset`() {
        rig.busyWithLight()
        rig.at(10) { down(0, FLAT) }
        rig.at(15) { down(1, null) }
        rig.at(20) { up(0) }
        rig.at(30) { up(1) }
        assertEquals(listOf(FLAT.lower()), rig.run(2_000).moving().map { it.second })
    }

    @Test
    fun `AC-77 a preset tapped by a second finger while a motor key is held stops the motor and fires on its lift`() {
        rig.at(0) { down(0, HEAD_UP) }
        rig.at(1_000) { down(1, FLAT) }
        rig.at(1_100) { up(1) }
        assertEquals(listOf(FLAT.lower()), rig.run(3_000).moving(1_000).map { it.second })
    }

    @Test
    fun `AC-77 with nothing held, a second finger on empty space does not kill a preset tap`() {
        rig.at(0) { down(0, FLAT) }
        rig.at(100) { down(1, null) }
        rig.at(200) { up(0) }
        rig.at(300) { up(1) }
        assertEquals(listOf(FLAT.lower()), rig.run(2_000).moving().map { it.second })
    }

    @Test
    fun `AC-77 a preset pressed with no touch event (TalkBack) works after a stop`() {
        val dead = (WHY_STOPS + PARAR_STOP).filter { stop ->
            val r = RemoteRig()
            stop.go(r, 100)
            r.at(200) { fingersDown.toList().forEach { up(it) } }
            r.at(1_000) { remote.press(FLAT) }
            r.run(3_000).hexesMoving() != setOf(FLAT.lower())
        }
        assertEquals(emptyList(), dead.map { it.name }, "TalkBack preset dropped after these")
    }

    @Test
    fun `AC-77 release sends STOP within 100 ms, also with a write being retried`() {
        for (key in MOTORS) {
            for (refuse in listOf(0L, 950L)) {
                val r = RemoteRig()
                r.at(0) { down(0, key) }
                r.at(895) { refuseUntil = refuse } // 950: the 900 ms tick is retried until 960
                r.at(910) { up(0) }
                r.run(3_000)
                val stop = r.sent.first { (t, hex) -> t >= 910 && hex == STOP_HEX }.first
                assertTrue(stop - 910 <= 100, "${key.name} refuse=$refuse: STOP ${stop - 910} ms after the lift")
                assertEquals(emptyList(), r.moving(stop + 1), "${key.name} after STOP")
            }
        }
    }

    @Test
    fun `A-35 AC-77 lifting one of two opposite keys restarts the other`() {
        rig.at(0) { down(0, HEAD_UP) }
        rig.at(500) { down(1, HEAD_DOWN) }
        rig.at(1_000) { up(1) }
        rig.run(2_000)
        assertEquals(emptyList(), rig.moving(500).filter { it.first < 1_000 }, "opposite keys cancel")
        assertEquals(1_000L to HEAD_UP.lower(), rig.moving(1_000).first())
    }

    @Test
    fun `A-35 AC-77 no restart if a stop happened in between`() {
        val moved = movedBy(WHY_STOPS + UiStop("PARAR") { t -> at(t) { down(2, STOP) } }, { it.name }) { stop ->
            val r = RemoteRig()
            r.at(0) { down(0, HEAD_UP) }
            r.at(500) { down(1, HEAD_DOWN) }
            stop.go(r, 800)
            r.at(1_000) { up(1) }
            r.run(3_000).moving(800)
        }
        assertEquals(emptyMap(), moved)
    }
}
