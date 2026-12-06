package dev.santi.bed.testkit

sealed class FocusResult {
    data class Ok(val backs: Int) : FocusResult()
    data class Stolen(val window: String) : FocusResult()
}

/**
 * Spec 015 AC-67: before a device test, make sure our app has the window focus. A system window (Samsung's
 * "Circle to Search" tip, `SearcleTip`, hub run 20261205-233656) can take it after a Home press; then every later
 * test failed at its own focus wait without touching the app. The guard waits [SETTLE_MS] for the app to get focus
 * by itself (A-39: a BACK on the app would close it), then presses BACK up to [MAX_BACKS] times, saving each
 * `dumpsys window` as proof. Still not the app → [FocusResult.Stolen]; the caller ends the run.
 * Pure Kotlin with injected shell/clock, so the JVM test drives it with a fake adb.
 */
class FocusGuard(
    private val dumpsys: () -> String,
    private val back: () -> Unit,
    private val save: (attempt: Int, dump: String) -> Unit,
    private val log: (String) -> Unit,
    private val sleep: (Long) -> Unit,
    private val now: () -> Long,
) {
    fun ensure(): FocusResult {
        var backs = 0
        while (true) {
            val dump = settle() ?: return FocusResult.Ok(backs)
            val window = focus(dump) ?: "null"
            save(backs + 1, dump)
            if (backs == MAX_BACKS) {
                log("FOCUS-ABORT foco robado por $window")
                return FocusResult.Stolen(window)
            }
            log("FOCUS-GUARD try=${backs + 1} focus=$window")
            back()
            backs++
            sleep(AFTER_BACK_MS)
        }
    }

    /** Polls until the app has focus (null) or [SETTLE_MS] passed; returns the last non-app dumpsys. */
    private fun settle(): String? {
        val end = now() + SETTLE_MS
        while (true) {
            val dump = dumpsys()
            if (isApp(focus(dump))) return null
            if (now() >= end) return dump
            sleep(POLL_MS)
        }
    }

    companion object {
        const val SETTLE_MS = 2_000L
        const val AFTER_BACK_MS = 700L
        const val MAX_BACKS = 3
        private const val POLL_MS = 100L
        private val TOKEN = Regex("""^Window\{[0-9a-f]+ u\d+ (.+)\}$""")

        private val DISPLAY = Regex("""^Display: mDisplayId=(\d+)""")
        private val TOP_DISPLAY = Regex("""^mTopFocusedDisplayId=(-?\d+)""")

        /**
         * The focused window's name from `dumpsys window` (`mCurrentFocus=Window{<hash> u0 <name>}`), or null.
         * Each display has its own `mCurrentFocus`; the scrcpy mirror adds a virtual display (id 11 on the A06, focus
         * null) listed BEFORE display 0 (hub 0.1.77). So read the display named by `mTopFocusedDisplayId`, else
         * display 0, else (a dump without `Display:` headers) the first `mCurrentFocus` line.
         */
        fun focus(dump: String): String? {
            var display: Int? = null
            var top: Int? = null
            var first: String? = null
            val byDisplay = mutableMapOf<Int, String>()
            for (line in dump.lineSequence().map { it.trim() }) {
                DISPLAY.find(line)?.let { display = it.groupValues[1].toInt() }
                TOP_DISPLAY.find(line)?.let { top = it.groupValues[1].toInt() }
                if (!line.startsWith("mCurrentFocus=")) continue
                val value = line.removePrefix("mCurrentFocus=").trim()
                if (first == null) first = value
                display?.let { byDisplay.putIfAbsent(it, value) }
            }
            val raw = top?.let { byDisplay[it] } ?: byDisplay[0] ?: first ?: return null
            if (raw.isEmpty() || raw == "null") return null
            return TOKEN.find(raw)?.groupValues?.get(1) ?: raw
        }

        /** Our app: the real one (`dev.santi.bed/...`) or the sim (`dev.santi.bed.sim/...`). */
        fun isApp(name: String?): Boolean = name != null && name.startsWith("dev.santi.bed")
    }
}
