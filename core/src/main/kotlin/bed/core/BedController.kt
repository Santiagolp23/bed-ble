package bed.core

fun interface FrameSink { fun send(frame: ByteArray) }

fun interface Cancellable { fun cancel() }

interface Scheduler {
    fun now(): Long
    fun schedule(delayMs: Long, task: () -> Unit): Cancellable
}

data class Timing(
    val repeatMs: Long = 300, // [source: docs/okin-cb2442-codes.md, OKIN capture]
    val oneshotStopMs: Long = 105, // [source: same]
    val maxHoldMs: Long = 60_000, // owner decision 2026-12-01 (spec 009); was 30 s
    val pararKeepMs: Long = 10_000, // [assumption] signed by the owner in H-5, H-6, H-9 (spec 019)
    val pararRetryMs: Long = 15, // pause between rounds of tries of a refused PARAR: WriteRetry's own gap
)

sealed interface ControllerEvent {
    data class Started(val cmd: BedCommand) : ControllerEvent
    data object Stopped : ControllerEvent
    data class CapReached(val cmd: BedCommand) : ControllerEvent
    /** One of two held motor keys was released; the other keeps going (spec 013). */
    data class Released(val cmd: BedCommand) : ControllerEvent
    data class SendFailed(val error: Throwable) : ControllerEvent
}

/**
 * The safety logic between the buttons and the bed. One action at a time:
 * - MOTOR: frame now and every [Timing.repeatMs] while held; STOP at once on release (spec 011: <= 100 ms
 *   after any end of a hold, owner 2026-12-02; the OKIN app waits 200 ms); forced STOP at [Timing.maxHoldMs];
 *   no frame once [mayContinue] says no (screen off): STOP instead.
 * - ONESHOT: one frame, STOP [Timing.oneshotStopMs] later.
 * - A new press pre-empts the current action with an immediate STOP; [add] instead holds a second motor key with
 *   the first (spec 013): one frame with the OR of their motor bits ([MotorBits]), opposite directions of one
 *   motor cancel, a third key stops everything, the cap counts from the first key.
 * - Any send failure cancels everything and makes one STOP attempt; refused, that STOP insists (below).
 * - PARAR ([stopAll]) insists until it arrives ([PararDelivery], spec 019), ahead of everything else. A refused STOP that
 *   is not PARAR insists the same way, at most 10 s from its first try (spec 024, H-12).
 * Not thread-safe: call it, and run the [Scheduler]'s tasks, on one thread.
 */
class BedController(
    private val sink: FrameSink,
    private val scheduler: Scheduler,
    private val timing: Timing = Timing(),
    /** Called after each motor frame of a hold is sent (status queries fit in between, spec 009). */
    private val onMotorFrame: (BedCommand) -> Unit = {},
    /** Called after each STOP frame is sent, so the final position can be asked for (spec 010). */
    private val onStopSent: () -> Unit = {},
    /** Asked right before every motor frame; false (screen off) ends the hold with a STOP instead (spec 011). */
    private val mayContinue: () -> Boolean = { true },
    pararHooks: PararHooks = PararHooks(),
    private val listener: (ControllerEvent) -> Unit = {},
) {
    private var current: BedCommand? = null // the one-shot in progress, or the first held motor
    private val heldKeys = linkedSetOf<BedCommand>() // motor keys held now (max 2, spec 013)
    private var stopOwed = false // one-shot: its STOP is scheduled
    private var pressedAt = 0L // start of the hold: the cap counts from here (A-36)
    private var tickStart = 0L // the 300 ms cadence counts from here (restarts when the held set changes)
    private var framesSent = 0L
    private var moving = false // a motor frame went out since the last STOP
    private var tickTimer: Cancellable? = null
    private var generation = 0 // bumps on every reset, so a stale timer task does nothing
    private val timers = mutableListOf<Cancellable>()
    private var stopFirstTry: Long? = null // while a STOP is being written outside PARAR's delivery
    private val parar = PararDelivery(sink, scheduler, timing, pararHooks, onStopSent)

    /** The action in progress (motor held or one-shot waiting for its STOP), else null. */
    val active: BedCommand? get() = current

    /** The motor keys held now (0, 1 or 2). */
    val held: Set<BedCommand> get() = heldKeys.toSet()

    /** Something is in progress: a motor held, a one-shot waiting for its STOP, or PARAR on its way. */
    val busy: Boolean get() = current != null || stopOwed || parar.pending

    /** PARAR was touched and has neither arrived nor expired. */
    val pararPending: Boolean get() = parar.pending && parar.isParar

    /** PARAR, or a refused STOP after the end of a hold, is insisting (spec 024). */
    val stopPending: Boolean get() = parar.pending

    /** A STOP being written now was first tried 10 s ago or more (the phone slept): no more tries (spec 024 INV-11). */
    val stopTryExpired: Boolean get() = stopFirstTry?.let { parar.now() - it >= timing.pararKeepMs } == true

    /** Asked before every write try while PARAR is pending: only its own frames, and only until it expires. */
    val pararMayWrite: Boolean get() = parar.sending && !parar.expired

    /**
     * PARAR: STOP now; with [massageOff], also the absolute all-massage-off frame right after and
     * STOP 105 ms later (like a one-shot). Never sends the massage toggle. Insists until it arrives, at most
     * [Timing.pararKeepMs] after [touchedAt].
     */
    fun stopAll(massageOff: Boolean, touchedAt: Long = parar.now()) {
        reset()
        parar.start(massageOff, touchedAt)
        listener(ControllerEvent.Stopped)
    }

    /** True if a key may go out: PARAR is not pending, or only its closing STOP was missing and that just went out. */
    fun clearOfParar(): Boolean = parar.finish()

    /** The link is usable again: a pending PARAR goes out first. */
    fun linkReady() = parar.attempt()

    fun press(cmd: BedCommand) {
        if (cmd.kind == Kind.STOP) return cancel()
        if (!clearOfParar()) return
        if (current != null || stopOwed) {
            reset()
            if (!send(BedCommand.STOP)) return
        }
        current = cmd
        listener(ControllerEvent.Started(cmd))
        if (cmd.kind == Kind.MOTOR) {
            heldKeys += cmd
            pressedAt = scheduler.now()
            later(timing.maxHoldMs) { capReached(cmd) }
            restartTicks()
        } else if (send(cmd)) {
            stopOwed = true
            later(timing.oneshotStopMs) { stopNow() }
        }
    }

    /**
     * A second motor key held alongside the first (spec 013): the combined frame goes out at once and the cadence
     * restarts from it; the cap does not. Nothing held: same as [press]. Already held: nothing. Two held: [cancel].
     */
    fun add(cmd: BedCommand) {
        if (cmd.kind != Kind.MOTOR || heldKeys.isEmpty()) return press(cmd)
        if (cmd in heldKeys) return
        if (heldKeys.size >= MAX_KEYS) return cancel()
        heldKeys += cmd
        listener(ControllerEvent.Started(cmd))
        restartTicks()
    }

    /** The last held key: STOP at once. One of two: the frame without its bits goes out at once (spec 013 AC-56). */
    fun release(cmd: BedCommand) {
        if (cmd !in heldKeys) return
        if (heldKeys.size == 1) return stopNow()
        heldKeys -= cmd
        if (current == cmd) current = heldKeys.first()
        listener(ControllerEvent.Released(cmd))
        restartTicks()
    }

    /** STOP right now, whatever is going on (also when idle: a preset may be travelling). */
    fun cancel() {
        reset()
        if (!parar.pending) return stopNow()
        parar.attempt()
        listener(ControllerEvent.Stopped)
    }

    /** The connection dropped: nothing can be sent; the box stops motors on its own. */
    fun linkLost() {
        reset()
        parar.linkLost()
        listener(ControllerEvent.Stopped)
    }

    private fun restartTicks() {
        tickTimer?.cancel()
        tickStart = scheduler.now()
        framesSent = 0
        motorTick()
    }

    /** One tick: the frame of the keys held now; none left (opposite keys): one STOP if a motor was moving. */
    private fun motorTick() {
        if (!mayContinue()) return stopNow()
        val frame = MotorBits.combine(heldKeys)
        if (frame == null) {
            if (moving) {
                if (!send(BedCommand.STOP)) return
                moving = false
            }
        } else {
            if (!sendFrame(frame, isStop = false)) return
            moving = true
            onMotorFrame(heldKeys.first())
        }
        framesSent++
        val next = tickStart + framesSent * timing.repeatMs
        if (next - pressedAt < timing.maxHoldMs) {
            val gen = generation
            tickTimer = scheduler.schedule(next - scheduler.now()) { if (gen == generation) motorTick() }
        }
    }

    private fun capReached(cmd: BedCommand) {
        val first = heldKeys.firstOrNull() ?: cmd
        reset()
        if (send(BedCommand.STOP)) listener(ControllerEvent.CapReached(first))
    }

    private fun stopNow() {
        reset()
        if (send(BedCommand.STOP)) listener(ControllerEvent.Stopped)
    }

    private fun send(cmd: BedCommand): Boolean = sendFrame(cmd.frame, isStop = cmd == BedCommand.STOP)

    /** Sends one frame. On failure: drop everything, one STOP attempt (unless that was the STOP), report. */
    private fun sendFrame(frame: ByteArray, isStop: Boolean): Boolean {
        val at = parar.now()
        try {
            if (isStop) stopFirstTry = at
            sink.send(frame)
            if (isStop) onStopSent()
            return true
        } catch (e: StopRequested) {
            if (!isStop) { // a stop was touched while this frame waited: the hold ends here (spec 017)
                stopNow()
                return false
            }
            reset() // a STOP past its 10 s: [insist] gives it up and says so
            parar.insist(at)
            listener(ControllerEvent.SendFailed(e))
            return false
        } catch (e: Exception) {
            reset()
            // A refused STOP, or a refused frame whose STOP is refused too: it insists (spec 024, H-12).
            val stopped = !isStop && runCatching { sink.send(BedCommand.STOP.frame) }.isSuccess
            if (!stopped) parar.insist(at)
            listener(ControllerEvent.SendFailed(e))
            return false
        } finally {
            stopFirstTry = null
        }
    }

    private fun later(delayMs: Long, task: () -> Unit) {
        val gen = generation
        timers += scheduler.schedule(delayMs) { if (gen == generation) task() }
    }

    private fun reset() {
        generation++
        timers.forEach { it.cancel() }
        timers.clear()
        tickTimer?.cancel()
        tickTimer = null
        current = null
        heldKeys.clear()
        moving = false
        stopOwed = false
    }

    private companion object {
        const val MAX_KEYS = 2 // spec 013 A-32
    }
}
