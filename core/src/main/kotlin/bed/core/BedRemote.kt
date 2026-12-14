package bed.core

import java.util.concurrent.atomic.AtomicInteger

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
 * PARAR also drops the massage keys touched before it, and while it is on its way ([PararDelivery]) no key goes out
 * (spec 019).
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
    /** A key's frame was accepted by Bluetooth (massage prediction). */
    private val onPressed: (BedCommand) -> Unit = {},
    /** PARAR's massage-off frame was accepted by Bluetooth. */
    onAllOff: () -> Unit = {},
    /** The clock of PARAR's 10 s: monotonic and counting phone sleep (spec 019). Called from both threads. */
    private val elapsed: () -> Long = scheduler::now,
    /** BLE thread, on change: whether the screen must say that PARAR did not reach the bed (spec 019). */
    private val onNotArrived: (Boolean) -> Unit = {},
    private val log: (String) -> Unit = {},
    /** BLE thread, on change: whether the screen must say that a STOP that is not PARAR could not be sent (spec 024). */
    private val onStopNotSent: (Boolean) -> Unit = {},
) {
    private var keysSent = 0L // BLE thread: frames accepted that are not STOP
    private val controller: BedController = BedController(
        FrameSink { f ->
            sink.send(f)
            if (f.contentEquals(BedCommand.STOP.frame)) stopNotSent(false) else keysSent++
        },
        scheduler,
        timing,
        onMotorFrame = { onMotorFrame() },
        onStopSent = onStopSent,
        mayContinue = ::mayContinue, // checked before every motor frame (the 300 ms tick)
        pararHooks = PararHooks(ready, elapsed, onAllOff, ::notArrived, ::pararWaited, ::stopNotSent),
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
    private val parars = AtomicInteger() // PARAR touches so far
    private var massageAt = 0 // BLE thread: [parars] when the massage key last sent was touched
    private var notArrived = false // BLE thread: the screen is saying so
    private var stopNotSent = false // BLE thread: the screen says "No se pudo parar"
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
    val pararPending: Boolean get() = controller.pararPending

    /** PARAR or a refused STOP after the end of a hold is insisting (spec 024). */
    val stopPending: Boolean get() = controller.stopPending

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
        // the finger pressing now (same event)
        val finger = if (cmd.kind == Kind.MOTOR) touchGuard.pressKey() else touchGuard.tapping()
        val parar = parars.get()
        queue.post { if (mayPress(cmd, finger, parar)) pressNow(cmd, finger) }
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

    /**
     * PARAR: STOP plus the absolute all-massage-off frame. Never the on/off toggle: it could turn massage ON. With no
     * link or a busy one it stays pending up to 10 s from now (spec 019).
     */
    fun stopAll() {
        dropPresses()
        parars.incrementAndGet()
        log("tap=STOP")
        val at = elapsed()
        queue.postFirst { controller.stopAll(massageOff(), at) }
    }

    // --- BLE thread ---------------------------------------------------------------------------

    /**
     * [parar]: what [parars] was when the key was touched. A stale key is dropped before it can hurry PARAR's closing STOP,
     * and checked again after: that STOP may have been what PARAR was waiting for.
     */
    private fun mayPress(cmd: BedCommand, finger: TouchToken?, parar: Int): Boolean {
        val why = stale(cmd, finger, parar)
            ?: if (controller.clearOfParar()) stale(cmd, finger, parar) else "parar-pending"
        if (why != null) log("drop=${cmd.name} why=$why") else if (cmd.massages) massageAt = parar
        return why == null
    }

    private fun stale(cmd: BedCommand, finger: TouchToken?, parar: Int): String? = when {
        !ready() -> "not-ready"
        cmd.moves && !connected -> "not-connected"
        cmd.moves && finger?.let(touchGuard::fresh) == false -> "stopped"
        cmd.massages && parar != parars.get() -> "parar"
        finger?.let(touchGuard::waited) == true -> "parar-waited"
        else -> null
    }

    private fun pressNow(cmd: BedCommand, finger: TouchToken?) {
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
        val before = keysSent
        if (alongside) controller.add(cmd) else controller.press(cmd) // the frame goes out first; the screen follows
        if (cmd.kind == Kind.MOTOR) holdWatch.onHoldStart()
        if (keysSent == before) return // refused, or dropped by a stop: nothing to predict (H-8)
        notArrived(false)
        stopNotSent(false)
        onPressed(cmd)
    }

    private fun notArrived(value: Boolean) {
        if (value == notArrived) return
        notArrived = value
        log("parar-arrived=${!value}")
        onNotArrived(value)
    }

    private fun stopNotSent(value: Boolean) {
        if (value == stopNotSent) return
        stopNotSent = value
        log("stop-sent=${!value}")
        onStopNotSent(value)
    }

    /** PARAR had to wait: whatever was touched meanwhile does nothing, however late it runs or lifts. */
    private fun pararWaited() {
        touchGuard.pararWaited()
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
        if (value) controller.linkReady()
    }

    /**
     * Asked before every write try ([WriteRetry]): a frame that moves the bed needs a press with no stop since; a massage
     * key, one with no PARAR since; and while PARAR (spec 019) or a refused STOP (spec 024) is pending nothing but its own
     * frames goes out.
     */
    fun mayMove(frame: ByteArray): Boolean = when {
        controller.stopPending -> controller.pararMayWrite
        BedCommand.STOP.frame.contentEquals(frame) -> !controller.stopTryExpired
        BedCommand.moves(frame) -> mover?.let(touchGuard::fresh) == true
        BedCommand.massages(frame) -> massageAt == parars.get()
        else -> true
    }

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
