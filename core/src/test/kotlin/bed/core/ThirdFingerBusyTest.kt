package bed.core

import bed.core.BedCommand.FLAT
import bed.core.BedCommand.FOOT_UP
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.TILT_UP
import bed.core.BedCommand.ZERO_G
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** H-7, AC-94 (spec 019): a third finger stops everything, Bluetooth busy or not. */
class ThirdFingerBusyTest {
    /** Bluetooth busy 5 to 65 ms. */
    private fun scene(first: BedCommand?): List<Pair<Long, String>> {
        val rig = RemoteRig()
        rig.busyWithLight()
        rig.at(20) { down(0, first) }
        rig.at(25) { down(1, null) }
        rig.at(30) { down(2, TILT_UP) }
        rig.at(35) { up(1) }
        return rig.run(5_000).moving()
    }

    @Test
    fun `H-7 AC-94 two fingers resting outside the keys, third on a motor key, Bluetooth busy`() = assertEquals(emptyList(), scene(null))

    @Test
    fun `H-7 AC-94 one key already cut by a second finger, third on a motor key, Bluetooth busy`() = assertEquals(emptyList(), scene(HEAD_UP))

    private val someKeys = listOf(null, HEAD_UP, FLAT)
    private val lastKeys = listOf(null, TILT_UP, ZERO_G, BedCommand.MASSAGE_TOGGLE, BedCommand.STOP)
    private val lifts = listOf(listOf(0, 1, 2), listOf(2, 1, 0), listOf(1, 2, 0), listOf(2), listOf(1), listOf(0))

    /** All combinations of what is under the three fingers and which lift first, before and after the queue runs. */
    private fun moved(busy: Boolean, third: List<BedCommand?>, liftAt: Long): Map<String, List<Pair<Long, String>>> {
        val cases = someKeys.flatMap { a -> (someKeys + FOOT_UP).flatMap { b -> third.flatMap { c -> lifts.map { listOf(a, b, c) to it } } } }
        return movedBy(cases, { (keys, lift) -> "$keys lifting $lift" }) { (keys, lift) ->
            val rig = RemoteRig()
            if (busy) rig.busyWithLight()
            keys.forEachIndexed { id, key -> rig.at(20L + 5 * id) { down(id, key) } } // the third at 30 ms
            lift.forEachIndexed { i, id -> rig.at(liftAt + 2 * i) { up(id) } }
            rig.run(5_000).moving(if (busy) 0 else 30)
        }
    }

    @Test
    fun `H-7 AC-94 Bluetooth busy, none of the three moves the bed, lifted before it is free`() =
        assertEquals(emptyMap(), moved(busy = true, lastKeys, liftAt = 35))

    @Test
    fun `H-7 AC-94 Bluetooth busy, none of the three moves the bed, lifted later`() =
        assertEquals(emptyMap(), moved(busy = true, lastKeys, liftAt = 500))

    @Test
    fun `H-7 AC-94 Bluetooth free, none of the three moves the bed`() =
        assertEquals(emptyMap(), moved(busy = false, lastKeys, liftAt = 500))

    @Test
    fun `H-7 AC-94 the third finger's own preset, lifted, does nothing`() {
        for (busy in listOf(false, true)) {
            val rig = RemoteRig()
            if (busy) rig.busyWithLight()
            rig.at(20) { down(0, null) }
            rig.at(25) { down(1, null) }
            rig.at(30) { down(2, ZERO_G) }
            rig.at(40) { up(2) }
            assertEquals(emptyList(), rig.run(5_000).moving(), "busy=$busy")
        }
    }

    @Test
    fun `H-7 AC-94 third finger outside the keys, presets under the other two do nothing on lift`() {
        val rig = RemoteRig()
        rig.busyWithLight()
        rig.at(20) { down(0, FLAT) }
        rig.at(25) { down(1, ZERO_G) }
        rig.at(30) { down(2, null) }
        rig.at(35) { up(2) }
        rig.at(40) { up(0) }
        rig.at(1_000) { up(1) }
        assertEquals(emptyList(), rig.run(5_000).moving())
    }

    @Test
    fun `AC-94 after lifting all, a fresh press moves the bed`() {
        for (busy in listOf(false, true)) for (key in listOf(HEAD_UP, FLAT)) {
            val rig = RemoteRig()
            if (busy) rig.busyWithLight()
            rig.at(20) { down(0, null) }
            rig.at(25) { down(1, FLAT) }
            rig.at(30) { down(2, TILT_UP) }
            rig.at(200) { listOf(0, 1, 2).forEach { up(it) } }
            rig.at(1_000) { down(0, key) }
            rig.at(1_100) { up(0) }
            rig.run(5_000)
            assertEquals(setOf(key.lower()), rig.hexesMoving(), "busy=$busy $key")
        }
    }

    @Test
    fun `AC-94 with one of the three still resting, a fresh press moves the bed`() {
        val rig = RemoteRig()
        rig.at(20) { down(0, null) }
        rig.at(25) { down(1, null) }
        rig.at(30) { down(2, TILT_UP) }
        rig.at(200) { up(1); up(2) }
        rig.at(1_000) { down(1, HEAD_UP) }
        rig.run(2_000)
        assertTrue(rig.moving().isNotEmpty(), "the fresh press moves")
        assertEquals(setOf(HEAD_UP.lower()), rig.hexesMoving())
    }
}
