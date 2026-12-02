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
 * The size of an intensity step (✏️ in the spec) is deliberately not asserted.
 */
class MassagePredictTest {
    /** A decoded-style status: everything known. */
    private fun on(sec: Int, timer: Int, mode: Int = 2, head: Int = 1, foot: Int = 1) =
        MassageStatus(on = true, timerMin = timer, head = head, foot = foot, remainingSec = sec, mode = mode)

    private fun off(mode: Int = 2) = MassageStatus(on = false, timerMin = 0, head = 0, foot = 0, remainingSec = 0, mode = mode)

    private val massageKeys = BedCommand.entries.filter { it.name.startsWith("MASSAGE_") }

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
    fun `AC-21 head or foot minus never goes below 0`() {
        val start = on(500, 10, head = 0, foot = 0)
        assertEquals(start, MassagePredict.after(start, MASSAGE_HEAD_DOWN))
        assertEquals(start, MassagePredict.after(start, MASSAGE_FOOT_DOWN))
        for (h in 0..3) for (f in 0..3) {
            val s = on(500, 10, head = h, foot = f)
            for (key in listOf(MASSAGE_HEAD_DOWN, MASSAGE_FOOT_DOWN)) {
                val p = MassagePredict.after(s, key)
                assertEquals(true, (p.head ?: -1) >= 0 && (p.foot ?: -1) >= 0, "$key from $s gave $p")
            }
        }
    }

    @Test
    fun `AC-21 a head key leaves foot, mode and time alone, and a foot key leaves head alone`() {
        val s = on(500, 10, mode = 3, head = 1, foot = 2)
        for (key in listOf(MASSAGE_HEAD_UP, MASSAGE_HEAD_DOWN)) {
            val p = MassagePredict.after(s, key)
            assertEquals(s.copy(head = p.head), p, "$key")
        }
        for (key in listOf(MASSAGE_FOOT_UP, MASSAGE_FOOT_DOWN)) {
            val p = MassagePredict.after(s, key)
            assertEquals(s.copy(foot = p.foot), p, "$key")
        }
    }

    @Test
    fun `AC-27 MODE_NEXT adds one without a maximum and MODE_PREV never goes below 1`() {
        // Supersedes AC-21's 1-2-3-1 cycle: the real bed went from mode 3 to 4 (device run of v0.1.29).
        for (m in 1..6) {
            val s = on(500, 10, mode = m)
            assertEquals(s.copy(mode = m + 1), MassagePredict.after(s, MASSAGE_MODE_NEXT), "next from $m")
            assertEquals(s.copy(mode = maxOf(1, m - 1)), MassagePredict.after(s, MASSAGE_MODE_PREV), "prev from $m")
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
