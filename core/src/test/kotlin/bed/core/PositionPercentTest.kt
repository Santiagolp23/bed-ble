package bed.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Spec 013 AC-52 / AC-53 / A-34 / INV-8 and spec 015 AC-65 / A-41: raw bed position -> percent. Head 0..3948,
 * foot 12..2195 (the lower of two measured tops: head 3948 / 3978, foot 2294 / 2195 [measured: n=2 each, real bed
 * 2026-12-02 + 2026-12-05]); clamped to 0..100, whole numbers, half rounds up. Spec 015 supersedes spec 013's foot
 * max (2294), so the spec 013 tests below use 2195.
 */
class PositionPercentTest {
    /** round(num / den), half up, for num >= 0 (the spec's formula, in integers). */
    private fun roundHalfUp(num: Long, den: Long): Int = ((2 * num + den) / (2 * den)).toInt()

    private fun modelHead(raw: Int): Int = roundHalfUp(raw.toLong() * 100, 3948).coerceIn(0, 100)

    private fun modelFoot(raw: Int): Int =
        if (raw <= 12) 0 else roundHalfUp((raw - 12).toLong() * 100, 2195L - 12).coerceIn(0, 100)

    @Test
    fun `AC-52 AC-65 the measured range constants`() {
        assertEquals(3948, PositionPercent.HEAD_MAX)
        assertEquals(2195, PositionPercent.FOOT_MAX)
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
        assertEquals(Percent(50, overMax = false), PositionPercent.foot(1104))
        assertEquals(Percent(100, overMax = false), PositionPercent.foot(2195))
        assertEquals(Percent(0, overMax = false), PositionPercent.foot(0))
    }

    @Test
    fun `AC-52 rounds to the nearest whole percent`() {
        assertEquals(0, PositionPercent.head(19).value, "19 * 100 / 3948 = 0.48")
        assertEquals(1, PositionPercent.head(20).value, "20 * 100 / 3948 = 0.51")
        assertEquals(0, PositionPercent.foot(22).value, "10 * 100 / 2183 = 0.46")
        assertEquals(1, PositionPercent.foot(23).value, "11 * 100 / 2183 = 0.504")
        assertEquals(99, PositionPercent.foot(2184).value, "2172 * 100 / 2183 = 99.496")
        assertEquals(100, PositionPercent.foot(2185).value, "2173 * 100 / 2183 = 99.54")
        assertEquals(99, PositionPercent.head(3928).value, "3928 * 100 / 3948 = 99.49")
        assertEquals(100, PositionPercent.head(3929).value, "3929 * 100 / 3948 = 99.52")
    }

    @Test
    fun `AC-52 AC-65 every raw value up to the max matches the formula`() {
        for (raw in 0..3948) assertEquals(modelHead(raw), PositionPercent.head(raw).value, "head $raw")
        for (raw in 0..2195) assertEquals(modelFoot(raw), PositionPercent.foot(raw).value, "foot $raw")
        for (raw in 0..2195) assertEquals(false, PositionPercent.foot(raw).overMax, "foot $raw is not over the max")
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
        assertEquals(Percent(100, overMax = true), PositionPercent.foot(2196))
        assertEquals(Percent(100, overMax = true), PositionPercent.foot(4000))
        assertEquals(Percent(100, overMax = false), PositionPercent.foot(2195))
    }

    @Test
    fun `AC-65 the spec examples at the lower measured top`() {
        assertEquals(Percent(100, overMax = false), PositionPercent.foot(2195), "the 2026-12-05 foot top is 100 %")
        assertEquals(Percent(100, overMax = true), PositionPercent.foot(2294), "the 2026-12-02 foot top is above the max")
        assertEquals(Percent(0, overMax = false), PositionPercent.foot(12))
        assertEquals(Percent(50, overMax = false), PositionPercent.foot(1104), "1092 * 100 / 2183 = 50.02")
        assertEquals(Percent(100, overMax = false), PositionPercent.head(3948))
    }

    @Test
    fun `A-41 the higher head reading 3978 shows 100 and is flagged`() {
        assertEquals(Percent(100, overMax = true), PositionPercent.head(3978))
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
