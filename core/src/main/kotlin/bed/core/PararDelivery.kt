package bed.core

/** What [PararDelivery] needs to know and tell (spec 019). Everything but [clock] runs on the BLE thread. */
class PararHooks(
    val ready: () -> Boolean = { true },
    /** The clock of the 10 s: monotonic and counting phone sleep, which the scheduler's may not. */
    val clock: (() -> Long)? = null,
    /** The all-massage-off frame was accepted. */
    val onAllOff: () -> Unit = {},
    /** True: the screen must say that PARAR did not arrive. False: it did. */
    val onNotArrived: (Boolean) -> Unit = {},
    /** PARAR stopped being pending after a wait: the keys touched during it must do nothing. */
    val onLate: () -> Unit = {},
    /** A STOP that is not PARAR could not be sent in its 10 s: the screen must say so (spec 024). */
    val onStopNotSent: (Boolean) -> Unit = {},
)

/**
 * Makes PARAR arrive (spec 019, hazards H-5, H-6, H-9): STOP, all-massage-off and STOP [Timing.oneshotStopMs] later,
 * each retried until accepted, also across a lost connection, for [Timing.pararKeepMs] since the touch. Then it
 * expires: never sent, and the screen says so. It can only ever send those frames.
 * A round of tries is one [sink] call (about 90 ms at most), so a lost link or a new touch gets in between.
 * Spec 024 (H-12): a refused STOP that is not PARAR ([insist]) goes through here too, as a lone STOP with its own message.
 */
class PararDelivery(
    private val sink: FrameSink,
    private val scheduler: Scheduler,
    private val timing: Timing,
    private val hooks: PararHooks,
    private val onStopSent: () -> Unit,
) {
    private val clock: () -> Long = hooks.clock ?: scheduler::now
    private var frames = emptyList<ByteArray>()
    private var next = 0 // the first frame not accepted yet
    private var deadline = 0L
    private var waited = false // refused or with no link since the touch
    private var timer: Cancellable? = null

    /** Touched, and neither arrived nor expired. */
    var pending = false
        private set

    /** What is pending is PARAR (else a lone STOP after the end of a hold, spec 024). */
    var isParar = false
        private set

    /** One of its frames is being written right now. */
    var sending = false
        private set

    val expired: Boolean get() = clock() >= deadline

    fun now(): Long = clock()

    fun start(massageOff: Boolean, touchedAt: Long) {
        deadline = maxOf(touchedAt + timing.pararKeepMs, if (pending) deadline else Long.MIN_VALUE)
        frames = if (massageOff) listOf(STOP, ALL_OFF, STOP) else listOf(STOP)
        next = 0
        pending = true
        isParar = true
        attempt()
    }

    /**
     * A STOP that is not PARAR was refused (spec 024): it goes on trying until [Timing.pararKeepMs] after [firstTry]. Something
     * already pending (PARAR, or an earlier STOP) keeps its frames and its 10 s: that one stops the bed too.
     */
    fun insist(firstTry: Long) {
        if (pending) return attempt()
        deadline = firstTry + timing.pararKeepMs
        frames = listOf(STOP)
        next = 0
        pending = true
        isParar = false
        waited = true
        if (!hooks.ready()) return linkLost()
        again(timing.pararRetryMs)
    }

    /** Sends what is missing, if it may. Also the answer to any stop touched meanwhile: PARAR is already on its way. */
    fun attempt() {
        timer?.cancel()
        if (!pending) return
        if (expired) return end(arrived = false)
        if (!hooks.ready()) return linkLost()
        while (next < frames.size) {
            if (!trySend(frames[next])) {
                waited = true
                return if (expired) end(arrived = false) else again(timing.pararRetryMs)
            }
            next++
            if (next == TAIL) {
                late()
                return again(minOf(timing.oneshotStopMs, deadline - 1 - clock())) // the closing STOP, before it expires
            }
        }
        end(arrived = true)
    }

    /** The link is gone: what was accepted may be lost too, so it all goes again on reconnecting ([attempt]). */
    fun linkLost() {
        if (!pending) return
        timer?.cancel()
        next = 0
        waited = true
        if (isParar) hooks.onNotArrived(true) // a lone STOP says nothing before its 10 s (spec 024 AC-130)
        again(deadline - clock())
    }

    /** A key wants to go out: true if it may. With only the closing STOP missing, that goes out now, ahead of the key. */
    fun finish(): Boolean {
        if (pending && next == TAIL) attempt()
        return !pending
    }

    private fun again(delayMs: Long) {
        timer = scheduler.schedule(delayMs) { attempt() }
    }

    private fun trySend(frame: ByteArray): Boolean {
        sending = true
        try {
            sink.send(frame)
        } catch (_: Exception) { // refused, or expired half-way through its tries
            return false
        } finally {
            sending = false
        }
        if (frame === ALL_OFF) hooks.onAllOff() else onStopSent()
        return true
    }

    private fun end(arrived: Boolean) {
        timer?.cancel()
        pending = false
        late()
        if (isParar) hooks.onNotArrived(!arrived)
        if (!arrived && !isParar) hooks.onStopNotSent(true) // hidden by the next STOP or key accepted (BedRemote)
    }

    private fun late() {
        if (waited) hooks.onLate()
        waited = false
    }

    private companion object {
        val STOP = BedCommand.STOP.frame
        val ALL_OFF = Frames.bytes(Frames.ALL_MASSAGE_OFF)
        const val TAIL = 2 // the closing STOP
    }
}
