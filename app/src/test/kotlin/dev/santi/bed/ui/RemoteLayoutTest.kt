package dev.santi.bed.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.santi.bed.UiState
import dev.santi.bed.ble.LinkState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.test.assertTrue

/** AC-15 (one screen, no scrolling) and AC-16 (grouping and order of the RF42 remote). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RemoteLayoutTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val actions = RecordingActions()

    /** Keys AC-16 names directly; the massage HEAD/FOOT/MODE keys are matched by prefix. */
    private val namedKeys = listOf(
        "key_MEMORY", "key_LIGHT", "key_HEAD_UP", "key_HEAD_DOWN", "key_TILT_UP", "key_TILT_DOWN",
        "key_FOOT_UP", "key_FOOT_DOWN", "key_ZERO_G", "key_FLAT", "key_ANTI_SNORE",
        "key_MASSAGE_TOGGLE", "key_MASSAGE_TIMER", "led_10", "led_20", "led_30", "key_STOP_ALL",
    )

    private fun showConnected() {
        rule.setContent { BedTheme { BedScreen(UiState(link = LinkState.CONNECTED), actions) } }
        rule.waitForIdle()
    }

    private fun b(tag: String): Rect = rule.bounds(tag)

    private fun group(prefix: String): List<Rect> {
        val nodes = rule.tagged(prefix).values.map { it.boundsInRoot }
        assertTrue(nodes.isNotEmpty(), "no key tagged $prefix*")
        return nodes
    }

    private fun assertLeftOf(a: Rect, b: Rect, what: String) =
        assertTrue(a.center.x < b.center.x, "$what: $a should be left of $b")

    private fun assertAbove(a: Rect, b: Rect, what: String) =
        assertTrue(a.bottom <= b.top + EPS, "$what: $a should be above $b")

    private fun assertSameRow(a: Rect, b: Rect, what: String) =
        assertTrue(abs(a.center.y - b.center.y) < minOf(a.height, b.height) / 2, "$what: $a and $b not in one row")

    private fun assertOneScreen(size: String) {
        showConnected()
        rule.shot("10-remote-$size")
        val root = rule.rootBounds()
        val tags = rule.tagged("key_") + rule.tagged("led_")
        val missing = namedKeys.filter { it !in tags }
        assertTrue(missing.isEmpty(), "missing tagged controls: $missing")
        val stop = b("key_STOP_ALL")
        for ((tag, node) in tags) {
            val r = node.boundsInRoot
            val inside = r.left >= root.left - EPS && r.top >= root.top - EPS &&
                r.right <= root.right + EPS && r.bottom <= root.bottom + EPS
            assertTrue(inside && r.height > 0 && r.width > 0, "$size: $tag $r not fully inside $root")
            if (tag != "key_STOP_ALL") assertTrue(r.bottom <= stop.top + EPS, "$size: $tag $r overlaps or is below PARAR $stop")
        }
        assertNothingScrolls(size)
    }

    private fun assertNothingScrolls(size: String) {
        val scrollable = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        for (n in rule.onAllNodes(scrollable, useUnmergedTree = true).fetchSemanticsNodes()) {
            val range = n.config[SemanticsProperties.VerticalScrollAxisRange]
            assertTrue(range.maxValue() <= 0f, "$size: something scrolls (max ${range.maxValue()})")
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h728dp-xxhdpi")
    fun `AC-15 everything fits on one screen at 360x728 dp`() = assertOneScreen("360x728")

    @Test
    @Config(qualifiers = "w411dp-h840dp-xxhdpi")
    fun `AC-15 everything fits on one screen at 411x840 dp`() = assertOneScreen("411x840")

    @Test
    @Config(qualifiers = "w360dp-h728dp-xxhdpi")
    fun `AC-16 Posiciones - M left of Luz, hold columns head tilt foot, then ZG Plana anti-snore`() {
        showConnected()
        assertSameRow(b("key_MEMORY"), b("key_LIGHT"), "M and Luz")
        assertLeftOf(b("key_MEMORY"), b("key_LIGHT"), "M and Luz")
        val columns = listOf("HEAD", "TILT", "FOOT")
        for (c in columns) {
            assertAbove(b("key_MEMORY"), b("key_${c}_UP"), "M/Luz above holds")
            assertAbove(b("key_LIGHT"), b("key_${c}_UP"), "M/Luz above holds")
            assertAbove(b("key_${c}_UP"), b("key_${c}_DOWN"), "$c up above down")
        }
        for (dir in listOf("UP", "DOWN")) {
            assertLeftOf(b("key_HEAD_$dir"), b("key_TILT_$dir"), "head then tilt")
            assertLeftOf(b("key_TILT_$dir"), b("key_FOOT_$dir"), "tilt then foot")
        }
        val row = listOf("key_ZERO_G", "key_FLAT", "key_ANTI_SNORE").map(::b)
        row.zipWithNext().forEach { (a, z) ->
            assertSameRow(a, z, "ZG Plana anti-snore")
            assertLeftOf(a, z, "ZG Plana anti-snore order")
        }
        for (c in columns) row.forEach { assertAbove(b("key_${c}_DOWN"), it, "holds above presets row") }
    }

    @Test
    @Config(qualifiers = "w360dp-h728dp-xxhdpi")
    fun `AC-16 Masaje - LEDs 10 20 30 above CABEZA TIEMPO PIES, then ON-OFF and MODO`() {
        showConnected()
        val leds = listOf("led_10", "led_20", "led_30").map(::b)
        leds.zipWithNext().forEach { (a, z) -> assertLeftOf(a, z, "LEDs 10 20 30") }
        val head = group("key_MASSAGE_HEAD")
        val timer = b("key_MASSAGE_TIMER")
        val foot = group("key_MASSAGE_FOOT")
        val middle = head + timer + foot
        for (led in leds) middle.forEach { assertAbove(led, it, "LEDs above CABEZA TIEMPO PIES") }
        head.forEach { assertLeftOf(it, timer, "CABEZA left of TIEMPO") }
        foot.forEach { assertLeftOf(timer, it, "TIEMPO left of PIES") }
        val toggle = b("key_MASSAGE_TOGGLE")
        val mode = group("key_MASSAGE_MODE")
        for (k in mode + toggle) middle.forEach { assertAbove(it, k, "ON-OFF and MODO below") }
        mode.forEach { assertLeftOf(toggle, it, "ON-OFF left of MODO") }
    }
}
