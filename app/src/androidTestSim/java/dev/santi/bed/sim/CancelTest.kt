package dev.santi.bed.sim

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import bed.core.BedCommand
import dev.santi.bed.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertTrue

/** AC-34: a hold also ends (STOP at once) when the finger slides off or the app goes to the background. */
class CancelTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setUp() {
        rule.connected()
        rule.resetBed()
    }

    @Test
    fun `AC-34 sliding off a held key stops at once`() {
        val node = rule.onNodeWithTag("key_HEAD_UP")
        node.performTouchInput { down(center) }
        Thread.sleep(1_500)
        val t = now()
        node.performTouchInput { moveTo(Offset(center.x, center.y + 3_000f)) }
        Thread.sleep(500)
        node.performTouchInput { up() }
        val stop = framesBetween(t, t + 500).firstOrNull { it.name == "STOP" }
        assertTrue(stop != null && stop.t - t < 200, "no STOP within 200 ms of sliding off")
        assertTrue(framesBetween(t + 200, t + 500).none { it.name == "HEAD_UP" }, "HEAD_UP kept coming after slide-off")
    }

    @Test
    fun `AC-34 sending the app to the background mid-hold stops at once`() {
        rule.onNodeWithTag("key_FOOT_UP").performTouchInput { down(center) }
        Thread.sleep(1_500)
        val t = now()
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressHome()
        Thread.sleep(1_000)
        val stop = framesBetween(t, t + 1_000).firstOrNull { it.name == "STOP" }
        assertTrue(stop != null && stop.t - t < 500, "no STOP within 500 ms of going to the background")
        assertTrue(framesBetween(stop.t + 1, t + 1_000).none { it.name == BedCommand.FOOT_UP.name }, "FOOT_UP after STOP")
    }
}
