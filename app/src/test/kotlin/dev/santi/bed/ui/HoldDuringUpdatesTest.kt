package dev.santi.bed.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import bed.core.BedCommand
import bed.core.MassageStatus
import dev.santi.bed.MassageView
import dev.santi.bed.UiState
import dev.santi.bed.ble.LinkState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/**
 * B1 (owner, v0.1.34: "holding Subir cabeza stops after a while"). A held motor key must not be cancelled
 * (cancel = STOP) when the screen recomposes during the hold: massage status replies every 2 s, the active
 * key highlight, a status message.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h728dp-xxhdpi")
class HoldDuringUpdatesTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val actions = RecordingActions()
    private var ui by mutableStateOf(UiState(link = LinkState.CONNECTED))

    private fun massage(sec: Int) = MassageView(MassageStatus(true, 10, 1, 1, sec, 2), fromBed = true)

    @Test
    fun `B1 holding Subir cabeza survives status updates, the active highlight and messages`() {
        rule.setContent { BedTheme { BedScreen(ui, actions) } }
        rule.onNodeWithTag("key_HEAD_UP").performTouchInput { down(center) }
        rule.waitForIdle()
        for (i in 0 until 20) { // 10 s of updates at the 2 s poll rate, compressed
            ui = ui.copy(
                massage = massage(599 - i),
                active = if (i % 2 == 0) BedCommand.HEAD_UP else null,
                message = if (i == 7) dev.santi.bed.R.string.msg_cap else null,
            )
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
        }
        assertEquals(listOf("press HEAD_UP"), actions.calls, "the hold was cancelled by a recomposition")
        rule.onNodeWithTag("key_HEAD_UP").performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(listOf("press HEAD_UP", "release HEAD_UP"), actions.calls)
    }
}
