package dev.santi.bed.sim

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import kotlin.test.fail

/**
 * Android's own verdict on injected touches. Hub v0.1.64: `input motionevent DOWN` + `input tap` + `input motionevent
 * UP` all inject on device -1, so the tap's DOWN arrives while pointer 0 is still down. InputDispatcher drops that
 * impossible stream before any window and logs `E InputDispatcher: Inconsistent event ...` and `W InputManager: Input
 * event injection from pid N failed.` [measured: n=1, device-proof/0.1.64-sim/hub/c1b-verify-injection-logcat.txt].
 * A run where that happened says nothing about the app, so the test must say TOOL, not "no STOP".
 */
object InjectGuard {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val rejected = Regex("""Inconsistent event|Input event injection from pid \d+ failed""")
    private val epoch = Regex("""^\s*(\d+)\.(\d{3})""")

    /** Wall-clock mark (logcat `-v epoch` time) to scan from. */
    fun mark(): Long = System.currentTimeMillis()

    /** Rejection lines Android logged since [sinceMs] (wall clock). */
    fun rejections(sinceMs: Long): List<String> {
        val from = "${sinceMs / 1000}.${(sinceMs % 1000).toString().padStart(3, '0')}"
        return device.executeShellCommand("logcat -d -v epoch -T $from").lines().filter { line ->
            val m = epoch.find(line) ?: return@filter false
            rejected.containsMatchIn(line) && m.groupValues[1].toLong() * 1000 + m.groupValues[2].toLong() >= sinceMs
        }
    }

    /** Fails with a TOOL message if Android rejected any injected event since [sinceMs]. */
    fun assertAccepted(what: String, sinceMs: Long) {
        val lines = rejections(sinceMs)
        if (lines.isNotEmpty()) fail(toolMessage(what, lines))
    }

    fun toolMessage(what: String, lines: List<String>) =
        "TOOL (not an app result): Android rejected injected input in $what before it reached any window, " +
            "${lines.size} line(s): ${lines.take(4).joinToString(" | ") { it.trim() }}"
}
