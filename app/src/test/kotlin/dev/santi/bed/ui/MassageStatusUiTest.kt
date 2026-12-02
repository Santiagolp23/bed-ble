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
 * AC-18: the ON/OFF key shows the massage state, and the timer LEDs stay off unless the decoder reports a timer.
 * Spec 004 changed the note: it shows only when the bed's state is stale ("Sin respuesta de la cama"),
 * never for the app's own record ("según la app" is gone).
 * Interface used: UiState.massage = MassageView(status, fromBed, stale); LED "on" = Selected semantics.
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

    /** The note's text, or "" when the note is not on screen. */
    private fun noteText(): String = rule.tagged("massage_source_note")["massage_source_note"]?.let { allText(it).trim() } ?: ""

    @Test
    fun `AC-18 the note shows only when stale, with text from strings_xml`() {
        val bedOn = MassageStatus(true, 10, 1, 1, 599, 1)
        start(MassageView(bedOn, fromBed = true, stale = true))
        val note = noteText()
        assertTrue(note.isNotEmpty(), "massage_source_note has no text while stale")
        assertTrue(note in appStrings(), "note '$note' is not a string resource (hard-coded copy?)")
        show(MassageView(bedOn, fromBed = true, stale = false))
        assertEquals("", noteText(), "note shown with a fresh bed state")
        show(appModel(on = true))
        assertEquals("", noteText(), "note shown for the app's own record")
        show(MassageView(MassageStatus.UNKNOWN, fromBed = false))
        assertEquals("", noteText(), "note shown before anything was received")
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
