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
)

sealed interface ControllerEvent {
    data class Started(val cmd: BedCommand) : ControllerEvent
    data object Stopped : ControllerEvent
    data class CapReached(val cmd: BedCommand) : ControllerEvent
    data class SendFailed(val error: Throwable) : ControllerEvent
}

/**
 * The safety logic between the buttons and the bed. One action at a time:
 * - MOTOR: frame now and every [Timing.repeatMs] while held; STOP at once on release (spec 011: <= 100 ms
 *   after any end of a hold, owner 2026-12-02; the OKIN app waits 200 ms); forced STOP at [Timing.maxHoldMs];
 *   no frame once [mayContinue] says no (screen off): STOP instead.
 * - ONESHOT: one frame, STOP [Timing.oneshotStopMs] later.
 * - A new press pre-empts the current action with an immediate STOP.
 * - Any send failure cancels everything and makes one STOP attempt.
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
    private val listener: (ControllerEvent) -> Unit = {},
) {
    private var current: BedCommand? = null
    private var stopOwed = false // one-shot: its STOP is scheduled
    private var pressedAt = 0L
    private var framesSent = 0L
    private var generation = 0 // bumps on every reset, so a stale timer task does nothing
    private val timers = mutableListOf<Cancellable>()

    /** The action in progress (motor held or one-shot waiting for its STOP), else null. */
    val active: BedCommand? get() = current

    /** Something is in progress: a motor held or a one-shot waiting for its STOP. */
    val busy: Boolean get() = current != null || stopOwed

    /**
     * PARAR: STOP now; with [massageOff], also the absolute all-massage-off frame right after and
     * STOP 105 ms later (like a one-shot). Never sends the massage toggle.
     */
    fun stopAll(massageOff: Boolean) {
        if (!massageOff) return cancel()
        reset()
        if (!send(BedCommand.STOP)) return
        if (!sendFrame(Frames.bytes(Frames.ALL_MASSAGE_OFF), isStop = false)) return
        stopOwed = true
        later(timing.oneshotStopMs) { stopNow() }
    }

    fun press(cmd: BedCommand) {
        if (cmd.kind == Kind.STOP) return cancel()
        if (current != null || stopOwed) {
            reset()
            if (!send(BedCommand.STOP)) return
        }
        current = cmd
        listener(ControllerEvent.Started(cmd))
        if (cmd.kind == Kind.MOTOR) {
            pressedAt = scheduler.now()
            framesSent = 0
            later(timing.maxHoldMs) { capReached(cmd) }
            motorTick(cmd)
        } else if (send(cmd)) {
            stopOwed = true
            later(timing.oneshotStopMs) { stopNow() }
        }
    }

    fun release(cmd: BedCommand) {
        if (cmd != current || cmd.kind != Kind.MOTOR) return
        stopNow()
    }

    /** STOP right now, whatever is going on (also when idle: a preset may be travelling). */
    fun cancel() {
        reset()
        stopNow()
    }

    /** The connection dropped: nothing can be sent; the box stops motors on its own. */
    fun linkLost() {
        reset()
        listener(ControllerEvent.Stopped)
    }

    private fun motorTick(cmd: BedCommand) {
        if (!mayContinue()) return stopNow()
        if (!send(cmd)) return
        onMotorFrame(cmd)
        framesSent++
        val next = pressedAt + framesSent * timing.repeatMs
        if (next - pressedAt < timing.maxHoldMs) later(next - scheduler.now()) { motorTick(cmd) }
    }

    private fun capReached(cmd: BedCommand) {
        reset()
        if (send(BedCommand.STOP)) listener(ControllerEvent.CapReached(cmd))
    }

    private fun stopNow() {
        reset()
        if (send(BedCommand.STOP)) listener(ControllerEvent.Stopped)
    }

    private fun send(cmd: BedCommand): Boolean = sendFrame(cmd.frame, isStop = cmd == BedCommand.STOP)

    /** Sends one frame. On failure: drop everything, one STOP attempt (unless that was the STOP), report. */
    private fun sendFrame(frame: ByteArray, isStop: Boolean): Boolean {
        try {
            sink.send(frame)
            if (isStop) onStopSent()
            return true
        } catch (e: Exception) {
            reset()
            if (!isStop) runCatching { sink.send(BedCommand.STOP.frame) }
            listener(ControllerEvent.SendFailed(e))
            return false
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
        current = null
        stopOwed = false
    }
}
