package bed.core

/** Raw window touch actions (Android's MotionEvent.actionMasked), without Android. */
enum class TouchAction { DOWN, POINTER_DOWN, MOVE, POINTER_UP, UP, CANCEL, OTHER }

/** One finger of one gesture: the same pointer id in a later gesture is a different finger. */
data class TouchToken(val id: Int, val gesture: Long)

/**
 * Knows from the raw window touch stream whether the finger holding a motor key is still down (spec 011 round 2).
 *
 * Hub v0.1.59 c1b: DOWN on Subir cabeza, `input tap` on PARAR (a second DOWN, same pointer id), then UP. Compose's
 * gesture code never ended the hold and HEAD_UP went out for 58 s with no finger on screen. So the app feeds every
 * raw event here, before Compose ([onTouch], UI thread), binds a hold to the finger that pressed it ([bind], BLE
 * thread), and the controller asks [stillHeld] before every motor frame (the 300 ms watchdog, AC-49).
 *
 * Ends (AC-48), reported once per bind through [onEnd] (UI thread):
 * - `cancel`: ACTION_CANCEL (Android took the gesture: shade, system gesture, palm, window change);
 * - `new-down`: a new gesture started (DOWN, even with the same pointer id) or a second finger went down;
 * - `up`: the held finger lifted (a clean release).
 * Thread-safe: every method holds the lock; [onEnd] runs after it is released.
 */
class TouchGuard(private val onEnd: (BedCommand, String) -> Unit) {
    private var gesture = 0L
    private val down = mutableMapOf<Int, Long>() // pointer id -> gesture it went down in
    private var last: TouchToken? = null
    private var held: BedCommand? = null
    private var heldBy: TouchToken? = null

    /** True while a hold is bound (for logging raw events during holds only). */
    val bound: Boolean @Synchronized get() = held != null

    /** The finger that went down last, if it is still down: the one a press right now belongs to. */
    @Synchronized
    fun current(): TouchToken? = last?.takeIf { alive(it) }

    fun onTouch(action: TouchAction, pointerId: Int) {
        val end: Pair<BedCommand, String>? = synchronized(this) {
            val why = when (action) {
                TouchAction.DOWN -> {
                    gesture++
                    down.clear()
                    down[pointerId] = gesture
                    last = TouchToken(pointerId, gesture)
                    "new-down"
                }
                TouchAction.POINTER_DOWN -> {
                    down[pointerId] = gesture
                    last = TouchToken(pointerId, gesture)
                    "new-down"
                }
                TouchAction.POINTER_UP -> {
                    down.remove(pointerId)
                    if (heldBy?.id == pointerId) "up" else null
                }
                TouchAction.UP -> { down.clear(); "up" }
                TouchAction.CANCEL -> { down.clear(); "cancel" }
                TouchAction.MOVE, TouchAction.OTHER -> null
            }
            val cmd = held
            if (why == null || cmd == null) null else { unbindLocked(); cmd to why }
        }
        end?.let { (cmd, why) -> onEnd(cmd, why) }
    }

    /** Binds a hold of [cmd] to [token]. False (nothing bound) if that finger is no longer down. */
    @Synchronized
    fun bind(cmd: BedCommand, token: TouchToken?): Boolean {
        unbindLocked()
        if (token == null || !alive(token)) return false
        held = cmd
        heldBy = token
        return true
    }

    /** The watchdog question: is [cmd] the bound hold and is its finger, from its gesture, still down? */
    @Synchronized
    fun stillHeld(cmd: BedCommand): Boolean = held == cmd && heldBy?.let(::alive) == true

    /** The hold ended some other way (release, STOP, cap, send failure). */
    @Synchronized
    fun unbind() = unbindLocked()

    private fun unbindLocked() {
        held = null
        heldBy = null
    }

    private fun alive(t: TouchToken) = down[t.id] == t.gesture
}
