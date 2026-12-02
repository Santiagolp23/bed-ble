package dev.santi.bed.sim

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.platform.app.InstrumentationRegistry

/**
 * Touches injected through the system input pipeline (UiAutomation), like a real finger or `adb input`.
 * The A06 run of v0.1.40 showed Compose's test injector landing taps on the wrong key and leaving a key
 * "held" across activity restarts (video bed-sim-4.mp4 at ~18 s: Modo ◀ stuck pressed after a tap aimed at
 * Encender/apagar), while `adb input swipe` holds worked. Positions are the key's real screen bounds.
 */
class SystemTouch(private val rule: SimRule) {
    private val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    private var downTime = 0L

    /** Event time of the last finger-down, to measure the app's reaction from the touch itself. */
    var lastDownAt = 0L
        private set
    private val pointers = linkedMapOf<Int, Pair<Float, Float>>() // pointer id -> screen position

    /** Center of the node tagged [tag], in screen pixels. */
    fun center(tag: String): Pair<Float, Float> {
        val b = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        val loc = IntArray(2).also { rule.activity.window.decorView.getLocationOnScreen(it) }
        return (loc[0] + b.center.x) to (loc[1] + b.center.y)
    }

    fun down(tag: String, id: Int = 0) {
        val p = center(tag)
        val first = pointers.isEmpty()
        if (first) downTime = SystemClock.uptimeMillis()
        pointers[id] = p
        lastDownAt = SystemClock.uptimeMillis()
        val action = if (first) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_POINTER_DOWN or (pointers.keys.indexOf(id) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        inject(action)
    }

    /**
     * Slides pointer [id] onto the center of the node tagged [tag]. Stays on screen: v0.1.45 moved 1500 px down
     * from Subir cabeza, off the A06's 1600 px screen, and the system refused the event.
     */
    fun moveTo(tag: String, id: Int = 0) {
        pointers[id] = center(tag)
        inject(MotionEvent.ACTION_MOVE)
    }

    fun up(id: Int = 0) {
        val action = if (pointers.size == 1) MotionEvent.ACTION_UP else MotionEvent.ACTION_POINTER_UP or (pointers.keys.indexOf(id) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        inject(action)
        pointers.remove(id)
    }

    /** Holds the finger still for [ms], with a small move every 100 ms like a real finger. */
    fun keep(ms: Long) {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) {
            Thread.sleep(minOf(100L, end - SystemClock.uptimeMillis()).coerceAtLeast(1))
            if (pointers.isNotEmpty()) inject(MotionEvent.ACTION_MOVE)
        }
    }

    fun tap(tag: String) {
        down(tag)
        Thread.sleep(60)
        up()
    }

    fun hold(tag: String, ms: Long) {
        down(tag)
        keep(ms)
        up()
    }

    private fun inject(action: Int) {
        val ids = pointers.keys.toList()
        val props = Array(ids.size) { i -> MotionEvent.PointerProperties().apply { id = ids[i]; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(ids.size) { i ->
            MotionEvent.PointerCoords().apply {
                val (px, py) = pointers.getValue(ids[i]); x = px; y = py; pressure = 1f; size = 1f
            }
        }
        val ev = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, ids.size, props, coords, 0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_TOUCHSCREEN, 0)
        check(automation.injectInputEvent(ev, true)) { "the system refused the injected touch" }
        ev.recycle()
    }
}
