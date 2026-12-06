package dev.santi.bed.testkit

sealed class FocusResult {
    data class Ok(val backs: Int) : FocusResult()
    /** A known pop-up kept the focus: the run says nothing about the app. */
    data class Stolen(val window: String) : FocusResult()
    /** An app failure, or a doubt. */
    data class Fail(val reason: String) : FocusResult()
}

/**
 * Spec 015 AC-67: before a device test, make sure our app has the window focus. A system window (Samsung's
 * "Circle to Search" tip, `SearcleTip`, hub run 20261205-233656) can take it after a Home press; then every later
 * test failed at its own focus wait without touching the app. The guard waits [SETTLE_MS] for the app to get focus
 * by itself (A-39: a BACK on the app would close it); still not → saves `dumpsys window` and a screenshot as proof.
 * Spec 016 AC-71: it presses BACK (up to [MAX_BACKS] times) only on a [KNOWN] pop-up, with the app alive and no crash
 * in the log; the pop-up stays → [FocusResult.Stolen], the caller ends the run. Anything else → [FocusResult.Fail]: an
 * app crash must not read as a pop-up, and a BACK could erase its dialog. Shell twin: device/lib/focus-guard.sh.
 * Pure Kotlin with injected shell/clock, so the JVM test drives it with a fake adb.
 */
class FocusGuard(
    private val dumpsys: () -> String,
    private val back: () -> Unit,
    private val save: (attempt: Int, dump: String) -> Unit,
    private val screenshot: (attempt: Int) -> Unit,
    private val alive: () -> Boolean,
    private val crashLog: () -> String,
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
            screenshot(backs + 1)
            doubt(window)?.let {
                log("FOCUS-FAIL $it")
                return FocusResult.Fail(it)
            }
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

    /** Why a BACK is not allowed with [window] focused, or null if it is. */
    private fun doubt(window: String): String? {
        if (!alive()) return "the app is not running (focus: $window)"
        val log = runCatching(crashLog).getOrDefault("")
        val hit = crash(log)
        return when {
            log.isBlank() -> "cannot read the crash log (focus: $window)"
            hit != null -> "the app crashed or hung (focus: $window): $hit"
            window !in KNOWN -> "the app lost the screen to $window"
            else -> null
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

        const val PKG = "dev.santi.bed.sim"

        /** The only windows we press BACK on, by exact name. Keep equal to FOCUS_KNOWN in focus-guard.sh. */
        val KNOWN = setOf(
            "SearcleTip",
            "com.google.android.googlequicksearchbox/com.google.android.apps.lens.ContextualSearchEntrypoint",
        )
        private val CRASH = PKG.replace(".", "\\.").let { p ->
            Regex("""AndroidRuntime *: Process: $p,|am_(crash|anr) *: \[\d+,\d+,$p,|ANR in $p( |$)|>>> $p <<<""")
        }

        /** The first line of a `logcat -b crash,system,events` that says the sim app, exactly, crashed or hung. */
        fun crash(log: String): String? = log.lineSequence().map { it.trim() }.firstOrNull { CRASH.containsMatchIn(it) }

        /** The sim app only: the real one (`dev.santi.bed/...`) is not the app under test. */
        fun isApp(name: String?): Boolean = name != null && name.startsWith("$PKG/")
    }
}
