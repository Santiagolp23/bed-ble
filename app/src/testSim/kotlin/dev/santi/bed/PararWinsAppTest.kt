package dev.santi.bed

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import dev.santi.bed.ble.Links
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Spec 017 through the whole app (MainActivity, Compose keys, view model, its real Handler queue, simulated bed), on the
 * JVM: the BLE thread is paused = busy, the fingers touch the window, then the BLE thread runs what piled up.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h780dp-xxhdpi")
class PararWinsAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private lateinit var ble: Looper
    private val fingers = linkedMapOf<Int, Pair<Float, Float>>()
    private var downTime = 0L
    private var mark = 0

    @Before
    fun connect() {
        ble = ShadowLooper.getAllLoopers().last { it.thread.name == "bed-ble" && it.thread.isAlive }
        shadowOf(ble).pause()
        runBle(1_000)
        rule.onNodeWithTag("key_HEAD_UP", useUnmergedTree = true).assertExists()
        mark = bed.frames.size
    }

    @After
    fun unpause() = shadowOf(ble).unPause()

    private val bed get() = Links.bed!!

    /** Lets the BLE thread work for [ms] (virtual time), then the screen. */
    private fun runBle(ms: Long) {
        shadowOf(ble).idleFor(Duration.ofMillis(ms))
        rule.waitForIdle()
    }

    private fun center(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInWindow.center

    private fun event(action: Int) = rule.runOnUiThread {
        val ids = fingers.keys.toList()
        val props = Array(ids.size) { i -> MotionEvent.PointerProperties().apply { id = ids[i]; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(ids.size) { i ->
            MotionEvent.PointerCoords().apply { x = fingers.getValue(ids[i]).first; y = fingers.getValue(ids[i]).second; pressure = 1f; size = 1f }
        }
        val ev = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, ids.size, props, coords, 0, 0, 1f, 1f, 0, 0, 0x1002, 0)
        rule.activity.dispatchTouchEvent(ev)
        ev.recycle()
    }

    private fun indexed(action: Int, id: Int) = action or (fingers.keys.indexOf(id) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)

    private fun down(id: Int, tag: String) {
        val c = center(tag)
        val first = fingers.isEmpty()
        if (first) downTime = SystemClock.uptimeMillis()
        fingers[id] = c.x to c.y
        event(if (first) MotionEvent.ACTION_DOWN else indexed(MotionEvent.ACTION_POINTER_DOWN, id))
    }

    private fun up(id: Int) {
        event(if (fingers.size == 1) MotionEvent.ACTION_UP else indexed(MotionEvent.ACTION_POINTER_UP, id))
        fingers.remove(id)
    }

    /** Names of the frames since [connect] that move the bed. */
    private fun moving() = bed.frames.drop(mark).map { it.name }.filter { it == "FLAT" || it.startsWith("HEAD_") }

    private fun sent(name: String) = bed.frames.drop(mark).any { it.name == name }

    @Test
    fun `AC-74 a motor key waiting for the BLE thread does not start after PARAR`() {
        down(0, "key_HEAD_UP")
        down(1, "key_STOP_ALL")
        runBle(1_500)
        assertTrue(sent("ALL_MASSAGE_OFF"), "PARAR itself never went out")
        assertEquals(emptyList(), moving())
    }

    @Test
    fun `AC-74 a preset waiting for the BLE thread does not start after PARAR`() {
        down(0, "key_FLAT")
        up(0)
        down(0, "key_STOP_ALL")
        runBle(1_500)
        assertTrue(sent("ALL_MASSAGE_OFF"), "PARAR itself never went out")
        assertEquals(emptyList(), moving())
    }

    @Test
    fun `AC-75 a preset under a finger when PARAR is touched does not start when it lifts`() {
        down(0, "key_FLAT")
        down(1, "key_STOP_ALL")
        runBle(300)
        up(1)
        up(0)
        runBle(1_500)
        assertEquals(emptyList(), moving())
    }

    @Test
    fun `AC-75 a finger left on a key through a reconnection does nothing, a new touch works`() {
        down(0, "key_HEAD_UP")
        runBle(500)
        assertTrue(sent("HEAD_UP"), "the hold never started")
        Links.dropLink(400)
        runBle(100)
        mark = bed.frames.size
        runBle(2_000)
        up(0)
        runBle(500)
        assertEquals(emptyList(), moving())
        down(0, "key_HEAD_UP")
        runBle(500)
        assertTrue(sent("HEAD_UP"), "a new touch after the reconnection does not work")
        up(0)
    }

    @Test
    fun `AC-77 a fresh key and a fresh preset work after PARAR`() {
        down(0, "key_STOP_ALL")
        up(0)
        down(0, "key_HEAD_UP")
        runBle(500)
        assertTrue(sent("HEAD_UP"), "a key touched right after PARAR, PARAR still queued, does not work")
        up(0)
        runBle(300)
        down(0, "key_STOP_ALL")
        up(0)
        down(0, "key_FLAT")
        up(0)
        runBle(500)
        assertTrue(sent("FLAT"), "a preset tapped right after PARAR does not work")
    }
}
