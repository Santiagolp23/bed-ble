package dev.santi.bed.sim

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import bed.core.BedCommand
import dev.santi.bed.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/** AC-34: a hold also ends (STOP at once) when the finger slides off or the app leaves the screen. */
class CancelTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setUp() {
        rule.connected()
        rule.resetBed()
    }

    /**
     * The system's own swipe from Subir cabeza to Memoria over 2 s. The finger crosses the key's edge at a known
     * fraction of the path; the first HEAD_UP frame marks the touch-down (the app sends it within a few ms).
     * STOP must come within 100 ms of the crossing (spec 011, owner threshold [source: ha-adjustable-bed smartbed.md]).
     */
    @Test
    fun `AC-34 AC-43 sliding off a held key stops at once`() {
        val touch = SystemTouch(rule)
        val start = now()
        val exit = touch.shellSwipe("key_HEAD_UP", "key_MEMORY", 2_000)
        Thread.sleep(500)
        val frames = framesBetween(start, now())
        val down = frames.firstOrNull { it.name == "HEAD_UP" }?.t ?: fail("no HEAD_UP frame: the swipe never pressed the key")
        val crossing = down + (exit * 2_000).toLong()
        val stop = frames.firstOrNull { it.name == "STOP" && it.t > down }
        assertTrue(stop != null, "no STOP after sliding off")
        Proof.note("MEASURE slide-off->STOP n=1 worst=${stop.t - crossing} limit=100 [measured: n=1, crossing estimated from the swipe path]")
        assertTrue(stop.t - crossing <= 100, "STOP ${stop.t - crossing} ms after the finger left the key")
        assertTrue(frames.none { it.name == "HEAD_UP" && it.t > stop.t }, "HEAD_UP kept coming after the STOP")
    }

    /**
     * Android decides when an app is paused after Home (the A06 took ~0.6 s in v0.1.40, measured from before the
     * Home press); what the app controls is sending STOP as soon as it is paused or loses focus: <= 100 ms (spec 011).
     * The pause is seen through the activity's own lifecycle: the old ActivityLifecycleMonitor callback was held only
     * weakly and got collected, so the test said "never paused" while logcat showed `life=pause` (hub v0.1.55).
     */
    @Test
    fun `AC-34 AC-43 the app sends STOP as soon as it leaves the screen mid-hold`() {
        val touch = SystemTouch(rule)
        val paused = PauseWatch(rule.activity)
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()) // warmed up before the hold
        touch.down("key_FOOT_UP")
        touch.keep(1_500)
        val home = now()
        device.pressHome()
        Thread.sleep(2_000)
        paused.close()
        val pausedAt = paused.at ?: fail("the app was never paused after Home")
        val stop = framesBetween(home, home + 2_000).firstOrNull { it.name == "STOP" } ?: fail("no STOP after Home")
        Proof.note("MEASURE pause->STOP n=1 worst=${stop.t - pausedAt} limit=100 [measured: n=1] home->pause=${pausedAt - home}")
        assertTrue(stop.t - pausedAt <= 100, "STOP ${stop.t - pausedAt} ms after the app was paused")
        Proof.warn(stop.t - home < 1_500, "STOP ${stop.t - home} ms after Home (Android decides when it pauses the app)")
        assertTrue(framesBetween(stop.t + 1, home + 2_000).none { it.name == BedCommand.FOOT_UP.name }, "FOOT_UP after STOP")
    }
}
