package dev.santi.bed.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import dev.santi.bed.UiState
import dev.santi.bed.ble.LinkState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertTrue

/**
 * Regression (v0.1.20 draft): "Temporizador" wrapped as "Temporizado / r" on the A06.
 * No text on the screen may break a line inside a word, at both phone sizes.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measurement; the default fakes one line per text
class WordWrapTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun brokenWords(): List<String> {
        val matcher = SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)
        val broken = mutableListOf<String>()
        for (node in rule.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes()) {
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            val layout = layouts.firstOrNull() ?: continue
            val text = layout.layoutInput.text.text
            for (line in 0 until layout.lineCount - 1) {
                val end = layout.getLineEnd(line)
                if (end in 1 until text.length && text[end - 1].isLetter() && text[end].isLetter()) {
                    broken += "'$text' at ${text.substring(0, end)}|${text.substring(end)} " +
                        "(${node.config.getOrNull(SemanticsProperties.Text)})"
                }
            }
        }
        return broken
    }

    private fun check(state: UiState) {
        rule.setContent { BedTheme { BedScreen(state, RecordingActions()) } }
        rule.waitForIdle()
        val broken = brokenWords()
        assertTrue(broken.isEmpty(), "words broken across lines: $broken")
    }

    @Test
    @Config(qualifiers = "w360dp-h728dp-xxhdpi")
    fun `no word is split across lines at 360x728 dp`() = check(UiState(link = LinkState.CONNECTED))

    @Test
    @Config(qualifiers = "w411dp-h840dp-xxhdpi")
    fun `no word is split across lines at 411x840 dp`() = check(UiState(link = LinkState.CONNECTED))

    @Test
    @Config(qualifiers = "w360dp-h728dp-xxhdpi")
    fun `no word is split across lines when the bed is not found`() = check(UiState(link = LinkState.NOT_FOUND))
}
