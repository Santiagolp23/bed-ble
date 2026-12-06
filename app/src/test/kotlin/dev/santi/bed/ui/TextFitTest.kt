package dev.santi.bed.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bed.core.MassageStatus
import dev.santi.bed.MassageView
import dev.santi.bed.UiState
import dev.santi.bed.ble.LinkState
import dev.santi.bed.testkit.cutTexts
import dev.santi.bed.testkit.splitWords
import dev.santi.bed.testkit.wrappedTexts
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * AC-45 (spec 011): the "cut text" check must tell the truth, on the real screen and on a label cut on purpose.
 * The same helpers (`dev.santi.bed.testkit`, app/src/sharedTest/java) run here and in the phone's ScreenTest.
 *
 * Why not `TextLayoutResult.hasVisualOverflow`: Compose's `SemanticsActions.GetTextLayoutResult` re-lays the text
 * at the parent's max width, not at the size the label really got, so on the A06 `hasVisualOverflow` was true for
 * every short label (hub v0.1.55: all 44 labels reported "cut"). `cutTexts` compares the lines' width and height
 * with the label's visible (clipped) box instead, and also flags a text that hit its maxLines.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measurement; the default fakes one line per text
class TextFitTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun show(content: @Composable () -> Unit) {
        rule.setContent(content)
        rule.waitForIdle()
    }

    private fun showBedScreen() {
        val massage = dev.santi.bed.testkit.LONGEST_MASSAGE // AC-51: the longest texts, incl. "otro toque: apagar"
        show { BedTheme { BedScreen(UiState(link = LinkState.CONNECTED, massage = massage), RecordingActions()) } }
    }

    private fun assertNothingCut() {
        val cut = cutTexts(rule)
        assertTrue(cut.isEmpty(), "labels reported cut on the real screen: $cut")
        assertEquals(emptyList(), splitWords(rule), "words split")
    }

    @Test
    @Config(qualifiers = "w360dp-h728dp-xxhdpi")
    fun `AC-45 AC-51 the real screen with massage on and timer 30 has no cut text at 360x728 dp`() {
        showBedScreen()
        assertNothingCut()
    }

    @Test
    @Config(qualifiers = "w411dp-h840dp-xxhdpi")
    fun `AC-45 AC-51 the real screen with massage on and timer 30 has no cut text at 411x840 dp`() {
        showBedScreen()
        assertNothingCut()
    }

    @Test
    @Config(qualifiers = "w360dp-h728dp-xxhdpi")
    fun `AC-45 a label too wide for its clipped box is flagged cut`() {
        show {
            Box(Modifier.width(40.dp).clipToBounds()) { Text("Antirronquido", softWrap = false, maxLines = 1) }
        }
        assertTrue("Antirronquido" in cutTexts(rule), "not flagged: ${cutTexts(rule)}")
    }

    @Test
    @Config(qualifiers = "w360dp-h728dp-xxhdpi")
    fun `AC-45 a label that hits maxLines is flagged cut`() {
        show {
            Box(Modifier.width(60.dp)) { Text("Antirronquido en espera", fontSize = 14.sp, maxLines = 1) }
        }
        assertTrue("Antirronquido en espera" in cutTexts(rule), "not flagged: ${cutTexts(rule)}")
    }

    @Test
    @Config(qualifiers = "w360dp-h728dp-xxhdpi")
    fun `AC-45 a label taller than its clipped box is flagged cut`() {
        show {
            Box(Modifier.height(8.dp).clipToBounds()) { Text("Plana") }
        }
        assertTrue("Plana" in cutTexts(rule), "not flagged: ${cutTexts(rule)}")
    }

    @Test
    @Config(qualifiers = "w360dp-h728dp-xxhdpi")
    fun `AC-45 a short label in a wide parent is not cut (the hub v0,1,55 false alarm)`() {
        show {
            Row(Modifier.width(300.dp)) { Text("Plana"); Text("Subir") }
        }
        assertEquals(emptyList(), cutTexts(rule))
    }

    @Test
    @Config(qualifiers = "w360dp-h728dp-xxhdpi")
    fun `AC-45 a label that wraps at a space is neither cut nor split`() {
        var lines = 0
        show {
            Box(Modifier.width(70.dp)) { Text("Gravedad cero", fontSize = 14.sp, onTextLayout = { lines = it.lineCount }) }
        }
        assertEquals(2, lines, "the fixture must wrap to be meaningful")
        assertEquals(emptyList(), cutTexts(rule), "cut")
        assertEquals(emptyList(), splitWords(rule), "split")
    }

    @Test
    @Config(qualifiers = "w360dp-h728dp-xxhdpi")
    fun `AC-45 a word broken inside is reported split`() {
        show {
            Box(Modifier.width(40.dp)) { Text("Temporizador", fontSize = 14.sp) }
        }
        val split = splitWords(rule)
        assertTrue(split.any { "Tempor" in it }, "not reported split: $split")
    }

    @Test
    @Config(qualifiers = "w360dp-h728dp-xxhdpi")
    fun `AC-64 a label wrapped on purpose is reported by wrappedTexts`() {
        show {
            Box(Modifier.width(70.dp)) { Text("Gravedad cero", fontSize = 14.sp) }
        }
        val wrapped = wrappedTexts(rule)
        assertTrue(wrapped.any { it.startsWith("Gravedad cero") }, "not reported wrapped: $wrapped")
    }

    @Test
    @Config(qualifiers = "w360dp-h728dp-xxhdpi")
    fun `AC-64 a one-line label is not reported by wrappedTexts`() {
        show {
            Box(Modifier.width(300.dp)) { Text("Gravedad cero", fontSize = 14.sp) }
        }
        assertEquals(emptyList(), wrappedTexts(rule))
    }
}
