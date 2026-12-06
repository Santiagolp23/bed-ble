package bed.core

import bed.core.BedCommand.FLAT
import bed.core.BedCommand.FOOT_UP
import bed.core.BedCommand.HEAD_DOWN
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.STOP
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** AC-75 (spec 017): a finger that was down before a stop does nothing: not while down, not when it lifts. */
class PararFingerDownTest {
    /** Stops at 1000 ms that come from elsewhere than the fingers; a motor key is being held. */
    private val otherStops = listOf(
        UiStop("drop + reconnect") { t -> at(t) { drop() }; at(t + 500) { reconnect() } },
        UiStop("screen off and on") { t -> at(t) { screenOn = false }; at(t + 500) { screenOn = true } },
        UiStop("write failure") { t -> at(t) { refuseUntil = t + 400 } }, // the next tick fails 6 times
    )

    @Test
    fun `AC-75 a held motor key stays dead after every stop, also when its finger lifts`() {
        val moved = movedBy(UI_STOPS_FINGER_STAYS + otherStops, { it.name }) { stop ->
            val rig = RemoteRig()
            rig.at(0) { down(0, HEAD_UP) }
            stop.go(rig, 1_000)
            rig.at(5_000) { up(0) }
            assertTrue(rig.run(900).moving().isNotEmpty(), "the key moved the bed before the stop")
            rig.run(8_000).moving(1_000)
        }
        assertEquals(emptyMap(), moved, "moved after the stop at 1000 ms")
    }

    @Test
    fun `AC-75 a preset under a finger does not fire on lift after a stop`() {
        val lateStops = WHY_STOPS + otherStops + UiStop("third finger") { t -> at(t) { down(2, null) } } +
            UiStop("third finger on PARAR") { t -> at(t) { down(2, STOP) } }
        val moved = movedBy(lateStops, { it.name }) { stop ->
            val rig = RemoteRig()
            rig.at(0) { down(0, FLAT) }
            rig.at(50) { down(1, HEAD_UP) } // a motor is moving, so every stop of the list applies
            stop.go(rig, 1_000)
            rig.at(3_000) { up(0) }
            rig.run(6_000).moving(1_000)
        }
        assertEquals(emptyMap(), moved, "moved after the stop at 1000 ms")
    }

    @Test
    fun `AC-75 a preset under a finger at the 60 s cap does not fire on lift`() {
        val rig = RemoteRig()
        rig.at(0) { down(0, FLAT) }
        rig.at(100) { down(1, HEAD_UP) }
        rig.at(61_000) { up(0) }
        rig.at(62_000) { up(1) }
        assertEquals(emptyList(), rig.run(65_000).moving(60_100))
    }

    @Test
    fun `AC-75 two keys held at the cap or at PARAR, one lifts, the other does not restart`() {
        val cap = RemoteRig()
        cap.at(0) { down(0, HEAD_UP) }
        cap.at(1_000) { down(1, FOOT_UP) }
        cap.at(61_000) { up(1) }
        assertEquals(emptyList(), cap.run(65_000).moving(60_000), "cap")

        val parar = RemoteRig()
        parar.at(0) { down(0, HEAD_UP) }
        parar.at(500) { down(1, HEAD_DOWN) } // opposite keys: they cancel
        parar.at(1_000) { down(2, STOP) }
        parar.at(1_500) { up(2) }
        parar.at(2_000) { up(1) }
        assertEquals(emptyList(), parar.run(5_000).moving(1_000), "PARAR")
    }

    @Test
    fun `AC-75 a queued key stays dead after PARAR lifts, while down and when it lifts`() {
        val rig = RemoteRig()
        rig.busyWithLight()
        rig.at(20) { down(0, HEAD_UP) }
        rig.at(30) { down(1, STOP) }
        rig.at(40) { up(1) } // before the queue runs
        rig.at(2_000) { up(0) }
        assertEquals(emptyList(), rig.run(5_000).moving())
    }

    @Test
    fun `AC-75 a finger that went down while disconnected does nothing after the reconnection`() {
        val motor = RemoteRig()
        motor.at(0) { drop() }
        motor.at(100) { down(0, HEAD_UP) }
        motor.at(500) { reconnect() }
        motor.at(3_000) { up(0) }
        assertEquals(emptyList(), motor.run(5_000).moving(), "motor")

        val preset = RemoteRig()
        preset.at(0) { drop() }
        preset.at(100) { down(0, FLAT) }
        preset.at(500) { reconnect() }
        preset.at(3_000) { up(0) }
        assertEquals(emptyList(), preset.run(5_000).moving(), "preset")
    }

    @Test
    fun `AC-75 a preset under a finger through a drop and a reconnection does not fire on lift`() {
        val rig = RemoteRig()
        rig.at(0) { down(0, FLAT) }
        rig.at(100) { drop() }
        rig.at(500) { reconnect() }
        rig.at(900) { up(0) }
        assertEquals(emptyList(), rig.run(5_000).moving())
    }
}
