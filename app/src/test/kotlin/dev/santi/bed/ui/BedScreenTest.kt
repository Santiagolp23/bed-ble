package dev.santi.bed.ui

import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.drawToBitmap
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import dev.santi.bed.R
import dev.santi.bed.UiState
import dev.santi.bed.ble.FoundBed
import dev.santi.bed.ble.LinkState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The whole screen with a fixed state; also writes the screenshots for the proof package. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h780dp-xxhdpi")
class BedScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val actions = RecordingActions()
    private fun str(id: Int) = ApplicationProvider.getApplicationContext<android.content.Context>().getString(id)

    private fun show(ui: UiState) = rule.setContent { BedTheme { BedScreen(ui, actions) } }

    private fun shot(name: String) {
        val dir = File("../proof/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            rule.waitForIdle()
            rule.activity.window.decorView.drawToBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun `AC-3 connected - holding Head up presses HEAD_UP and lifting releases it`() {
        show(UiState(link = LinkState.CONNECTED))
        shot("01-connected")
        rule.onNodeWithTag("key_HEAD_UP").performTouchInput { down(center); up() }
        assertEquals(listOf("press HEAD_UP", "release HEAD_UP"), actions.calls)
    }

    @Test
    fun `AC-4 PARAR calls stopAll on touch down, even when not connected`() {
        show(UiState(link = LinkState.NOT_FOUND))
        shot("02-not-found")
        rule.onNodeWithText(str(R.string.btn_stop)).performTouchInput { down(center) }
        assertEquals(listOf("stopAll"), actions.calls)
    }

    @Test
    fun `controls do nothing while not connected`() {
        show(UiState(link = LinkState.REFUSED))
        rule.onNodeWithTag("key_HEAD_UP").performTouchInput { down(center); up() }
        assertEquals(emptyList(), actions.calls)
    }

    @Test
    fun `choosing a bed from the list`() {
        show(UiState(link = LinkState.CHOOSING, found = listOf(FoundBed("Smartbed000000000", "00:11:22:33:44:55"))))
        shot("03-choose")
        rule.onNodeWithText("Smartbed000000000", substring = true).performTouchInput { down(center); up() }
        assertEquals(listOf("choose 00:11:22:33:44:55"), actions.calls)
    }

    /** Regression: Text outside a Surface was drawn black on the dark background (invisible). */
    @Test
    fun `labels and help text are readable on the dark background`() {
        show(UiState(link = LinkState.NOT_FOUND))
        rule.waitForIdle()
        val bmp = rule.activity.window.decorView.drawToBitmap()
        val labels = listOf(R.string.section_positions, R.string.col_head, R.string.massage_source_app, R.string.msg_not_found)
        // The label itself: the topmost match (a disabled key may reuse the word, dimmed on purpose).
        val nodes = labels.map { id -> id to rule.onAllNodesWithText(str(id)).fetchSemanticsNodes().minBy { it.boundsInWindow.top } }
        for ((id, node) in nodes) {
            val b = node.boundsInWindow
            var bright = 0
            for (x in b.left.toInt() until b.right.toInt().coerceAtMost(bmp.width)) {
                for (y in b.top.toInt() until b.bottom.toInt().coerceAtMost(bmp.height)) {
                    val c = bmp.getPixel(x, y)
                    val lum = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255
                    if (lum > 0.6) bright++
                }
            }
            assertTrue(bright > 20, "'${str(id)}' has no light pixels: text is not readable")
        }
    }
}
