package bed.core

import bed.core.BedCommand.FLAT
import bed.core.BedCommand.FOOT_UP
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.LIGHT
import bed.core.BedCommand.MASSAGE_TOGGLE
import bed.core.BedCommand.STOP
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** AC-76 (spec 017): a stop ends the retry of a motor or preset frame. */
class PararRetryTest {
    @Test
    fun `AC-76 WriteRetry gives up with StopRequested when the frame may no longer move the bed`() {
        for (cmd in MOTORS + PRESETS) {
            var writes = 0
            var may = true
            val retry = WriteRetry(mayMove = { may }, sleep = { if (writes == 2) may = false })
            assertFailsWith<StopRequested>(cmd.name) { retry.send(cmd.frame) { writes++; false } }
            assertEquals(2, writes, "${cmd.name}: tries")
        }
    }

    @Test
    fun `AC-76 WriteRetry does not even try a moving frame that may not go out`() {
        var writes = 0
        assertFailsWith<StopRequested> { WriteRetry(mayMove = { false }, sleep = {}).send(HEAD_UP.frame) { writes++; true } }
        assertEquals(0, writes)
    }

    @Test
    fun `AC-76 WriteRetry with no stop still tries 6 times, 15 ms apart, then fails`() {
        var writes = 0
        val slept = mutableListOf<Long>()
        val e = assertFailsWith<IOException> { WriteRetry(mayMove = { true }, sleep = { slept += it }).send(HEAD_UP.frame) { writes++; false } }
        assertFalse(e is StopRequested, "a refused write is not a stop request")
        assertEquals(6, writes)
        assertTrue(slept.all { it == 15L }, "$slept")
    }

    /** The first frame of the hold is refused at 0, 15, 30, 45 ms; the stop comes at 20 ms. */
    @Test
    fun `AC-76 every stop in the middle of a motor frame's retry ends it and STOP goes out`() {
        val noStop = mutableListOf<String>()
        val moved = movedBy(UI_STOPS, { it.name }) { stop ->
            val rig = RemoteRig()
            rig.refuseUntil = 50
            rig.at(0) { down(0, HEAD_UP) }
            stop.go(rig, 20)
            rig.run(5_000)
            if (!rig.sentStop(20)) noStop += stop.name
            rig.moving()
        }
        assertEquals(emptyMap(), moved, "written after the stop at 20 ms")
        assertEquals(emptyList(), noStop, "no STOP after these")
    }

    @Test
    fun `AC-76 a stop in the middle of a preset's retry ends it and STOP goes out`() {
        val pararAlone = UiStop("PARAR alone") { t -> at(t) { down(0, STOP) } }
        val noStop = mutableListOf<String>()
        val moved = movedBy(WHY_STOPS + pararAlone, { it.name }) { stop ->
            val rig = RemoteRig()
            rig.refuseUntil = 60
            rig.at(0) { down(0, FLAT) }
            rig.at(5) { up(0) }
            stop.go(rig, 20)
            rig.run(5_000)
            if (!rig.sentStop(20)) noStop += stop.name
            rig.moving()
        }
        assertEquals(emptyMap(), moved, "written after the stop at 20 ms")
        assertEquals(emptyList(), noStop, "no STOP after these")
    }

    @Test
    fun `AC-76 a stop in the middle of a repeated motor frame's retry`() {
        val rig = RemoteRig()
        rig.at(0) { down(0, HEAD_UP) }
        rig.at(290) { refuseUntil = 350 } // the 300 ms tick is refused
        rig.at(320) { down(1, STOP) }
        rig.run(5_000)
        assertEquals(emptyList(), rig.moving(320))
        assertTrue(rig.sentStop(320), "STOP went out")
    }

    @Test
    fun `AC-76 one of two keys lifts, the remaining key's frame is being retried, PARAR ends it`() {
        val rig = RemoteRig()
        rig.at(0) { down(0, HEAD_UP) }
        rig.at(100) { down(1, FOOT_UP) }
        rig.at(150) { refuseUntil = 210 }
        rig.at(160) { up(1) }
        rig.at(180) { down(1, STOP) }
        rig.run(5_000)
        assertEquals(emptyList(), rig.moving(180))
        assertTrue(rig.sentStop(180), "STOP went out")
    }

    /** Same key again after PARAR: the old frame is still never written, STOP goes first. */
    @Test
    fun `AC-76 a fresh press of the same key does not revive the old frame`() {
        val rig = RemoteRig()
        rig.refuseUntil = 40
        rig.at(0) { down(0, HEAD_UP) }
        rig.at(20) { down(1, STOP) }
        rig.at(22) { up(1) }
        rig.at(24) { up(0) }
        rig.at(26) { down(0, HEAD_UP) }
        rig.run(2_000)
        assertEquals(STOP_HEX, rig.sent.first().second, "first frame written: ${rig.sent.take(4)}")
        assertEquals(setOf(HEAD_UP.lower()), rig.hexesMoving(), "the fresh press moves the bed")
    }

    @Test
    fun `AC-76 STOP, massage and light frames keep all their tries after a stop`() {
        val focus = UiStop("stop(focus)") { t -> at(t) { remote.stop("focus") } }
        val parar = UiStop("PARAR") { t -> at(t) { down(0, STOP) } }
        for ((cmd, stop) in listOf(LIGHT to parar, MASSAGE_TOGGLE to focus)) { // PARAR drops a massage key: H-8 (spec 019)
            val rig = RemoteRig()
            rig.refuseUntil = 70 // only the 6th try, at 75 ms, gets through
            rig.at(0) { remote.press(cmd) }
            stop.go(rig, 20)
            rig.run(2_000)
            assertEquals(75L to cmd.lower(), rig.sent.first(), cmd.name)
        }
        val rig = RemoteRig()
        rig.refuseUntil = 70
        rig.at(0) { remote.stop("focus") }
        rig.at(20) { down(0, STOP) }
        rig.run(2_000)
        assertEquals(75L to STOP_HEX, rig.sent.first(), "STOP")
    }
}
