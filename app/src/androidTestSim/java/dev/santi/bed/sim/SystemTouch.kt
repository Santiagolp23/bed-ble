package dev.santi.bed.sim

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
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

    /** Bounds of the node tagged [tag] in screen pixels: left, top, right, bottom. */
    fun bounds(tag: String): FloatArray {
        val b = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        val loc = IntArray(2).also { rule.activity.window.decorView.getLocationOnScreen(it) }
        return floatArrayOf(loc[0] + b.left, loc[1] + b.top, loc[0] + b.right, loc[1] + b.bottom)
    }

    /**
     * Swipes with the system's own `input swipe` (the hub showed the system accepts it; v0.1.45/47 injected moves
     * were refused). Blocks for about [ms]. Returns the fraction of the path at which it leaves [fromTag]'s bounds.
     */
    fun shellSwipe(fromTag: String, toTag: String, ms: Long): Double {
        val (x1, y1) = center(fromTag)
        val (x2, y2) = center(toTag)
        val b = bounds(fromTag)
        var exit = 1.0
        for (i in 0..1000) {
            val f = i / 1000.0
            val x = x1 + (x2 - x1) * f
            val y = y1 + (y2 - y1) * f
            if (x < b[0] || x > b[2] || y < b[1] || y > b[3]) { exit = f; break }
        }
        androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            .executeShellCommand("input swipe ${x1.toInt()} ${y1.toInt()} ${x2.toInt()} ${y2.toInt()} $ms")
        return exit
    }

    /** Center of the node tagged [tag], in screen pixels. */
    fun center(tag: String): Pair<Float, Float> {
        val b = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        val loc = IntArray(2).also { rule.activity.window.decorView.getLocationOnScreen(it) }
        return (loc[0] + b.center.x) to (loc[1] + b.center.y)
    }

    fun down(tag: String, id: Int = 0) = downAt(center(tag), id)

    /**
     * A finger down at a screen point [p] (e.g. a caption between keys). With [retry] = false a refused injection
     * throws at once (no retry that would restart the gesture): use it when the exact stream matters (c1b).
     */
    fun downAt(p: Pair<Float, Float>, id: Int = 0, retry: Boolean = true) {
        val first = pointers.isEmpty()
        if (first) downTime = SystemClock.uptimeMillis()
        pointers[id] = p
        lastDownAt = SystemClock.uptimeMillis()
        val action = if (first) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_POINTER_DOWN or (pointers.keys.indexOf(id) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        // Right after the app comes back from the background the system sometimes refuses the first touch
        // (hub v0.1.52, CancelTest setUp 0.6 s after focus): retry the finger-down for up to ~2 s.
        if (!retry) return inject(action)
        var tries = 0
        while (!tryInject(action)) {
            check(++tries < 10) { "the system refused the injected touch 10 times" }
            Thread.sleep(200)
            downTime = SystemClock.uptimeMillis()
            lastDownAt = downTime
        }
    }

    /**
     * Lifts the only finger and returns (just before, just after) the injection. Injection waits until the app has
     * handled the event, so "after" is when the app knew the finger was up (spec 011: latency counts from "before",
     * motor frames count as "after the end" from "after").
     */
    fun upTimed(): Pair<Long, Long> {
        val before = SystemClock.uptimeMillis()
        up()
        return before to SystemClock.uptimeMillis()
    }

    /**
     * Presses the power button like `adb shell input keyevent KEYCODE_POWER` (down + up), but injected from here so the
     * press time is exact (the shell `input` tool first starts a JVM). Returns the time just before the press.
     */
    fun pressPower(): Long {
        val at = SystemClock.uptimeMillis()
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val t = SystemClock.uptimeMillis()
            val ev = KeyEvent(at, t, action, KeyEvent.KEYCODE_POWER, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0,
                InputDevice.SOURCE_KEYBOARD)
            check(automation.injectInputEvent(ev, true)) { "the system refused the power key" }
        }
        return at
    }

    /** Injects ACTION_CANCEL for the fingers down (Android taking the gesture) and returns (just before, just after). */
    fun cancelTimed(): Pair<Long, Long> {
        val before = SystemClock.uptimeMillis()
        inject(MotionEvent.ACTION_CANCEL)
        pointers.clear()
        return before to SystemClock.uptimeMillis()
    }

    /** Forgets the fingers after the window went away (screen off): a best-effort lift, refusals ignored. */
    fun abandon() {
        if (pointers.size == 1) tryInject(MotionEvent.ACTION_CANCEL)
        pointers.clear()
    }

    /** Lifts every finger still down (second fingers first), refusals ignored: cleanup after a failed round. */
    fun liftAll() {
        while (pointers.size > 1) runCatching { up(pointers.keys.last()) }.onFailure { pointers.remove(pointers.keys.last()) }
        if (pointers.isNotEmpty()) runCatching { up(pointers.keys.first()) }
        pointers.clear()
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
        check(automation.injectInputEvent(ev, true)) {
            "the system refused the injected touch ${MotionEvent.actionToString(action)} pointers=$ids"
        }
        ev.recycle()
    }

    private fun tryInject(action: Int): Boolean = runCatching { inject(action) }.isSuccess
}
