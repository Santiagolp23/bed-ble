package dev.santi.bed.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

/** AC-4 at the touch level: a held button always ends in release (lift) or cancel (anything else). */
@RunWith(RobolectricTestRunner::class)
class HoldButtonTest {
    @get:Rule val rule = createComposeRule()
    private val log = mutableListOf<String>()
    private var enabled by mutableStateOf(true)

    private fun setUp() {
        rule.setContent {
            Column {
                HoldButton(
                    "hold", enabled, active = false,
                    onPress = { log += "press" }, onRelease = { log += "release" }, onCancel = { log += "cancel" },
                    modifier = Modifier.size(120.dp),
                )
            }
        }
    }

    @Test
    fun `AC-4 lift sends release`() {
        setUp()
        rule.onNodeWithText("hold").performTouchInput { down(center); up() }
        assertEquals(listOf("press", "release"), log)
    }

    @Test
    fun `AC-4 sliding the finger off the button cancels`() {
        setUp()
        rule.onNodeWithText("hold").performTouchInput {
            down(center)
            moveTo(Offset(center.x, center.y + 2_000f))
            up()
        }
        assertEquals(listOf("press", "cancel"), log)
    }

    @Test
    fun `AC-4 button disabled mid-hold (link lost) cancels`() {
        setUp()
        rule.onNodeWithText("hold").performTouchInput { down(center) }
        rule.runOnIdle { enabled = false }
        rule.waitForIdle()
        assertEquals(listOf("press", "cancel"), log)
    }

    @Test
    fun `AC-4 a disabled button does nothing`() {
        enabled = false
        setUp()
        rule.onNodeWithText("hold").performTouchInput { down(center); up() }
        assertEquals(emptyList(), log)
    }

    @Test
    fun `AC-6 a tap button fires on lift only, never when the finger drags away`() {
        rule.setContent {
            TapButton("tap", enabled = true, onTap = { log += "tap" }, modifier = Modifier.size(120.dp))
        }
        rule.onNodeWithText("tap").performTouchInput { down(center); moveTo(Offset(center.x, center.y + 2_000f)); up() }
        assertEquals(emptyList(), log)
        rule.onNodeWithText("tap").performTouchInput { down(center); up() }
        assertEquals(listOf("tap"), log)
    }

    /**
     * B5 (hub, A06 sim, v0.1.47): sliding from Subir cabeza to Memoria, STOP came ~0.4 s after the finger left the
     * key: Compose keeps a press alive up to 24 dp outside the key ("extended touch padding"). A hold must end at
     * the key's visible edge.
     */
    @Test
    fun `B5 sliding just past the visible edge cancels`() {
        setUp()
        rule.onNodeWithText("hold").performTouchInput {
            down(center)
            moveTo(Offset(center.x, height + 8f)) // 8 px below the key: inside Compose's extended padding
        }
        rule.waitForIdle()
        assertEquals(listOf("press", "cancel"), log)
        rule.onNodeWithText("hold").performTouchInput { up() }
    }
}
