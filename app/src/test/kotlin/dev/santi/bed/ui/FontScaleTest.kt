package dev.santi.bed.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import bed.core.MassageStatus
import dev.santi.bed.MassageView
import dev.santi.bed.UiState
import dev.santi.bed.ble.LinkState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertTrue

/**
 * AC-35 at Android font sizes 0.9-1.3 (hub v0.1.52, bug 3: at 1.15 "Antirronquid/o", at 1.3 "Cabez" cut and
 * "encendido" hidden). With massage on, so the longest texts are on screen.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h728dp-xhdpi")
class FontScaleTest(private val scale: Float) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "font {0}")
        fun scales() = listOf(arrayOf<Any>(0.9f), arrayOf<Any>(1.0f), arrayOf<Any>(1.15f), arrayOf<Any>(1.3f))
    }

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun show() {
        RuntimeEnvironment.setFontScale(scale)
        val massage = dev.santi.bed.testkit.LONGEST_MASSAGE // AC-51: the longest texts, incl. "otro toque: apagar"
        rule.setContent { BedTheme { BedScreen(UiState(link = LinkState.CONNECTED, massage = massage), RecordingActions()) } }
        rule.waitForIdle()
    }

    private data class Shown(val text: String, val layout: TextLayoutResult, val bounds: androidx.compose.ui.geometry.Rect)

    private fun texts(): List<Shown> =
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes().mapNotNull { n ->
                val out = mutableListOf<TextLayoutResult>()
                n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(out)
                out.firstOrNull()?.let { Shown(it.layoutInput.text.text, it, n.boundsInRoot) }
            }

    @Test
    fun `AC-35 AC-51 no word splits and no text is cut, timer at 30 min`() {
        show()
        rule.shot("ac51-timer30-font$scale")
        val bad = mutableListOf<String>()
        val keys = rule.tagged("key_").values.map { it.boundsInRoot }
        for ((text, layout, b) in texts()) {
            for (line in 0 until layout.lineCount - 1) {
                val end = layout.getLineEnd(line)
                if (end in 1 until text.length && text[end - 1].isLetter() && text[end].isLetter()) bad += "split '$text'"
            }
            // Cut: lines below the text's box, or the text sticking out of its key. Robolectric's text widths are
            // not reliable (didOverflowWidth/line widths overflow everywhere), so width is checked on the phone.
            val key = keys.firstOrNull { it.contains(b.center) }
            val outside = key != null && (b.bottom > key.bottom + 1 || b.top < key.top - 1 || b.right > key.right + 1 || b.left < key.left - 1)
            if (layout.didOverflowHeight || outside) bad += "cut '$text'"
        }
        assertTrue(bad.isEmpty(), "font $scale: $bad")
    }

    @Test
    fun `AC-35 every key fits above PARAR and nothing scrolls`() {
        show()
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val keys = rule.tagged("key_")
        val stop = keys.getValue("key_STOP_ALL").boundsInRoot
        for ((tag, node) in keys) {
            val r = node.boundsInRoot
            assertTrue(r.bottom <= root.bottom + 1 && r.height > 0, "font $scale: $tag $r off screen")
            if (tag != "key_STOP_ALL") assertTrue(r.bottom <= stop.top + 1, "font $scale: $tag overlaps PARAR")
        }
        val scrolls = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange), useUnmergedTree = true)
            .fetchSemanticsNodes().filter { it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)!!.maxValue() > 0f }
        assertTrue(scrolls.isEmpty(), "font $scale: something scrolls")
    }
}
