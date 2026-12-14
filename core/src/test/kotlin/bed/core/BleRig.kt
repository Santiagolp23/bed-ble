package bed.core

import java.io.IOException

/**
 * Two threads in virtual time (spec 017). The BLE thread runs its queue one message at a time, like Android's Handler
 * ([postFirst] jumps ahead of everything); while a message sleeps ([sleep]: a write being retried) the queue waits but
 * the UI thread goes on: [ui] events run at their own time, also in the middle of that sleep.
 */
class FakeLooper : BleQueue, Scheduler {
    private class Msg(val due: Long, val run: () -> Unit)

    private var clock = 0L
    private val queue = mutableListOf<Msg>()
    private val uiEvents = mutableListOf<Msg>()

    override fun now() = clock
    override fun post(block: () -> Unit) { insert(queue, Msg(clock, block)) }
    override fun postFirst(block: () -> Unit) = queue.add(0, Msg(Long.MIN_VALUE, block))

    override fun schedule(delayMs: Long, task: () -> Unit): Cancellable {
        val m = Msg(clock + maxOf(0L, delayMs), task)
        insert(queue, m)
        return Cancellable { queue.remove(m) }
    }

    /** [block] happens on the UI thread at time [t]. */
    fun ui(t: Long, block: () -> Unit) = insert(uiEvents, Msg(t, block))

    private fun insert(list: MutableList<Msg>, m: Msg) {
        list.add(list.indexOfFirst { it.due > m.due }.takeIf { it >= 0 } ?: list.size, m)
    }

    /** The BLE thread blocks for [ms]. */
    fun sleep(ms: Long) = passTo(clock + ms)

    private fun passTo(t: Long) {
        while (uiEvents.isNotEmpty() && uiEvents[0].due <= t) {
            val e = uiEvents.removeAt(0)
            clock = maxOf(clock, e.due)
            e.run()
        }
        clock = maxOf(clock, t)
    }

    fun runTo(t: Long) {
        while (true) {
            val head = queue.firstOrNull()
            if (head != null && head.due <= clock) {
                queue.removeAt(0)
                head.run()
                continue
            }
            val next = minOf(head?.due ?: Long.MAX_VALUE, uiEvents.firstOrNull()?.due ?: Long.MAX_VALUE)
            if (next > t) break
            passTo(next)
        }
        passTo(t)
    }
}

/** [BedRemote] with the production write retry on a [FakeLooper], and fingers that touch keys like the app's screen does. */
class RemoteRig(timing: Timing = Timing(), connected: Boolean = true) {
    val looper = FakeLooper()
    var ready = connected // connected = false: the app just opened (spec 019)
    var screenOn = true

    /** The Bluetooth stack refuses writes until this time ("busy"). */
    var refuseUntil = 0L

    /** It also refuses these frames (spec 019). */
    var refuseIf: (hex: String) -> Boolean = { false }

    /** How far the clock that counts phone sleep is ahead of the looper's (spec 019). */
    var elapsedAhead = 0L

    /** What the screen was told, with its time (spec 019): "PARAR no llegó" on / off, massage all off, a key sent. */
    val notArrived = mutableListOf<Pair<Long, Boolean>>()

    /** "No se pudo parar" on / off, with its time (spec 024). */
    val stopNotSent = mutableListOf<Pair<Long, Boolean>>()
    val allOff = mutableListOf<Long>()
    val pressed = mutableListOf<Pair<Long, BedCommand>>()

    /** Frames that reached the bed. */
    val sent = mutableListOf<Pair<Long, String>>()
    var onWrite: (String) -> Unit = {}

    /** Every write tried, with whether the stack took it (called before [onWrite]). */
    var onAttempt: (hex: String, ok: Boolean) -> Unit = { _, _ -> }
    var onEvent: (ControllerEvent) -> Unit = {}

    private val retry = WriteRetry(mayMove = { remote.mayMove(it) }, sleep = looper::sleep)
    private val sink = FrameSink { f ->
        if (!ready) throw IOException("not connected")
        retry.send(f) { write(it.toHex()) }
    }
    val remote: BedRemote = BedRemote(
        queue = looper,
        scheduler = looper,
        sink = sink,
        ready = { ready },
        screenOn = { screenOn },
        timing = timing,
        onEvent = { onEvent(it) },
        onPressed = { pressed += looper.now() to it },
        onAllOff = { allOff += looper.now() },
        elapsed = { looper.now() + elapsedAhead },
        onNotArrived = { notArrived += looper.now() to it },
        onStopNotSent = { stopNotSent += looper.now() to it },
    )

    init { if (connected) remote.onConnected(true) }

    private fun write(hex: String): Boolean {
        val ok = looper.now() >= refuseUntil && !refuseIf(hex)
        onAttempt(hex, ok)
        if (!ok) return false
        sent += looper.now() to hex
        onWrite(hex)
        return true
    }

    /** Frames that move the bed (motor or preset), sent at or after [t]. */
    fun moving(t: Long = 0): List<Pair<Long, String>> = sent.filter { (at, hex) -> at >= t && moves(hex) }

    // --- fingers (UI thread); key = what is under the finger: a command, STOP = PARAR, null = empty space ------------

    private val fingers = linkedMapOf<Int, BedCommand?>()
    val fingersDown: Set<Int> get() = fingers.keys

    fun down(id: Int, key: BedCommand?) {
        val action = if (fingers.isEmpty()) TouchAction.DOWN else TouchAction.POINTER_DOWN
        fingers[id] = key
        remote.onTouch(action, id, onMotorKey = action == TouchAction.POINTER_DOWN && key?.kind == Kind.MOTOR, eventTime = looper.now())
        if (key == BedCommand.STOP) remote.stopAll()
        if (key?.kind == Kind.MOTOR || key?.name?.startsWith("MASSAGE_") == true) remote.press(key)
        remote.onTouchDone()
    }

    /** Presets (and the light) fire on lift, motor keys release. */
    fun up(id: Int) {
        val key = fingers.remove(id)
        remote.onTouch(if (fingers.isEmpty()) TouchAction.UP else TouchAction.POINTER_UP, id, eventTime = looper.now())
        if (key?.kind == Kind.MOTOR) remote.release(key)
        if (key?.kind == Kind.ONESHOT && !key.name.startsWith("MASSAGE_")) remote.press(key)
        remote.onTouchDone()
    }

    /** Android takes the gesture. */
    fun cancelTouch() {
        val keys = fingers.values.toList()
        fingers.clear()
        remote.onTouch(TouchAction.CANCEL, 0, eventTime = looper.now())
        if (keys.any { it?.kind == Kind.MOTOR }) remote.stop("gesture")
        remote.onTouchDone()
    }

    /** BLE thread: the link drops / comes back. */
    fun drop() = looper.post { ready = false; remote.linkLost(); remote.onConnected(false) }
    fun reconnect() = looper.post { ready = true; remote.onConnected(true) }

    /** BLE thread: a status query, not asking [BedRemote.busy] first, so only the write itself can say no. */
    fun query() = looper.post { runCatching { sink.send(Frames.bytes(Frames.STATUS_QUERY)) } }
}

fun moves(hex: String): Boolean = isMotorFrame(hex) || PRESETS.any { it.hex.lowercase() == hex }
