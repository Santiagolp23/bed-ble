package dev.santi.bed.sim

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import bed.core.BedCommand
import bed.core.Kind
import dev.santi.bed.MainActivity
import dev.santi.bed.testkit.cutTexts
import dev.santi.bed.testkit.splitWords
import dev.santi.bed.testkit.wrappedTexts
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
        rule.startMassage()
        // AC-51: timer 10 -> 20 -> 30, so Temporizador shows its longest text ("quedan 30 min" + "otro toque: apagar").
        // Hub v0.1.59: with the 10 min timer this test never had that third line on screen and missed its cut at 0.9.
        repeat(2) { rule.tap(BedCommand.MASSAGE_TIMER); Thread.sleep(400) }
        waitFor("timer at 30 min on screen", 4_000) { "30" in rule.tagText("massage_timer_left") }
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

    /** Same checks as the Robolectric TextFitTest; TextFitSelfTest proves on this phone that a cut label is caught. */
    @Test
    fun `AC-35 AC-45 AC-51 no word is split or cut on the phone with the timer at 30 min`() {
        val broken = splitWords(rule).map { "split $it" } + cutTexts(rule).map { "cut $it" }
        assertTrue(broken.isEmpty(), "font $scale: words split or cut: $broken")
    }

    /** Spec 014: "Gravedad cero" wrapped at font 1.3 on the A06 (hub 0.1.68); a label that does not fit shrinks instead. */
    @Test
    fun `AC-64 every label is on one line on the phone`() {
        val wrapped = wrappedTexts(rule)
        assertTrue(wrapped.isEmpty(), "font $scale: labels on more than one line: $wrapped")
    }
}
