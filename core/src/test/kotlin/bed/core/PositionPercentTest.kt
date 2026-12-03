package bed.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Spec 013 AC-52 / AC-53 / A-34 / INV-8: raw bed position -> percent. Head 0..3948, foot 12..2294
 * [measured: n=1, real bed 2026-12-02]; clamped to 0..100, whole numbers, half rounds up.
 */
class PositionPercentTest {
    /** round(num / den), half up, for num >= 0 (the spec's formula, in integers). */
    private fun roundHalfUp(num: Long, den: Long): Int = ((2 * num + den) / (2 * den)).toInt()

    private fun modelHead(raw: Int): Int = roundHalfUp(raw.toLong() * 100, 3948).coerceIn(0, 100)

    private fun modelFoot(raw: Int): Int =
        if (raw <= 12) 0 else roundHalfUp((raw - 12).toLong() * 100, 2294L - 12).coerceIn(0, 100)

    @Test
    fun `AC-52 the measured range constants`() {
        assertEquals(3948, PositionPercent.HEAD_MAX)
        assertEquals(2294, PositionPercent.FOOT_MAX)
        assertEquals(12, PositionPercent.FOOT_FLAT)
    }

    @Test
    fun `AC-52 the spec examples for head`() {
        assertEquals(Percent(0, overMax = false), PositionPercent.head(0))
        assertEquals(Percent(50, overMax = false), PositionPercent.head(1974))
        assertEquals(Percent(100, overMax = false), PositionPercent.head(3948))
    }

    @Test
    fun `AC-52 the spec examples for foot`() {
        assertEquals(Percent(0, overMax = false), PositionPercent.foot(12))
        assertEquals(Percent(50, overMax = false), PositionPercent.foot(1153))
        assertEquals(Percent(100, overMax = false), PositionPercent.foot(2294))
        assertEquals(Percent(0, overMax = false), PositionPercent.foot(0))
    }

    @Test
    fun `AC-52 rounds to the nearest whole percent`() {
        assertEquals(0, PositionPercent.head(19).value, "19 * 100 / 3948 = 0.48")
        assertEquals(1, PositionPercent.head(20).value, "20 * 100 / 3948 = 0.51")
        assertEquals(0, PositionPercent.foot(23).value, "11 * 100 / 2282 = 0.48")
        assertEquals(1, PositionPercent.foot(24).value, "12 * 100 / 2282 = 0.53")
        assertEquals(99, PositionPercent.head(3928).value, "3928 * 100 / 3948 = 99.49")
        assertEquals(100, PositionPercent.head(3929).value, "3929 * 100 / 3948 = 99.52")
    }

    @Test
    fun `AC-52 every raw value up to the max matches the formula`() {
        for (raw in 0..3948) assertEquals(modelHead(raw), PositionPercent.head(raw).value, "head $raw")
        for (raw in 0..2294) assertEquals(modelFoot(raw), PositionPercent.foot(raw).value, "foot $raw")
    }

    @Test
    fun `A-34 a flat bed reads 0 percent for head and foot`() {
        assertEquals(0, PositionPercent.head(0).value)
        assertEquals(0, PositionPercent.foot(12).value, "foot flat reads 12 on the real bed: must show 0 %, not 1 %")
        for (raw in 0..12) assertEquals(Percent(0, overMax = false), PositionPercent.foot(raw), "foot $raw")
    }

    @Test
    fun `AC-53 above the measured max shows 100 and is flagged`() {
        assertEquals(Percent(100, overMax = true), PositionPercent.head(4100))
        assertEquals(Percent(100, overMax = true), PositionPercent.head(3949))
        assertEquals(Percent(100, overMax = true), PositionPercent.foot(2295))
        assertEquals(Percent(100, overMax = true), PositionPercent.foot(4000))
        assertEquals(Percent(100, overMax = false), PositionPercent.foot(2294))
    }

    @Test
    fun `INV-8 every raw value 0 to 65535 gives 0 to 100 and overMax exactly above the max`() {
        for (raw in 0..65_535) {
            val h = PositionPercent.head(raw)
            val f = PositionPercent.foot(raw)
            assertTrue(h.value in 0..100, "head $raw -> ${h.value}")
            assertTrue(f.value in 0..100, "foot $raw -> ${f.value}")
            assertEquals(raw > PositionPercent.HEAD_MAX, h.overMax, "head $raw overMax")
            assertEquals(raw > PositionPercent.FOOT_MAX, f.overMax, "foot $raw overMax")
        }
    }
}
