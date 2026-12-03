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
 * Ends (AC-48), reported once per bound hold through [onEnd] (UI thread):
 * - `cancel`: ACTION_CANCEL (Android took the gesture: shade, system gesture, palm, window change);
 * - `new-down`: a new gesture started (DOWN, even with the same pointer id) or a second finger went down outside
 *   every motor key (spec 013 AC-57: PARAR, a preset, empty space; A-31 for everything but motor keys);
 * - `third-finger`: a third finger went down anywhere while a hold is bound (spec 013 AC-58, A-32);
 * - `up`: the held finger lifted (a clean release).
 * Spec 013: up to two holds, each bound to its own finger ([bind] with `alongside`); a second finger on a motor key
 * ([onTouch] `onMotorKey`) keeps the first hold.
 * Thread-safe: every method holds the lock; [onEnd] runs after it is released.
 */
class TouchGuard(private val onEnd: (BedCommand, String) -> Unit) {
    private var gesture = 0L
    private val down = mutableMapOf<Int, Long>() // pointer id -> gesture it went down in
    private var last: TouchToken? = null
    private val holds = linkedMapOf<BedCommand, TouchToken>() // at most 2 (spec 013)

    /** True while a hold is bound (for logging raw events during holds only). */
    val bound: Boolean @Synchronized get() = holds.isNotEmpty()

    /** The finger that went down last, if it is still down: the one a press right now belongs to. */
    @Synchronized
    fun current(): TouchToken? = last?.takeIf { alive(it) }

    /** [onMotorKey]: this DOWN landed on a motor key ([KeyAreas]); only matters for a second finger. */
    fun onTouch(action: TouchAction, pointerId: Int, onMotorKey: Boolean = false) {
        val ends: List<Pair<BedCommand, String>> = synchronized(this) {
            val all = holds.keys.toList()
            val (ended, why) = when (action) {
                TouchAction.DOWN -> {
                    gesture++
                    down.clear()
                    down[pointerId] = gesture
                    last = TouchToken(pointerId, gesture)
                    all to "new-down"
                }
                TouchAction.POINTER_DOWN -> {
                    down[pointerId] = gesture
                    last = TouchToken(pointerId, gesture)
                    when {
                        down.size >= MAX_FINGERS -> all to "third-finger"
                        !onMotorKey -> all to "new-down"
                        else -> emptyList<BedCommand>() to ""
                    }
                }
                TouchAction.POINTER_UP -> {
                    down.remove(pointerId)
                    holds.filterValues { it.id == pointerId }.keys.toList() to "up"
                }
                TouchAction.UP -> { down.clear(); all to "up" }
                TouchAction.CANCEL -> { down.clear(); all to "cancel" }
                TouchAction.MOVE, TouchAction.OTHER -> emptyList<BedCommand>() to ""
            }
            ended.forEach { holds.remove(it) }
            ended.map { it to why }
        }
        ends.forEach { (cmd, why) -> onEnd(cmd, why) }
    }

    /**
     * Binds a hold of [cmd] to [token]. [alongside] = keep the other hold that is still held (a second motor key,
     * max 2); false = replace it (one key, as before spec 013). False (nothing bound, every hold dropped) if that
     * finger is no longer down, three or more fingers are down, or two holds are already bound.
     */
    @Synchronized
    fun bind(cmd: BedCommand, token: TouchToken?, alongside: Boolean = false): Boolean {
        holds.entries.removeAll { !alive(it.value) }
        holds.remove(cmd)
        if (!alongside) holds.clear()
        if (token == null || !alive(token) || down.size >= MAX_FINGERS || holds.size >= MAX_HOLDS) {
            holds.clear()
            return false
        }
        holds[cmd] = token
        return true
    }

    /** The bound holds whose finger, from its gesture, is still down. */
    @Synchronized
    fun held(): Set<BedCommand> = holds.filterValues(::alive).keys.toSet()

    /** The watchdog question: is [cmd] a bound hold and is its finger, from its gesture, still down? */
    @Synchronized
    fun stillHeld(cmd: BedCommand): Boolean = holds[cmd]?.let(::alive) == true

    /** Every hold ended some other way (STOP, cap, send failure, pre-emption). */
    @Synchronized
    fun unbind() = holds.clear()

    /** One hold ended some other way (released through Compose). */
    @Synchronized
    fun unbind(cmd: BedCommand) {
        holds.remove(cmd)
    }

    private fun alive(t: TouchToken) = down[t.id] == t.gesture

    private companion object {
        const val MAX_HOLDS = 2
        const val MAX_FINGERS = 3
    }
}
