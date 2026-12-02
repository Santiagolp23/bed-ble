package dev.santi.bed.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.santi.bed.BedPrefs
import dev.santi.bed.R
import dev.santi.bed.UiState
import dev.santi.bed.ble.LinkState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * AC-17: the chosen bed is remembered; "Cambiar cama" asks before forgetting.
 * Interface used: the confirmation dialog has buttons tagged change_bed_confirm and change_bed_cancel;
 * only confirming calls BedActions.changeBed() (which forgets the bed).
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h728dp-xxhdpi")
class ChangeBedTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val actions = RecordingActions()
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    private fun tapChangeBed() {
        rule.onNodeWithText(ctx.getString(R.string.action_change_bed)).performClick()
        rule.waitForIdle()
    }

    @Test
    fun `AC-17 a saved address survives a new BedPrefs instance`() {
        BedPrefs(ctx).address = "00:11:22:33:44:55"
        assertEquals("00:11:22:33:44:55", BedPrefs(ctx).address)
        BedPrefs(ctx).address = null
        assertNull(BedPrefs(ctx).address)
    }

    @Test
    fun `AC-17 Cambiar cama asks for confirmation before forgetting`() {
        // The simulated app (flavor sim) has no bed to change: it shows SIMULADO there instead (spec 006).
        org.junit.Assume.assumeFalse(dev.santi.bed.ble.Links.SIMULATED)
        rule.setContent { BedTheme { BedScreen(UiState(link = LinkState.CONNECTED), actions) } }
        tapChangeBed()
        assertEquals(emptyList(), actions.calls, "forgot the bed without asking")
        rule.onNode(isDialog()).assertExists()
        rule.onNodeWithTag("change_bed_cancel").performClick()
        rule.waitForIdle()
        assertEquals(emptyList(), actions.calls, "cancel must keep the bed")
        rule.onNode(isDialog()).assertDoesNotExist()
        tapChangeBed()
        rule.onNodeWithTag("change_bed_confirm").performClick()
        rule.waitForIdle()
        assertEquals(listOf("changeBed"), actions.calls)
    }
}
