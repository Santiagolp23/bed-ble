package dev.santi.bed.sim

import android.util.Log
import kotlin.test.assertTrue

/**
 * AC-44: measurements and warnings on the `BedProof` log, which `a06-sim-test.sh` copies into summary.txt.
 * Only sourced or measured limits fail a test (owner rule); an [assumption] limit only logs `WARN`.
 */
object Proof {
    const val TAG = "BedProof"

    /**
     * Logs `MEASURE <what> n= worst= median= frames_after= limit=` and fails if the worst case is over [limitMs] or
     * any motor frame came after the end. [limitMs] must be the sourced owner threshold (spec 011).
     */
    fun measure(what: String, latenciesMs: List<Long>, framesAfter: Int, limitMs: Long, extra: String = "") {
        val sorted = latenciesMs.sorted()
        val worst = sorted.lastOrNull() ?: -1
        val median = if (sorted.isEmpty()) -1 else sorted[sorted.size / 2]
        Log.i(TAG, "MEASURE $what n=${sorted.size} worst=$worst median=$median frames_after=$framesAfter limit=$limitMs " +
            "[measured: n=${sorted.size}, sim bed on this phone] all=$latenciesMs $extra".trim())
        assertTrue(sorted.isNotEmpty(), "$what: nothing measured")
        assertTrue(worst <= limitMs, "$what: worst $worst ms > $limitMs ms (all: $latenciesMs)")
        assertTrue(framesAfter == 0, "$what: $framesAfter motor frame(s) after the end")
    }

    /** An [assumption] limit: logs `WARN` when not met, never fails. */
    fun warn(ok: Boolean, msg: String) {
        if (!ok) Log.w(TAG, "WARN [assumption] $msg")
    }

    fun note(msg: String) = Log.i(TAG, msg)
}
