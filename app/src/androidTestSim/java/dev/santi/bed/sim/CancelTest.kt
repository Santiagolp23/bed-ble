package dev.santi.bed.sim

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.UiDevice
import bed.core.BedCommand
import dev.santi.bed.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertTrue

/** AC-34: a hold also ends (STOP at once) when the finger slides off or the app leaves the screen. */
class CancelTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setUp() {
        rule.connected()
        rule.resetBed()
    }

    @Test
    fun `AC-34 sliding off a held key stops at once`() {
        val touch = SystemTouch(rule)
        touch.down("key_HEAD_UP")
        touch.keep(1_500)
        val t = now()
        touch.moveTo("key_MEMORY") // off the key, still on screen
        touch.keep(500)
        touch.up()
        val stop = framesBetween(t, t + 500).firstOrNull { it.name == "STOP" }
        assertTrue(stop != null && stop.t - t < 200, "no STOP within 200 ms of sliding off")
        assertTrue(framesBetween(t + 200, t + 500).none { it.name == "HEAD_UP" }, "HEAD_UP kept coming after slide-off")
    }

    /**
     * Android decides when an app is paused after Home (the A06 took ~0.6 s in v0.1.40, measured from before the
     * Home press); what the app controls is sending STOP as soon as it is paused or loses focus.
     */
    @Test
    fun `AC-34 the app sends STOP as soon as it leaves the screen mid-hold`() {
        val touch = SystemTouch(rule)
        val pausedAt = java.util.concurrent.atomic.AtomicLong(0) // written on the main thread, read here
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        val callback = { _: android.app.Activity, stage: Stage -> if (stage == Stage.PAUSED) pausedAt.compareAndSet(0, now()) }
        InstrumentationRegistry.getInstrumentation().runOnMainSync { monitor.addLifecycleCallback(callback) }
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()) // warmed up before the hold
        touch.down("key_FOOT_UP")
        touch.keep(1_500)
        val home = now()
        device.pressHome()
        Thread.sleep(2_000)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { monitor.removeLifecycleCallback(callback) }
        val stop = framesBetween(home, home + 2_000).firstOrNull { it.name == "STOP" }
        assertTrue(stop != null, "no STOP after Home")
        assertTrue(pausedAt.get() != 0L, "the app was never paused after Home")
        assertTrue(stop.t - pausedAt.get() < 150, "STOP ${stop.t - pausedAt.get()} ms after the app was paused")
        assertTrue(stop.t - home < 1_500, "STOP ${stop.t - home} ms after Home")
        assertTrue(framesBetween(stop.t + 1, home + 2_000).none { it.name == BedCommand.FOOT_UP.name }, "FOOT_UP after STOP")
    }
}
