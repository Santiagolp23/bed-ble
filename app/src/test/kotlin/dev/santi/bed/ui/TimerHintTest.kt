package dev.santi.bed.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import bed.core.MassageStatus
import dev.santi.bed.MassageView
import dev.santi.bed.UiState
import dev.santi.bed.ble.LinkState
import dev.santi.bed.testkit.LONGEST_MASSAGE
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * AC-63 (spec 014): with massage off, Temporizador shows the hint "enciende el masaje" (tag massage_timer_hint) and
 * says it as its state description; a tap still sends MASSAGE_TIMER (A-37: the bed ignores it, like the remote).
 * With massage on or the state unknown: no hint. (The 0.35 dimmed look is display only: see the s014 screenshots.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h800dp-xhdpi")
class TimerHintTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val actions = RecordingActions()
    private val context: Context = ApplicationProvider.getApplicationContext()

    private val off = MassageView(MassageStatus(on = false, timerMin = 0, head = 0, foot = 0, remainingSec = 0, mode = 1), fromBed = true)
    private val unknown = MassageView(MassageStatus(on = null, timerMin = null, head = null, foot = null), fromBed = true)

    /** R.string.massage_timer_needs_on, looked up by name so the other tests compile before it exists. */
    private fun hint(): String {
        val id = context.resources.getIdentifier("massage_timer_needs_on", "string", context.packageName)
        assertNotEquals(0, id, "R.string.massage_timer_needs_on is missing from strings.xml")
        return context.getString(id)
    }

    private fun show(massage: MassageView) {
        rule.setContent { BedTheme { BedScreen(UiState(link = LinkState.CONNECTED, massage = massage), actions) } }
        rule.waitForIdle()
    }

    private fun hintNodes() = rule.tagged("massage_timer_hint")

    @Test
    fun `AC-63 massage off shows the hint under Temporizador and says it as the key's state`() {
        val text = hint()
        show(off)
        val node = hintNodes()["massage_timer_hint"] ?: error("no node tagged massage_timer_hint with massage off")
        assertEquals(text, allText(node), "hint text")
        val key = rule.tagged("key_MASSAGE_TIMER")["key_MASSAGE_TIMER"] ?: error("no key_MASSAGE_TIMER")
        assertEquals(text, key.config.getOrNull(SemanticsProperties.StateDescription), "Temporizador state description")
        val timer = rule.bounds("key_MASSAGE_TIMER")
        val shown = node.boundsInRoot
        assertTrue(timer.contains(shown.center), "hint $shown is not inside Temporizador $timer")
    }

    @Test
    fun `AC-63 A-37 Temporizador still sends its code while massage is off`() {
        show(off)
        rule.onNodeWithTag("key_MASSAGE_TIMER").performTouchInput { down(center); up() }
        rule.waitForIdle()
        assertTrue("press MASSAGE_TIMER" in actions.calls, "calls: ${actions.calls}")
    }

    @Test
    fun `AC-63 massage on shows no hint`() {
        show(LONGEST_MASSAGE)
        assertEquals(emptySet(), hintNodes().keys, "hint shown with massage on")
    }

    @Test
    fun `AC-63 massage state unknown shows no hint`() {
        show(unknown)
        assertEquals(emptySet(), hintNodes().keys, "hint shown with the state unknown")
    }
}
