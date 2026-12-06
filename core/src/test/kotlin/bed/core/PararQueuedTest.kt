package bed.core

import bed.core.BedCommand.FLAT
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.STOP
import org.junit.Test
import kotlin.test.assertEquals

/** AC-74 (spec 017): a motor key or preset queued behind a busy BLE thread never goes out after a stop. */
class PararQueuedTest {
    @Test
    fun `AC-74 a queued motor key is dropped by every stop`() {
        val moved = movedBy(UI_STOPS, { it.name }) { stop ->
            val rig = RemoteRig()
            rig.busyWithLight()
            rig.at(20) { down(0, HEAD_UP) }
            stop.go(rig, 30)
            rig.run(5_000).moving()
        }
        assertEquals(emptyMap(), moved, "moved after the stop at 30 ms")
    }

    @Test
    fun `AC-74 a queued motor key whose finger already lifted is dropped by PARAR`() {
        val rig = RemoteRig()
        rig.busyWithLight()
        rig.at(20) { down(0, HEAD_UP) }
        rig.at(25) { up(0) }
        rig.at(30) { down(0, STOP) }
        assertEquals(emptyList(), rig.run(5_000).moving())
    }

    @Test
    fun `AC-74 a stale key does not run on a finger that lifted and came back with the same id`() {
        val rig = RemoteRig()
        rig.busyWithLight()
        rig.at(10) { down(0, null) }
        rig.at(15) { down(1, HEAD_UP) }
        rig.at(20) { up(1) }
        rig.at(25) { down(1, STOP) } // same pointer id, same gesture
        assertEquals(emptyList(), rig.run(5_000).moving())
    }

    @Test
    fun `AC-74 a queued preset is dropped by every stop`() {
        val moved = movedBy(UI_STOPS, { it.name }) { stop ->
            val rig = RemoteRig()
            rig.busyWithLight()
            rig.at(10) { down(0, FLAT) }
            rig.at(15) { up(0) }
            rig.at(20) { down(0, HEAD_UP) }
            stop.go(rig, 30)
            rig.run(5_000).moving()
        }
        assertEquals(emptyMap(), moved, "moved after the stop at 30 ms")
    }

    @Test
    fun `AC-74 every preset queued is dropped by PARAR, also with no touch event (TalkBack)`() {
        val viaFinger = movedBy(PRESETS, { it.name }) { preset ->
            val rig = RemoteRig()
            rig.busyWithLight()
            rig.at(10) { down(0, preset) }
            rig.at(15) { up(0) }
            rig.at(30) { down(0, STOP) }
            rig.run(5_000).moving()
        }
        val noTouch = movedBy(PRESETS, { it.name }) { preset ->
            val rig = RemoteRig()
            rig.busyWithLight()
            rig.at(20) { remote.press(preset) }
            rig.at(30) { remote.stopAll() }
            rig.run(5_000).moving()
        }
        assertEquals(emptyMap(), viaFinger, "finger")
        assertEquals(emptyMap(), noTouch, "no touch event")
    }

    @Test
    fun `AC-74 the screen off while a key is queued, on again with the finger still down`() {
        val rig = RemoteRig()
        rig.busyWithLight()
        rig.at(20) { down(0, HEAD_UP) }
        rig.at(30) { screenOn = false }
        rig.at(2_000) { screenOn = true }
        assertEquals(emptyList(), rig.run(5_000).moving())
    }

    /** The light's 6 tries fail at 95 ms (a stop), its STOP's at 185 ms; then the stack works again. */
    @Test
    fun `AC-74 a write failure drops the key and the preset queued behind it`() {
        val motor = RemoteRig()
        motor.busyWithLight()
        motor.refuseUntil = 190
        motor.at(50) { down(0, HEAD_UP) }
        assertEquals(emptyList(), motor.run(5_000).moving(), "motor")

        val preset = RemoteRig()
        preset.busyWithLight()
        preset.refuseUntil = 190
        preset.at(40) { down(0, FLAT) }
        preset.at(50) { up(0) }
        assertEquals(emptyList(), preset.run(5_000).moving(), "preset")
    }

    /** The drop and the reconnection wait in the BLE queue; the key is touched before either has run. */
    @Test
    fun `AC-74 a key or preset touched before the reconnection completed is dropped`() {
        val motor = RemoteRig()
        motor.busyWithLight()
        motor.at(12) { drop() }
        motor.at(14) { reconnect() }
        motor.at(20) { down(0, HEAD_UP) }
        assertEquals(emptyList(), motor.run(5_000).moving(), "motor")

        val preset = RemoteRig()
        preset.busyWithLight()
        preset.at(12) { drop() }
        preset.at(14) { reconnect() }
        preset.at(16) { down(0, FLAT) }
        preset.at(20) { up(0) }
        assertEquals(emptyList(), preset.run(5_000).moving(), "preset")
    }
}
