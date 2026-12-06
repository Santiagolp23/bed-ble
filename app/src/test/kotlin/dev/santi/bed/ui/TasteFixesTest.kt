package dev.santi.bed.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.test.core.app.ApplicationProvider
import bed.core.MassageStatus
import dev.santi.bed.MassageView
import dev.santi.bed.R
import dev.santi.bed.UiState
import dev.santi.bed.ble.LinkState
import dev.santi.bed.testkit.LONGEST_MASSAGE
import dev.santi.bed.testkit.cutTexts
import dev.santi.bed.testkit.splitWords
import dev.santi.bed.testkit.wrappedTexts
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Spec 014 at fonts 0.9 / 1.0 / 1.3 and two screen sizes (A06 360 dp wide; a 411 dp phone).
 * AC-62: Lounge and TV/PC look like the other presets (height, bold, same size as "Plana").
 * AC-64 / A-38: every label on one line (a label that does not fit shrinks, never below 10 sp), wording unchanged.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measurement; the default fakes one line per text
class TasteFixesTest(private val scale: Float) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "font {0}")
        fun scales() = listOf(arrayOf<Any>(0.9f), arrayOf<Any>(1.0f), arrayOf<Any>(1.3f))

        private const val A06 = "w360dp-h800dp-xhdpi"
        private const val WIDE = "w411dp-h840dp-xxhdpi"
        private const val MIN_SP = 10f // A-38
        private val MASSAGE_OFF =
            MassageView(MassageStatus(on = false, timerMin = 0, head = 0, foot = 0, remainingSec = 0, mode = 1), fromBed = true)
    }

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private fun str(id: Int) = context.getString(id)

    private fun show(massage: MassageView) {
        RuntimeEnvironment.setFontScale(scale)
        rule.setContent { BedTheme { BedScreen(UiState(link = LinkState.CONNECTED, massage = massage), RecordingActions()) } }
        rule.waitForIdle()
    }

    /** The laid-out text of the one label showing exactly [text] (unmerged tree). */
    private fun layoutOf(text: String): TextLayoutResult {
        val node = rule.onNode(hasText(text, substring = false), useUnmergedTree = true).fetchSemanticsNode("label '$text'")
        val out = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(out)
        return out.firstOrNull() ?: error("no text layout for '$text'")
    }

    private fun allLayouts(): List<TextLayoutResult> =
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes().mapNotNull { n ->
                val out = mutableListOf<TextLayoutResult>()
                n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(out)
                out.firstOrNull()?.takeIf { it.layoutInput.text.text.isNotBlank() }
            }

    private fun assertPresetsAlike() {
        show(MASSAGE_OFF)
        val heights = listOf("key_ZERO_G", "key_FLAT", "key_ANTI_SNORE", "key_LOUNGE", "key_TV_PC")
            .associateWith { rule.bounds(it).height }
        val ref = heights.getValue("key_FLAT")
        val off = heights.filterValues { abs(it - ref) > 1f }
        assertTrue(off.isEmpty(), "font $scale: preset heights differ from Plana's ($ref px): $heights")
        val plana = layoutOf(str(R.string.key_flat)).layoutInput.style
        for (id in listOf(R.string.key_lounge, R.string.key_tv)) {
            val style = layoutOf(str(id)).layoutInput.style
            assertEquals(FontWeight.Bold, style.fontWeight, "font $scale: '${str(id)}' is not bold")
            assertEquals(plana.fontSize, style.fontSize, "font $scale: '${str(id)}' size differs from Plana's")
        }
    }

    private fun assertOneLine(massage: MassageView) {
        show(massage)
        assertEquals(emptyList(), wrappedTexts(rule), "font $scale: labels on more than one line")
        assertEquals(emptyList(), cutTexts(rule), "font $scale: labels cut")
        assertEquals(emptyList(), splitWords(rule), "font $scale: words split")
        // Wording unchanged: "Gravedad cero" is one text node with exactly the strings.xml text (not shortened/split).
        val zeroG = allLayouts().filter { it.layoutInput.text.text == str(R.string.key_zero_g) }
        assertEquals(1, zeroG.size, "font $scale: '${str(R.string.key_zero_g)}' not shown as one text")
        // A-38: never below 10 sp.
        val small = allLayouts().map { it.layoutInput.text.text to it.layoutInput.style.fontSize }
            .filter { (_, size) -> !size.isSp || size.value < MIN_SP }
        assertTrue(small.isEmpty(), "font $scale: texts below $MIN_SP sp: $small")
    }

    @Test
    @Config(qualifiers = A06)
    fun `AC-62 Lounge and TV-PC are as tall and bold as the other presets at 360 dp`() = assertPresetsAlike()

    @Test
    @Config(qualifiers = WIDE)
    fun `AC-62 Lounge and TV-PC are as tall and bold as the other presets at 411 dp`() = assertPresetsAlike()

    @Test
    @Config(qualifiers = A06)
    fun `AC-64 A-38 every label on one line with massage off at 360 dp`() = assertOneLine(MASSAGE_OFF)

    @Test
    @Config(qualifiers = A06)
    fun `AC-64 A-38 every label on one line with the longest massage texts at 360 dp`() = assertOneLine(LONGEST_MASSAGE)

    @Test
    @Config(qualifiers = WIDE)
    fun `AC-64 A-38 every label on one line with massage off at 411 dp`() = assertOneLine(MASSAGE_OFF)

    @Test
    @Config(qualifiers = WIDE)
    fun `AC-64 A-38 every label on one line with the longest massage texts at 411 dp`() = assertOneLine(LONGEST_MASSAGE)
}
