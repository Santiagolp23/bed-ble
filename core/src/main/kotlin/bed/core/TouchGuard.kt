package bed.core

/** Raw window touch actions (Android's MotionEvent.actionMasked), without Android. */
enum class TouchAction { DOWN, POINTER_DOWN, MOVE, POINTER_UP, UP, CANCEL, OTHER }

/** One finger of one gesture. [n] counts finger-downs: the same pointer id going down again is a different finger. */
data class TouchToken(val id: Int, val gesture: Long, val n: Long = 0)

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
 * - `third-finger`: a third finger went down anywhere while a hold is bound (spec 013 AC-58, A-32). Hold or no hold, it
 *   also spends the three fingers (spec 019 AC-94);
 * - `up`: the held finger lifted (a clean release).
 * Spec 013: up to two holds, each bound to its own finger ([bind] with `alongside`); a second finger on a motor key
 * ([onTouch] `onMotorKey`) keeps the first hold.
 * Spec 017: a stop ([stop], ACTION_CANCEL, or a touch that cuts a pressed motor key) spends every finger that went
 * down before it. A spent finger never starts or restarts anything ([fresh] is false), however late its press runs.
 * Thread-safe: every method holds the lock; [onEnd] runs after it is released.
 */
class TouchGuard(private val onEnd: (BedCommand, String) -> Unit) {
    private var gesture = 0L
    private var count = 0L // finger-downs so far
    private var spent = 0L // fingers up to this one went down before the last stop
    private var waited = 0L // the same, for the last PARAR that had to wait: those do nothing at all (spec 019)
    private var touching: TouchToken? = null // the finger of the raw event the screen is handling now
    private val onKeys = mutableSetOf<Long>() // fingers that pressed a motor key, bound already or still queued
    private val down = mutableMapOf<Int, TouchToken>() // pointer id -> the finger
    private var last: TouchToken? = null
    private val holds = linkedMapOf<BedCommand, TouchToken>() // at most 2 (spec 013)

    /** True while a hold is bound (for logging raw events during holds only). */
    val bound: Boolean @Synchronized get() = holds.isNotEmpty()

    /** The finger that went down last, if it is still down: the one a press right now belongs to. */
    @Synchronized
    fun current(): TouchToken? = last?.takeIf { alive(it) }

    /** [current], for a motor key: from now on a cut of this finger counts as a stop, even before [bind]. */
    @Synchronized
    fun pressKey(): TouchToken? = current()?.also { onKeys += it.n }

    /** The finger behind a tap right now (presets and the light fire on lift); no touch event (TalkBack) = a new one. */
    @Synchronized
    fun tapping(): TouchToken = touching ?: TouchToken(NO_POINTER, gesture, ++count)

    /** The screen is done with the last [onTouch] event. */
    @Synchronized
    fun onTouchDone() { touching = null }

    /** A stop: every finger that went down until now is spent. */
    @Synchronized
    fun stop() { spent = count }

    /** PARAR had to wait to arrive, or expired: every finger that went down until now does nothing, not even the light. */
    @Synchronized
    fun pararWaited() {
        spent = count
        waited = count
    }

    /** This finger went down before the end of such a wait. */
    @Synchronized
    fun waited(t: TouchToken): Boolean = t.n <= waited

    /** No stop since this finger went down. */
    @Synchronized
    fun fresh(t: TouchToken): Boolean = t.n > spent

    /** [onMotorKey]: this DOWN landed on a motor key ([KeyAreas]); only matters for a second finger. */
    fun onTouch(action: TouchAction, pointerId: Int, onMotorKey: Boolean = false) {
        val ends: List<Pair<BedCommand, String>> = synchronized(this) {
            val all = holds.keys.toList()
            var lifted: TouchToken? = null
            val (ended, why) = when (action) {
                TouchAction.DOWN -> {
                    if (motorPressed()) spent = count
                    gesture++
                    down.clear()
                    onKeys.clear()
                    last = TouchToken(pointerId, gesture, ++count).also { down[pointerId] = it }
                    all to "new-down"
                }
                TouchAction.POINTER_DOWN -> {
                    val third = (down.keys + pointerId).size >= MAX_FINGERS
                    // A cut spends the fingers before it. A third finger, anywhere, spends all three: whatever they left
                    // waiting for a busy Bluetooth must not run once one of them has lifted (H-7, spec 019).
                    if (third) spent = count + 1 else if (motorPressed() && !onMotorKey) spent = count
                    last = TouchToken(pointerId, gesture, ++count).also { down[pointerId] = it }
                    when {
                        third -> all to "third-finger"
                        !onMotorKey -> all to "new-down"
                        else -> emptyList<BedCommand>() to ""
                    }
                }
                TouchAction.POINTER_UP -> {
                    lifted = down[pointerId]
                    down.remove(pointerId)
                    holds.filterValues { it.id == pointerId }.keys.toList() to "up"
                }
                TouchAction.UP -> { lifted = down[pointerId]; down.clear(); all to "up" }
                TouchAction.CANCEL -> { spent = count; down.clear(); all to "cancel" }
                TouchAction.MOVE, TouchAction.OTHER -> emptyList<BedCommand>() to ""
            }
            touching = lifted ?: last.takeIf { action == TouchAction.DOWN || action == TouchAction.POINTER_DOWN }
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

    private fun alive(t: TouchToken) = down[t.id] == t && t.n > spent

    /** A motor key is pressed by a finger that is still down and not spent, bound or not. */
    private fun motorPressed() = holds.isNotEmpty() || down.values.any { it.n in onKeys && it.n > spent }

    private companion object {
        const val MAX_HOLDS = 2
        const val MAX_FINGERS = 3
        const val NO_POINTER = -1
    }
}
