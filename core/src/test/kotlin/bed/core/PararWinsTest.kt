package bed.core

import bed.core.BedCommand.FLAT
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.LIGHT
import bed.core.BedCommand.STOP
import org.junit.Test
import kotlin.test.assertEquals

/** Spec 017, hazard H-1 as found by reading: a key and PARAR touched almost together while a write is being retried. */
class PararWinsTest {
    private val rig = RemoteRig()

    /** The stack refuses writes from 0 to 60 ms; tapping the light (lift at 5 ms) blocks the BLE thread retrying. */
    private fun busyBle() {
        rig.refuseUntil = 60
        rig.looper.ui(0) { rig.down(0, LIGHT) }
        rig.looper.ui(5) { rig.up(0) }
    }

    @Test
    fun `AC-74 H-1 a motor key queued behind a retry does not start after PARAR`() {
        busyBle()
        rig.looper.ui(20) { rig.down(0, HEAD_UP) }
        rig.looper.ui(30) { rig.down(1, STOP) }
        rig.looper.runTo(5_000)
        assertEquals(emptyList(), rig.moving(), "moved the bed after PARAR at 30 ms")
    }

    @Test
    fun `AC-74 H-1 a preset queued behind a retry does not start after PARAR`() {
        busyBle()
        rig.looper.ui(15) { rig.down(0, FLAT) }
        rig.looper.ui(20) { rig.up(0) }
        rig.looper.ui(30) { rig.down(0, STOP) }
        rig.looper.runTo(5_000)
        assertEquals(emptyList(), rig.moving(), "moved the bed after PARAR at 30 ms")
    }

    @Test
    fun `AC-75 H-1 a preset under a finger when PARAR is touched does not start when it lifts`() {
        rig.looper.ui(0) { rig.down(0, FLAT) }
        rig.looper.ui(100) { rig.down(1, STOP) }
        rig.looper.ui(200) { rig.up(1) }
        rig.looper.ui(900) { rig.up(0) }
        rig.looper.runTo(5_000)
        assertEquals(emptyList(), rig.moving(), "moved the bed after PARAR at 100 ms")
    }
}
