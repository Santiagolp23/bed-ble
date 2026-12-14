package dev.santi.bed.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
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

/**
 * H-12, AC-129 (spec 024): "No se pudo parar" inside the PARAR key on every screen, whole, moving nothing, at fonts
 * 0.9 / 1.0 / 1.3, like "PARAR no llegó" (spec 019 AC-92). Also writes proof/screenshots/s024-*.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h728dp-xhdpi")
class StopNotSentNoticeTest(private val scale: Float) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "font {0}")
        fun scales() = listOf(arrayOf<Any>(0.9f), arrayOf<Any>(1.0f), arrayOf<Any>(1.3f))
    }

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val actions = RecordingActions()

    private val stopNotSent = mutableStateOf(false)
    private val pararNotArrived = mutableStateOf(false)

    private fun show(link: LinkState, message: Int? = null) {
        RuntimeEnvironment.setFontScale(scale)
        rule.setContent {
            val ui = UiState(
                link = link,
                massage = LONGEST_MASSAGE,
                message = message,
                pararNotArrived = pararNotArrived.value,
                stopNotSent = stopNotSent.value,
            )
            BedTheme { BedScreen(ui, actions) }
        }
        rule.waitForIdle()
    }

    private fun notice(stop: Boolean, parar: Boolean = false) {
        rule.runOnUiThread {
            stopNotSent.value = stop
            pararNotArrived.value = parar
        }
        rule.waitForIdle()
    }

    private fun layout() = rule.tagged("key_").mapValues { it.value.boundsInRoot }

    private fun count(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true)

    private fun assertWhole(link: LinkState, name: String) {
        show(link)
        count("stop_not_sent").assertCountEquals(0)
        val keys = layout()
        notice(stop = true)
        rule.shot("s024-$name-font$scale")
        assertEquals(keys, layout(), "the notice moved or resized a key")
        val (key, box) = rule.bounds("key_STOP_ALL") to rule.bounds("stop_not_sent")
        assertTrue(box.height > 0 && box.top >= key.top && box.bottom <= key.bottom, "notice $box outside PARAR $key")
        assertTrue(box.left >= key.left && box.right <= key.right, "notice $box wider than PARAR $key")
        val text = rule.activity.getString(R.string.msg_stop_not_sent)
        assertEquals(text, allText(rule.tagged("stop_not_sent").values.single()))
        val mine = setOf(text, rule.activity.getString(R.string.btn_stop))
        assertEquals(emptyList(), cutTexts(rule).filter { it in mine }, "cut")
        assertEquals(emptyList(), wrappedTexts(rule).filter { w -> mine.any { w.startsWith(it) } }, "wrapped")
    }

    @Test
    fun `H-12 AC-129 searching`() = assertWhole(LinkState.SEARCHING, "buscando")

    @Test
    fun `H-12 AC-129 connected`() = assertWhole(LinkState.CONNECTED, "conectada")

    @Test
    fun `H-12 AC-129 not found`() = assertWhole(LinkState.NOT_FOUND, "no-encuentro")

    @Test
    fun `H-12 AC-129 refused`() = assertWhole(LinkState.REFUSED, "ocupada")

    @Test
    fun `H-12 AC-129 Bluetooth off`() = assertWhole(LinkState.BLUETOOTH_OFF, "bt-apagado")

    @Test
    fun `H-12 AC-129 choosing a bed`() = assertWhole(LinkState.CHOOSING, "elegir")

    @Test
    fun `H-12 AC-129 it goes away when the state says so`() {
        show(LinkState.CONNECTED)
        notice(stop = true)
        count("stop_not_sent").assertCountEquals(1)
        notice(stop = false)
        count("stop_not_sent").assertCountEquals(0)
        rule.onAllNodesWithText(rule.activity.getString(R.string.msg_stop_not_sent)).assertCountEquals(0)
    }

    @Test
    fun `H-12 AC-129 PARAR no llego wins when both are true`() {
        show(LinkState.CONNECTED)
        notice(stop = true, parar = true)
        rule.shot("s024-both-font$scale")
        count("stop_not_sent").assertCountEquals(0)
        count("parar_not_arrived").assertCountEquals(1)
        rule.onAllNodesWithText(rule.activity.getString(R.string.msg_stop_not_sent), useUnmergedTree = true).assertCountEquals(0)
        assertEquals(rule.activity.getString(R.string.msg_parar_not_arrived), allText(rule.tagged("parar_not_arrived").values.single()))
    }

    @Test
    fun `H-12 AC-129 it hides the message that says everything stopped`() {
        show(LinkState.CONNECTED, message = R.string.msg_send_failed)
        val text = rule.activity.getString(R.string.msg_send_failed)
        rule.onAllNodesWithText(text).assertCountEquals(1)
        notice(stop = true)
        rule.onAllNodesWithText(text).assertCountEquals(0)
    }

    @Test
    fun `H-12 AC-129 touching it is PARAR`() {
        show(LinkState.CONNECTED)
        notice(stop = true)
        val box = rule.bounds("stop_not_sent")
        val key = rule.bounds("key_STOP_ALL")
        rule.onNodeWithTag("key_STOP_ALL").performTouchInput {
            down(Offset(box.center.x - key.left, box.center.y - key.top)) // on the message itself
            up()
        }
        assertEquals(listOf("stopAll"), actions.calls)
    }
}
