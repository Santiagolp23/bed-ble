package dev.santi.bed.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import dev.santi.bed.R
import dev.santi.bed.UiState
import dev.santi.bed.ble.LinkState
import dev.santi.bed.testkit.LONGEST_MASSAGE
import dev.santi.bed.testkit.cutTexts
import dev.santi.bed.testkit.wrappedTexts
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** AC-92 (spec 019): "PARAR no llegó" inside the PARAR key on every screen, whole, moving nothing, at fonts 0.9 / 1.0 / 1.3. Also writes proof/screenshots/s019-*. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h728dp-xhdpi")
class PararNoticeTest(private val scale: Float) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "font {0}")
        fun scales() = listOf(arrayOf<Any>(0.9f), arrayOf<Any>(1.0f), arrayOf<Any>(1.3f))
    }

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val actions = RecordingActions()

    private val notArrived = mutableStateOf(false)

    private fun show(link: LinkState, message: Int? = null) {
        RuntimeEnvironment.setFontScale(scale)
        rule.setContent {
            val ui = UiState(link = link, massage = LONGEST_MASSAGE, message = message, pararNotArrived = notArrived.value)
            BedTheme { BedScreen(ui, actions) }
        }
        rule.waitForIdle()
    }

    private fun notice(shown: Boolean) {
        rule.runOnUiThread { notArrived.value = shown }
        rule.waitForIdle()
    }

    private fun layout() = rule.tagged("key_").mapValues { it.value.boundsInRoot }

    private fun assertWhole(link: LinkState, name: String) {
        show(link)
        rule.onAllNodesWithTag("parar_not_arrived", useUnmergedTree = true).assertCountEquals(0)
        val keys = layout()
        notice(true)
        rule.shot("s019-$name-font$scale")
        assertEquals(keys, layout(), "the notice moved or resized a key")
        val (key, box) = rule.bounds("key_STOP_ALL") to rule.bounds("parar_not_arrived")
        assertTrue(box.height > 0 && box.top >= key.top && box.bottom <= key.bottom, "notice $box outside PARAR $key")
        val text = rule.activity.getString(R.string.msg_parar_not_arrived)
        assertEquals(text, allText(rule.tagged("parar_not_arrived").values.single()))
        val mine = setOf(text, rule.activity.getString(R.string.btn_stop))
        assertEquals(emptyList(), cutTexts(rule).filter { it in mine }, "cut")
        assertEquals(emptyList(), wrappedTexts(rule).filter { w -> mine.any { w.startsWith(it) } }, "wrapped")
    }

    @Test
    fun `AC-92 searching`() = assertWhole(LinkState.SEARCHING, "buscando")

    @Test
    fun `AC-92 connected`() = assertWhole(LinkState.CONNECTED, "conectada")

    @Test
    fun `AC-92 not found`() = assertWhole(LinkState.NOT_FOUND, "no-encuentro")

    @Test
    fun `AC-92 refused`() = assertWhole(LinkState.REFUSED, "ocupada")

    @Test
    fun `AC-92 Bluetooth off`() = assertWhole(LinkState.BLUETOOTH_OFF, "bt-apagado")

    @Test
    fun `AC-92 choosing a bed`() = assertWhole(LinkState.CHOOSING, "elegir")

    @Test
    fun `AC-92 it hides the message that says everything stopped`() {
        show(LinkState.CONNECTED, message = R.string.msg_send_failed)
        val text = rule.activity.getString(R.string.msg_send_failed)
        rule.onAllNodesWithText(text).assertCountEquals(1)
        notice(true)
        rule.onAllNodesWithText(text).assertCountEquals(0)
    }

    @Test
    fun `AC-92 touching it is PARAR again, and the key says it to TalkBack`() {
        show(LinkState.SEARCHING)
        notice(true)
        rule.onNodeWithTag("key_STOP_ALL").performTouchInput { down(bottomCenter - Offset(0f, 20f)); up() }
        assertEquals(listOf("stopAll"), actions.calls)
        rule.onNodeWithTag("key_STOP_ALL").assert(hasStateDescription(rule.activity.getString(R.string.msg_parar_not_arrived)))
    }
}
