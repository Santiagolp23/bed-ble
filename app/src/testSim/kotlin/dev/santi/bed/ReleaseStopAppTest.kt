package dev.santi.bed

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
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
 * Spec 024 through the whole app (screen, view model, Handler queue, simulated link and bed), on the JVM, in virtual time.
 * Review note 2026-12-13: while the STOP is still retrying the screen must not say "Se detuvo todo".
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h780dp-xxhdpi")
class ReleaseStopAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private lateinit var ble: Looper
    private var mark = 0

    @Before
    fun connect() {
        ble = ShadowLooper.getAllLoopers().last { it.thread.name == "bed-ble" && it.thread.isAlive }
        shadowOf(ble).pause()
        runBle(1_000)
    }

    @After
    fun tearDown() {
        Links.busyFor(0)
        shadowOf(ble).unPause()
    }

    private val bed get() = Links.bed!!

    private fun runBle(ms: Long) {
        shadowOf(ble).idleFor(Duration.ofMillis(ms))
        rule.waitForIdle()
    }

    private fun names() = bed.frames.drop(mark).map { it.name }

    private fun texts(id: Int) = rule.onAllNodesWithText(rule.activity.getString(id), useUnmergedTree = true)

    private fun notice() = rule.onAllNodesWithTag("stop_not_sent", useUnmergedTree = true)

    /** One finger, through MainActivity.dispatchTouchEvent like a real touch (TouchGuard sees it), as PararWinsAppTest does. */
    private fun touch(action: Int, tag: String, downTime: Long) = rule.runOnUiThread {
        val c = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInWindow.center
        val ev = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, c.x, c.y, 0)
        ev.source = 0x1002
        rule.activity.dispatchTouchEvent(ev)
        ev.recycle()
    }

    /** Holds Subir cabeza 600 ms, Bluetooth turns busy for [busyMs], then the finger lifts. */
    private fun busyRelease(busyMs: Long) {
        val at = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, "key_HEAD_UP", at)
        runBle(600)
        assertTrue("HEAD_UP" in bed.frames.map { it.name }, "the hold started: ${bed.frames.map { it.name }}")
        mark = bed.frames.size
        Links.busyFor(busyMs)
        touch(MotionEvent.ACTION_UP, "key_HEAD_UP", at)
        runBle(1)
    }

    @Test
    fun `H-12 AC-127 AC-129 while the release STOP retries the screen does not say everything stopped`() {
        busyRelease(3_000)
        runBle(2_000)
        texts(R.string.msg_send_failed).assertCountEquals(0)
        notice().assertCountEquals(0)
        runBle(2_000)
        assertEquals(listOf("STOP"), names().filter { it != "STATUS_QUERY" }.take(1), "${names()}")
        val at = bed.head
        runBle(2_000)
        assertEquals(at, bed.head)
        texts(R.string.msg_send_failed).assertCountEquals(0)
        notice().assertCountEquals(0)
    }

    @Test
    fun `H-12 AC-129 busy for more than 10 s, the PARAR key says it could not stop, a key sent hides it`() {
        busyRelease(12_000)
        runBle(9_500)
        notice().assertCountEquals(0)
        runBle(1_000)
        notice().assertCountEquals(1)
        texts(R.string.msg_send_failed).assertCountEquals(0)
        runBle(2_000)
        rule.onNodeWithTag("key_LIGHT").performTouchInput { down(center); up() }
        runBle(500)
        notice().assertCountEquals(0)
    }
}
