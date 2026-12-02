package dev.santi.bed.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import bed.core.MassageStatus
import dev.santi.bed.MassageView
import dev.santi.bed.R
import dev.santi.bed.UiState
import dev.santi.bed.ble.LinkState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * AC-18: with the decoder unverified, the ON/OFF key shows the app model with the "según la app" note,
 * and the timer LEDs stay off unless the decoder reports a timer.
 * Interface used: UiState.massage = MassageView(status, fromBed); LED "on" = Selected semantics.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h728dp-xxhdpi")
class MassageStatusUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val actions = RecordingActions()
    private var ui by mutableStateOf(UiState(link = LinkState.CONNECTED))

    private fun appModel(on: Boolean?) = MassageView(MassageStatus(on, null, null, null), fromBed = false)

    private fun show(massage: MassageView) {
        ui = UiState(link = LinkState.CONNECTED, massage = massage)
        rule.waitForIdle()
    }

    private fun start(massage: MassageView) {
        ui = UiState(link = LinkState.CONNECTED, massage = massage)
        rule.setContent { BedTheme { BedScreen(ui, actions) } }
        rule.waitForIdle()
    }

    private fun node(tag: String): SemanticsNode = rule.tagged(tag)[tag] ?: error("no node tagged $tag")

    /** What the ON/OFF key tells the user: its state description, toggle/selected state and text. */
    private fun toggleLooks(): String {
        val n = node("key_MASSAGE_TOGGLE")
        val c = n.config
        return listOf(
            c.getOrNull(SemanticsProperties.StateDescription),
            c.getOrNull(SemanticsProperties.ToggleableState),
            c.getOrNull(SemanticsProperties.Selected),
            allText(n),
        ).joinToString("|")
    }

    private fun ledOn(tag: String) = node(tag).config.getOrNull(SemanticsProperties.Selected) == true

    private fun appStrings(): Set<String> {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        return R.string::class.java.fields.map { ctx.getString(it.getInt(null)) }.toSet()
    }

    @Test
    fun `AC-18 the app model shows the note from strings_xml`() {
        start(appModel(on = true))
        val note = allText(node("massage_source_note")).trim()
        assertTrue(note.isNotEmpty(), "massage_source_note has no text")
        assertTrue(note in appStrings(), "note '$note' is not a string resource (hard-coded copy?)")
    }

    @Test
    fun `AC-18 the ON-OFF key shows the app model - on, off and unknown look different`() {
        start(appModel(on = true))
        val on = toggleLooks()
        show(appModel(on = false))
        val off = toggleLooks()
        show(appModel(on = null))
        val unknown = toggleLooks()
        assertNotEquals(on, off, "on and off look the same")
        assertNotEquals(unknown, on, "unknown looks like on")
        assertNotEquals(unknown, off, "unknown looks like off")
    }

    @Test
    fun `AC-18 timer LEDs stay off with the app model`() {
        start(appModel(on = true))
        for (led in listOf("led_10", "led_20", "led_30")) assertTrue(!ledOn(led), "$led is lit without a decoder timer")
        show(appModel(on = null))
        for (led in listOf("led_10", "led_20", "led_30")) assertTrue(!ledOn(led), "$led is lit without a decoder timer")
    }

    @Test
    fun `AC-18 a timer reported by the decoder lights its LED only`() {
        start(MassageView(MassageStatus(true, 20, null, null), fromBed = true))
        assertEquals(listOf(false, true, false), listOf("led_10", "led_20", "led_30").map(::ledOn))
    }
}
