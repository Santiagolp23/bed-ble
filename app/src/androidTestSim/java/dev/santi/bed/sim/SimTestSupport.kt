package dev.santi.bed.sim

import android.os.SystemClock
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.test.ext.junit.rules.ActivityScenarioRule
import bed.core.BedCommand
import bed.core.FakeBed
import dev.santi.bed.MainActivity
import dev.santi.bed.ble.Links
import kotlin.test.assertTrue
import kotlin.test.fail

typealias SimRule = AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>

/** The simulated bed inside the app under test (same process). */
val bed: FakeBed get() = Links.bed ?: fail("no simulated bed: is this the sim flavor?")

fun now(): Long = SystemClock.uptimeMillis()

/** Waits (real time) until [cond] holds, or fails with [what]. */
fun waitFor(what: String, timeoutMs: Long = 3_000, cond: () -> Boolean) {
    val end = now() + timeoutMs
    while (now() < end) {
        if (cond()) return
        Thread.sleep(20)
    }
    assertTrue(cond(), "timed out after $timeoutMs ms: $what")
}

/** Opens the app and waits until it is connected to the simulated bed. */
fun SimRule.connected() {
    val want = activity.getString(dev.santi.bed.R.string.status_connected)
    waitFor("status '$want'", 5_000) { runCatching { tagText("status_chip") }.getOrNull() == want }
    // Touches injected while the window is still animating in got lost (v0.1.47 ScreenTest: no tap reached the
    // app ~1 s after focus). Wait for focus and idle; the script also turns animations off for the run.
    guardFocus()
    waitFor("window focus", 5_000) { activity.hasWindowFocus() }
    androidx.test.uiautomator.UiDevice.getInstance(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation())
        .waitForIdle(2_000)
}

fun text(config: androidx.compose.ui.semantics.SemanticsConfiguration): String =
    config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text } ?: ""

/** Text of the node tagged [tag] (unmerged). */
fun SimRule.tagText(tag: String): String =
    onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, tag), useUnmergedTree = true)
        .fetchSemanticsNodes().joinToString(" ") { text(it.config) }

/** Taps go through the system input pipeline (see [SystemTouch]), not Compose's test injector. */
fun SimRule.tap(cmd: BedCommand) = tapTag("key_${cmd.name}")

fun SimRule.tapTag(tag: String) = SystemTouch(this).tap(tag)

/** Frames the bed received in [from, to], by name. */
fun framesBetween(from: Long, to: Long): List<FakeBed.Frame> = bed.frames.filter { it.t in from..to }

/** Massage off and motors still, so each test starts from a known state. */
fun SimRule.resetBed() {
    tapTag("key_STOP_ALL")
    waitFor("massage off") { !bed.massageOn }
    Thread.sleep(400)
}

/**
 * Starts massage, so status replies change every 2 s during the test (they caused recompositions).
 * Waits until the key's own STOP has gone out: a key pressed earlier pre-empts with a STOP (AC-7), which the
 * v0.1.40 hold tests mistook for an early STOP.
 */
fun SimRule.startMassage() {
    if (!bed.massageOn) tap(BedCommand.MASSAGE_TOGGLE)
    waitFor("massage on") { bed.massageOn }
    Thread.sleep(400)
}

/**
 * Spec 015 AC-67: a system pop-up (SearcleTip after Home, hub 0.1.73) must not fail every later test. BACK up to 3
 * times; still stolen → log FOCUS-ABORT and end the instrumentation (a06-sim-test.sh reports ABORTADA, exit 3).
 * Spec 016 AC-71: anything that is not a known pop-up fails this test instead.
 * Dumps go to the app's external files (`focus-guard/`), pulled by the script.
 */
fun SimRule.guardFocus() {
    val inst = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
    val device = androidx.test.uiautomator.UiDevice.getInstance(inst)
    val dir = java.io.File(activity.getExternalFilesDir(null), "focus-guard").apply { mkdirs() }
    val stamp = now()
    val result = dev.santi.bed.testkit.FocusGuard(
        dumpsys = { device.executeShellCommand("dumpsys window") },
        back = { device.pressBack() },
        save = { n, dump -> runCatching { java.io.File(dir, "focus-guard-$stamp-$n.txt").writeText(dump) } },
        screenshot = { n -> runCatching { device.takeScreenshot(java.io.File(dir, "focus-guard-$stamp-$n.png")) } },
        alive = { device.executeShellCommand("pidof ${dev.santi.bed.testkit.FocusGuard.PKG}").isNotBlank() },
        crashLog = { device.executeShellCommand("logcat -d -b crash,system,events") },
        log = { Proof.note(it) },
        sleep = { Thread.sleep(it) },
        now = ::now,
    ).ensure()
    if (result is dev.santi.bed.testkit.FocusResult.Fail) fail("focus guard: ${result.reason}")
    if (result is dev.santi.bed.testkit.FocusResult.Stolen) {
        Thread.sleep(300) // let logd take the FOCUS-ABORT line before the process goes
        android.os.Process.killProcess(android.os.Process.myPid())
    }
}
