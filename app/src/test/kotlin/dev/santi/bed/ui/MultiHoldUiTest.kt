package dev.santi.bed.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.core.view.drawToBitmap
import androidx.test.core.app.ApplicationProvider
import bed.core.BedCommand
import bed.core.BedPositions
import dev.santi.bed.BedActions
import dev.santi.bed.R
import dev.santi.bed.UiState
import dev.santi.bed.ble.LinkState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Spec 013 AC-52 / AC-53 / A-34 (position labels in percent), AC-54 (every held key lit through UiState.held) and
 * AC-57 (the screen reports each motor key's window bounds through BedActions.onMotorKeyBounds).
 * Copy comes from strings.xml, never hard-coded.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real rendering: "lit" is the Glow background of the key
@Config(qualifiers = "w360dp-h728dp-xxhdpi")
class MultiHoldUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val motors = listOf(
        BedCommand.HEAD_UP, BedCommand.HEAD_DOWN, BedCommand.FOOT_UP, BedCommand.FOOT_DOWN,
        BedCommand.BOTH_UP, BedCommand.BOTH_DOWN, BedCommand.TILT_UP, BedCommand.TILT_DOWN,
    )

    /** Records the motor key bounds the screen reports; everything else goes to [RecordingActions]. */
    private class BoundsActions(private val inner: RecordingActions = RecordingActions()) : BedActions by inner {
        val bounds = mutableMapOf<BedCommand, List<Float>>()
        override fun onMotorKeyBounds(cmd: BedCommand, l: Float, t: Float, r: Float, b: Float) {
            bounds[cmd] = listOf(l, t, r, b)
        }
    }

    private val actions = BoundsActions()
    private var ui by mutableStateOf(UiState(link = LinkState.CONNECTED))
    private var started = false

    private fun show(state: UiState) {
        ui = state
        if (!started) {
            rule.setContent { BedTheme { BedScreen(ui, actions) } }
            started = true
        }
        rule.waitForIdle()
    }

    private fun text(tag: String): String = allText(rule.tagged(tag)[tag] ?: error("no node tagged $tag")).trim()

    private fun positions(head: Int, foot: Int) = show(UiState(link = LinkState.CONNECTED, positions = BedPositions(head, foot)))

    private fun assertLabels(headPct: Int, footPct: Int, why: String) {
        assertEquals(ctx.getString(R.string.pos_head, headPct), text("pos_head"), why)
        assertEquals(ctx.getString(R.string.pos_foot, footPct), text("pos_foot"), why)
    }

    /**
     * A key is lit when its background (top edge, middle: padding, no content) is the Glow colour. Read from the
     * window bitmap: captureToImage times out under Robolectric.
     */
    private fun lit(cmd: BedCommand): Boolean {
        val b = rule.onNodeWithTag(keyTag(cmd), useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        val bmp = rule.activity.window.decorView.drawToBitmap()
        return bmp.getPixel(((b.left + b.right) / 2).toInt(), b.top.toInt() + 3) == Glow.toArgb()
    }

    /** Screens for the hub (ADR 0025): percent labels flat, half-way and max; two keys held lit. */
    @Test
    fun `AC-52 AC-54 screenshots of the percent labels and two held keys`() {
        positions(0, 12)
        rule.shot("013-pos-flat")
        positions(1974, 1104)
        rule.shot("013-pos-half")
        show(UiState(link = LinkState.CONNECTED, positions = BedPositions(3948, 2195), held = setOf(BedCommand.HEAD_UP, BedCommand.FOOT_DOWN)))
        rule.shot("013-pos-max-two-held")
        assertLabels(100, 100, "max")
    }

    @Test
    fun `AC-52 AC-66 labels show the percent of the measured range`() {
        positions(1974, 1104)
        assertLabels(50, 50, "half-way")
        positions(3948, 2195)
        assertLabels(100, 100, "the measured maxima")
    }

    @Test
    fun `AC-52 unknown positions keep the dash`() {
        show(UiState(link = LinkState.CONNECTED))
        assertEquals(ctx.getString(R.string.pos_head_unknown), text("pos_head"))
        assertEquals(ctx.getString(R.string.pos_foot_unknown), text("pos_foot"))
    }

    @Test
    fun `A-34 a flat bed reads 0 percent for head and foot`() {
        positions(0, 12)
        assertLabels(0, 0, "flat: head 0, foot 12")
    }

    @Test
    fun `AC-53 above the measured max shows 100 percent`() {
        positions(4100, 2400)
        assertLabels(100, 100, "over the max")
    }

    @Test
    fun `AC-54 every key in UiState held is lit, the others are not`() {
        show(UiState(link = LinkState.CONNECTED, held = setOf(BedCommand.HEAD_UP, BedCommand.FOOT_DOWN)))
        for (cmd in motors) {
            val want = cmd == BedCommand.HEAD_UP || cmd == BedCommand.FOOT_DOWN
            assertEquals(want, lit(cmd), "${cmd.name} lit")
        }
        show(UiState(link = LinkState.CONNECTED, held = emptySet()))
        for (cmd in motors) assertEquals(false, lit(cmd), "${cmd.name} lit with nothing held")
    }

    @Test
    fun `AC-57 the screen reports the window bounds of every motor key`() {
        show(UiState(link = LinkState.CONNECTED))
        assertEquals(motors.toSet(), actions.bounds.keys, "motor keys reported")
        for (cmd in motors) {
            val (l, t, r, b) = actions.bounds.getValue(cmd)
            val node = rule.tagged(keyTag(cmd))[keyTag(cmd)] ?: error("no ${keyTag(cmd)}")
            val want = node.boundsInWindow
            val got = listOf(l, t, r, b)
            val expected = listOf(want.left, want.top, want.right, want.bottom)
            assertTrue(got.zip(expected).all { (g, e) -> kotlin.math.abs(g - e) <= 1f }, "${cmd.name}: $got vs $expected")
        }
    }
}
