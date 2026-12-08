package bed.core

/** The BLE thread's queue: [post] at the end; [postFirst] ahead of everything already waiting (spec 008). */
interface BleQueue {
    fun post(block: () -> Unit)
    fun postFirst(block: () -> Unit)
}

/**
 * Everything between the fingers and [BedController] (moved here from the Android view model in spec 017, so the
 * ordering between the UI thread and the BLE thread is tested with a fake queue). UI thread: [onTouch] (every raw
 * event, before the screen sees it), [onTouchDone], [press], [release], [stop], [stopAll], [dropPresses]. The rest runs on the BLE
 * thread.
 *
 * PARAR always wins (spec 017): a press waits in the queue and a stop jumps it, so a press may run after a stop that
 * was touched later. So every stop first spends the fingers that are down ([TouchGuard.stop]), and nothing that moves
 * the bed goes out for a spent finger: not a press ([pressNow]), not a frame already being written ([mayMove]).
 * Stops touched on the screen spend at the touch, not when they run: a key touched right after must work.
 */
class BedRemote(
    private val queue: BleQueue,
    scheduler: Scheduler,
    sink: FrameSink,
    private val ready: () -> Boolean,
    private val screenOn: () -> Boolean = { true },
    timing: Timing = Timing(),
    onMotorFrame: () -> Unit = {},
    onStopSent: () -> Unit = {},
    private val onEvent: (ControllerEvent) -> Unit = {},
    /** Whether PARAR also sends the massage-off frame ([PararPolicy]). */
    private val massageOff: () -> Boolean = { true },
    /** A key went to the controller (massage prediction). */
    private val onPressed: (BedCommand) -> Unit = {},
    /** PARAR went to the controller with the massage-off frame. */
    private val onAllOff: () -> Unit = {},
    /** The clock of PARAR's 10 s: monotonic and counting phone sleep (spec 019). Called from both threads. */
    private val elapsed: () -> Long = scheduler::now,
    /** BLE thread, on change: whether the screen must say that PARAR did not reach the bed (spec 019). */
    private val onNotArrived: (Boolean) -> Unit = {},
    private val log: (String) -> Unit = {},
) {
    private val controller: BedController = BedController(
        sink,
        scheduler,
        timing,
        onMotorFrame = { onMotorFrame() },
        onStopSent = onStopSent,
        mayContinue = ::mayContinue, // checked before every motor frame (the 300 ms tick)
        listener = ::onControllerEvent,
    )

    /**
     * The raw window touch stream (spec 011 round 2, hub v0.1.59 c1b: a cut gesture left HEAD_UP running 58 s).
     * A cancel, a new touch or the held finger's lift ends the hold at once.
     */
    private val touchGuard = TouchGuard(::onTouchEnd)
    private var rawAt = 0L // event time of the raw event being fed (UI thread), for the cancel log line
    private val clock = scheduler::now
    private var connected = false // BLE thread
    private var mover: TouchToken? = null // BLE thread: the finger behind the last press that moves the bed
    private var rawSeq = 0L // raw events fed so far (UI thread)
    private var cancelSeq = -1L // the raw event whose cut already posted a cancel: two holds cut at once, one STOP

    /** Between frames: the screen is checked every 25 ms while a motor is held; off -> STOP at once (spec 011). */
    private val holdWatch = HoldWatch(
        scheduler,
        holding = { controller.held.isNotEmpty() },
        screenOn = screenOn,
        onScreenOff = {
            log("cancel=${heldNames()} why=screen-off (screen off mid-hold: STOP)")
            touchGuard.stop()
            controller.cancel()
        },
    )

    val active: BedCommand? get() = controller.active
    val held: Set<BedCommand> get() = controller.held
    val busy: Boolean get() = controller.busy

    /** PARAR was touched and has not reached the bed yet, nor expired (spec 019). */
    val pararPending: Boolean get() = false

    /** A finger is bound to a hold (for logging raw events during holds only). */
    val touchBound: Boolean get() = touchGuard.bound

    private fun heldNames() = controller.held.joinToString("+") { it.name }.ifEmpty { controller.active?.name ?: "null" }

    // --- UI thread ----------------------------------------------------------------------------

    fun onTouch(action: TouchAction, pointerId: Int, onMotorKey: Boolean = false, eventTime: Long = 0) {
        rawAt = eventTime
        rawSeq++
        touchGuard.onTouch(action, pointerId, onMotorKey)
    }

    /** The screen is done with the raw event last fed. */
    fun onTouchDone() = touchGuard.onTouchDone()

    /** From [touchGuard]: the held finger lifted (release) or the gesture was cut (STOP first in the queue). */
    private fun onTouchEnd(cmd: BedCommand, why: String) {
        if (why == "up") {
            log("release=${cmd.name} src=window t=$rawAt")
            queue.postFirst { controller.release(cmd) }
        } else {
            log("cancel=${cmd.name} why=$why t=$rawAt seen=${clock()}")
            if (cancelSeq == rawSeq) return // the other hold of the same cut: its STOP is already first in the queue
            cancelSeq = rawSeq
            queue.postFirst { stopMotion() }
        }
    }

    fun press(cmd: BedCommand) {
        log("tap=${cmd.name}") // on touch down: start of the latency measurement
        val finger = when { // the finger pressing now (same event)
            cmd.kind == Kind.MOTOR -> touchGuard.pressKey()
            cmd.moves -> touchGuard.tapping()
            else -> null
        }
        queue.post { pressNow(cmd, finger) }
    }

    /** STOP goes out inside release(), at once (spec 011: <= 100 ms after the finger lifts). */
    fun release(cmd: BedCommand) {
        log("release=${cmd.name}")
        queue.post { controller.release(cmd) }
    }

    /** STOP now: [why] = gesture, pause, focus, screen-off. Logged as `cancel=<KEY>` when a key was held. */
    fun stop(why: String) {
        dropPresses()
        queue.postFirst {
            controller.active?.let { log("cancel=${heldNames()} why=$why") }
            stopMotion()
        }
    }

    /** A stop was asked for: no press made until now may move the bed any more (the STOP itself is the caller's). */
    fun dropPresses() = touchGuard.stop()

    /** PARAR: STOP plus the absolute all-massage-off frame. Never the on/off toggle: it could turn massage ON. */
    fun stopAll() {
        dropPresses()
        log("tap=STOP")
        queue.postFirst {
            if (!ready()) {
                controller.linkLost()
            } else {
                val off = massageOff()
                controller.stopAll(off)
                if (off) onAllOff()
            }
        }
    }

    // --- BLE thread ---------------------------------------------------------------------------

    private fun pressNow(cmd: BedCommand, finger: TouchToken?) {
        if (!ready()) return
        if (cmd.moves && (!connected || finger?.let(touchGuard::fresh) == false)) {
            log("drop=${cmd.name} why=${if (connected) "stopped" else "not-connected"}")
            return
        }
        // A second motor key while the first one's finger is still down: hold both (spec 013, AC-54).
        val alongside = cmd.kind == Kind.MOTOR && controller.held.isNotEmpty() && cmd !in controller.held &&
            touchGuard.held().isNotEmpty()
        if (cmd.kind == Kind.MOTOR && !touchGuard.bind(cmd, finger, alongside)) {
            // That finger was already gone, or a third finger: no motor frame, everything stops (AC-58).
            log("cancel=${cmd.name} why=no-finger held=${heldNames()}")
            controller.cancel()
            return
        }
        if (cmd.moves) mover = finger
        if (alongside) log("add=${cmd.name} held=${heldNames()}")
        if (alongside) controller.add(cmd) else controller.press(cmd) // the frame goes out first; the screen follows
        if (cmd.kind == Kind.MOTOR) holdWatch.onHoldStart()
        onPressed(cmd)
    }

    /** STOP if connected; if not, nothing can be sent: just forget the hold. */
    fun stopMotion() {
        if (ready()) controller.cancel() else controller.linkLost()
    }

    fun linkLost() {
        dropPresses()
        controller.linkLost()
    }

    /** The link became usable or not: either way, a finger already down needs a new touch. */
    fun onConnected(value: Boolean) {
        if (value == connected) return
        connected = value
        dropPresses()
    }

    /** Asked before every write try: a frame that moves the bed needs a press with no stop since ([WriteRetry]). */
    fun mayMove(frame: ByteArray): Boolean = !BedCommand.moves(frame) || mover?.let(touchGuard::fresh) == true

    /** Before every motor frame: the screen is on and the finger that pressed is still down (AC-49 watchdog). */
    private fun mayContinue(): Boolean {
        val held = controller.held
        if (!screenOn()) {
            log("cancel=${heldNames()} why=screen-off")
            touchGuard.stop()
            return false
        }
        // Every held key's own finger must still be down; one gone without its lift reaching us: stop all (AC-59).
        if (held.isEmpty() || !held.all(touchGuard::stillHeld)) {
            log("cancel=${heldNames()} why=watchdog")
            return false
        }
        return true
    }

    private fun onControllerEvent(e: ControllerEvent) {
        if (e is ControllerEvent.CapReached || e is ControllerEvent.SendFailed) touchGuard.stop()
        onEvent(e)
        when {
            e is ControllerEvent.Released -> touchGuard.unbind(e.cmd)
            e !is ControllerEvent.Started || e.cmd.kind != Kind.MOTOR -> touchGuard.unbind()
        }
    }
}
