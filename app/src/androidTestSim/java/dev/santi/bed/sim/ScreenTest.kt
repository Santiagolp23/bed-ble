package dev.santi.bed.sim

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import bed.core.BedCommand
import bed.core.Kind
import dev.santi.bed.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import kotlin.test.assertTrue

/** AC-35 on the A06's real screen: every key fits above PARAR, nothing scrolls, no word is split. */
@RunWith(Parameterized::class)
class ScreenTest(private val scale: String) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "font {0}")
        fun scales() = listOf("0.9", "1.0", "1.3") // hub v0.1.52: the A06 runs 0.9; 1.15-1.3 broke labels
    }

    val rule = createAndroidComposeRule<MainActivity>()

    /** The phone's font size is set before the app starts and restored after (outer rule). */
    @get:Rule val chain: RuleChain = RuleChain.outerRule(FontScaleRule(scale)).around(rule)

    @Before
    fun setUp() {
        rule.connected()
        rule.resetBed()
        rule.startMassage() // longest texts on screen ("quedan 10 min", levels)
        Thread.sleep(600)
    }

    @Test
    fun `AC-35 every key fits on the phone screen above PARAR and nothing scrolls`() {
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val keys = rule.onAllNodes(SemanticsMatcher("tagged key") {
            it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("key_") == true
        }, useUnmergedTree = true).fetchSemanticsNodes()
        // 8 hold keys, 7 presets/memory/light, 8 massage keys, PARAR = 24 (v0.1.40 expected >= 30: test bug).
        val expected = BedCommand.entries.filter { it.kind != Kind.STOP }.map { "key_${it.name}" }.toSet() + "key_STOP_ALL"
        val found = keys.map { it.config[SemanticsProperties.TestTag] }.toSet()
        assertTrue(found == expected, "keys missing: ${expected - found}, unexpected: ${found - expected}")
        val stop = keys.first { it.config[SemanticsProperties.TestTag] == "key_STOP_ALL" }.boundsInRoot
        for (k in keys) {
            val r = k.boundsInRoot
            val tag = k.config[SemanticsProperties.TestTag]
            assertTrue(r.top >= root.top - 1 && r.bottom <= root.bottom + 1 && r.width > 0, "$tag $r is off screen $root")
            if (tag != "key_STOP_ALL") assertTrue(r.bottom <= stop.top + 1, "$tag $r overlaps PARAR $stop")
        }
        val scrolls = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange), useUnmergedTree = true)
            .fetchSemanticsNodes().filter { it.config[SemanticsProperties.VerticalScrollAxisRange].maxValue() > 0f }
        assertTrue(scrolls.isEmpty(), "something scrolls")
    }

    @Test
    fun `AC-35 no word is split across lines on the phone`() {
        val broken = mutableListOf<String>()
        for (node in rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()) {
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            val layout = layouts.firstOrNull() ?: continue
            val text = layout.layoutInput.text.text
            for (line in 0 until layout.lineCount - 1) {
                val end = layout.getLineEnd(line)
                if (end in 1 until text.length && text[end - 1].isLetter() && text[end].isLetter()) {
                    broken += "${text.substring(0, end)}|${text.substring(end)}"
                }
            }
            // On the phone text widths are exact: a label wider or taller than its box is cut (hub v0.1.52: "Cabez").
            if (layout.hasVisualOverflow) broken += "cut '$text'"
        }
        assertTrue(broken.isEmpty(), "font $scale: words split or cut: $broken")
    }
}
