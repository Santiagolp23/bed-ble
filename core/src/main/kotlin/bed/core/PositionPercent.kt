package bed.core

/** A position as shown: whole percent 0..100; [overMax] = the raw reading was above the measured max (spec 013). */
data class Percent(val value: Int, val overMax: Boolean)

/**
 * Head/foot position as a percent of the measured range (spec 013 AC-52/53). 100 % = the LOWER of two measured tops
 * (spec 015 AC-65), so the top always reads 100 %: head 3948 (other 3978), foot 2195 (other 2294)
 * [measured: n=2 each, real bed 2026-12-02 and 2026-12-05, /mnt/shared/bed/status-format.md]. 0 % = the flat reading: head 0, foot 12
 * [measured: n=1, docs/captures/capture-preset-stop-2026-12-01.log] (A-34). Clamped to 0..100, half rounds up.
 */
object PositionPercent {
    const val HEAD_MAX = 3948
    const val FOOT_MAX = 2195
    const val FOOT_FLAT = 12

    fun head(raw: Int): Percent = of(raw, 0, HEAD_MAX)
    fun foot(raw: Int): Percent = of(raw, FOOT_FLAT, FOOT_MAX)

    private fun of(raw: Int, flat: Int, max: Int): Percent {
        val span = (max - flat).toLong()
        val n = (raw.toLong() - flat).coerceIn(0L, span)
        val pct = (n * 200 + span) / (2 * span) // round(n * 100 / span), half up, in integers
        return Percent(pct.toInt(), overMax = raw > max)
    }
}
