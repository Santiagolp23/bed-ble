package bed.core

import bed.core.BedCommand.FOOT_UP
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.TILT_UP
import org.junit.Test
import kotlin.test.assertEquals

/** AC-82 (spec 018): a third finger on a motor key never moves the bed, also when another finger lifts later. */
class ThirdFingerTest {
    /** Nothing moves from [third] on, whichever of the first two fingers is the one that lifts, at [lift]. */
    private fun assertNeverMoves(third: Long, lift: Long, scene: RemoteRig.() -> Unit) {
        for (lifted in listOf(0, 1)) {
            val rig = RemoteRig()
            rig.scene()
            rig.at(third) { down(2, TILT_UP) }
            rig.at(lift) { up(lifted) }
            rig.at(lift + 1_000) { up(1 - lifted) }
            assertEquals(emptyList(), rig.run(5_000).moving(third), "finger $lifted lifted")
        }
    }

    @Test
    fun `AC-82 two keys held, Bluetooth free`() = assertNeverMoves(third = 500, lift = 700) {
        at(0) { down(0, HEAD_UP) }
        at(100) { down(1, FOOT_UP) }
    }

    @Test
    fun `AC-82 two keys held, Bluetooth busy until after the lift`() = assertNeverMoves(third = 405, lift = 410) {
        at(0) { down(0, HEAD_UP) }
        at(100) { down(1, FOOT_UP) }
        at(390) { refuseUntil = 460 } // the frame of 400 ms is being retried when the third finger comes
    }

    @Test
    fun `AC-82 three keys queued behind a busy Bluetooth`() = assertNeverMoves(third = 30, lift = 35) {
        busyWithLight()
        at(20) { down(0, HEAD_UP) }
        at(25) { down(1, FOOT_UP) }
    }

    /** No key was held, so nothing was cut: here it is the number of fingers alone that says no. */
    @Test
    fun `AC-82 two fingers resting outside the keys, Bluetooth free`() = assertNeverMoves(third = 500, lift = 700) {
        at(0) { down(0, null) }
        at(100) { down(1, null) }
    }
}
