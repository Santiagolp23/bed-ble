package bed.core

import bed.core.BedCommand.MASSAGE_FOOT_DOWN
import bed.core.BedCommand.MASSAGE_FOOT_UP
import bed.core.BedCommand.MASSAGE_HEAD_DOWN
import bed.core.BedCommand.MASSAGE_HEAD_UP
import bed.core.BedCommand.MASSAGE_MODE_NEXT
import bed.core.BedCommand.MASSAGE_MODE_PREV
import bed.core.BedCommand.MASSAGE_TIMER
import bed.core.BedCommand.MASSAGE_TOGGLE
import org.junit.Test
import kotlin.test.assertEquals

/**
 * AC-21: the state predicted right after a massage key, shown until the bed confirms.
 * AC-32 (spec 006) supersedes the level and mode cases: those keys predict no change in level or mode
 * (the screen marks them pending until the bed replies); only on/off and the timer cycle are predicted.
 */
class MassagePredictTest {
    /** A decoded-style status: everything known. */
    private fun on(sec: Int, timer: Int, mode: Int = 2, head: Int = 1, foot: Int = 1) =
        MassageStatus(on = true, timerMin = timer, head = head, foot = foot, remainingSec = sec, mode = mode)

    private fun off(mode: Int = 2) = MassageStatus(on = false, timerMin = 0, head = 0, foot = 0, remainingSec = 0, mode = mode)

    private val massageKeys = BedCommand.entries.filter { it.name.startsWith("MASSAGE_") }
    private val levelKeys = listOf(MASSAGE_HEAD_UP, MASSAGE_HEAD_DOWN, MASSAGE_FOOT_UP, MASSAGE_FOOT_DOWN)
    private val modeKeys = listOf(MASSAGE_MODE_NEXT, MASSAGE_MODE_PREV)

    /** Every "on" status with modes 1..6 and levels 0..3. */
    private val onGrid = (1..6).flatMap { m -> (0..3).flatMap { h -> (0..3).map { f -> on(500, 10, mode = m, head = h, foot = f) } } }

    private fun assertStartsAt10Min(s: MassageStatus, what: String) {
        assertEquals(true, s.on, "$what: on")
        assertEquals(599, s.remainingSec, "$what: seconds left")
        assertEquals(10, s.timerMin, "$what: timer light")
    }

    @Test
    fun `AC-21 MASSAGE_TOGGLE from on predicts off with levels cleared and the mode kept`() {
        for (mode in 1..3) {
            assertEquals(off(mode), MassagePredict.after(on(1500, 30, mode = mode, head = 3, foot = 2), MASSAGE_TOGGLE))
        }
    }

    @Test
    fun `AC-21 MASSAGE_TOGGLE from off predicts on with 599 s`() {
        val p = MassagePredict.after(off(mode = 3), MASSAGE_TOGGLE)
        assertStartsAt10Min(p, "toggle from off")
        assertEquals(3, p.mode, "mode kept")
    }

    @Test
    fun `AC-21 MASSAGE_TIMER when on steps 10 to 20 to 30 to off`() {
        assertEquals(on(1199, 20), MassagePredict.after(on(577, 10), MASSAGE_TIMER))
        assertEquals(on(1799, 30), MassagePredict.after(on(1197, 20), MASSAGE_TIMER))
        val fromThirty = MassagePredict.after(on(1796, 30), MASSAGE_TIMER)
        assertEquals(false, fromThirty.on, "30 -> off")
        assertEquals(0, fromThirty.remainingSec, "30 -> off: seconds left")
        assertEquals(0, fromThirty.timerMin, "30 -> off: no light")
    }

    @Test
    fun `AC-21 MASSAGE_TIMER when off changes nothing`() {
        for (mode in 1..3) assertEquals(off(mode), MassagePredict.after(off(mode), MASSAGE_TIMER))
    }

    @Test
    fun `AC-21 head or foot plus from off starts massage at 10 min`() {
        for (key in listOf(MASSAGE_HEAD_UP, MASSAGE_FOOT_UP)) {
            assertStartsAt10Min(MassagePredict.after(off(), key), "$key from off")
        }
    }

    @Test
    fun `AC-21 head or foot minus while on changes nothing (superseded by AC-32)`() {
        for (s in onGrid) {
            for (key in listOf(MASSAGE_HEAD_DOWN, MASSAGE_FOOT_DOWN)) assertEquals(s, MassagePredict.after(s, key), "$key from $s")
        }
    }

    @Test
    fun `AC-21 a level key while on leaves every field alone (superseded by AC-32)`() {
        val s = on(500, 10, mode = 3, head = 1, foot = 2)
        for (key in levelKeys) assertEquals(s, MassagePredict.after(s, key), "$key")
    }

    @Test
    fun `AC-27 MODE_NEXT and MODE_PREV leave the mode to the bed (superseded by AC-32)`() {
        for (s in onGrid + (1..6).map { off(it) }) {
            for (key in modeKeys) assertEquals(s, MassagePredict.after(s, key), "$key from $s")
        }
    }

    @Test
    fun `AC-32 level and mode keys never change head, foot or mode`() {
        for (s in onGrid + (1..6).map { off(it) }) {
            for (key in levelKeys + modeKeys) {
                val p = MassagePredict.after(s, key)
                assertEquals(Triple(s.head, s.foot, s.mode), Triple(p.head, p.foot, p.mode), "$key from $s gave $p")
            }
        }
    }

    @Test
    fun `AC-32 head or foot plus from off predicts on at 10 min with levels and mode unchanged`() {
        for (mode in 1..4) {
            val s = off(mode)
            for (key in listOf(MASSAGE_HEAD_UP, MASSAGE_FOOT_UP)) {
                val p = MassagePredict.after(s, key)
                assertEquals(s.copy(on = true, remainingSec = 599, timerMin = 10), p, "$key from $s")
            }
        }
    }

    @Test
    fun `AC-32 head or foot minus from off predicts nothing`() {
        for (mode in 1..4) {
            for (key in listOf(MASSAGE_HEAD_DOWN, MASSAGE_FOOT_DOWN)) assertEquals(off(mode), MassagePredict.after(off(mode), key), "$key")
        }
    }

    @Test
    fun `AC-21 allOff predicts off with levels cleared and the mode kept`() {
        for (mode in 1..3) {
            assertEquals(off(mode), MassagePredict.allOff(on(1199, 20, mode = mode, head = 2, foot = 3)))
            assertEquals(off(mode), MassagePredict.allOff(off(mode)))
        }
    }

    @Test
    fun `AC-21 from UNKNOWN every massage key predicts UNKNOWN`() {
        for (key in massageKeys) assertEquals(MassageStatus.UNKNOWN, MassagePredict.after(MassageStatus.UNKNOWN, key), "$key")
    }
}
