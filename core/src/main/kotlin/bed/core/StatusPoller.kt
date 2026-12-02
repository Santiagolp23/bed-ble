package bed.core

/**
 * Sends the status query every [periodMs] (ticks anchored at start()) and once [afterCmdMs]
 * after a massage command. Never while the controller is [busy]: a skipped query just waits for
 * the next periodic tick, so a query can never cut into a held motor. Single-threaded.
 */
class StatusPoller(
    private val scheduler: Scheduler,
    private val busy: () -> Boolean,
    private val sendQuery: () -> Unit,
    private val periodMs: Long = 2_000,
    private val afterCmdMs: Long = 150, // spec 004: confirm a massage key quickly
) {
    private var running = false
    private var startedAt = 0L
    private var ticks = 0L
    private var nextTick: Cancellable? = null
    private var afterCmd: Cancellable? = null

    fun start() {
        if (running) return
        running = true
        startedAt = scheduler.now()
        ticks = 0
        scheduleTick()
    }

    fun stop() {
        running = false
        nextTick?.cancel()
        afterCmd?.cancel()
        nextTick = null
        afterCmd = null
    }

    fun afterMassageCommand() {
        if (!running) return
        afterCmd?.cancel()
        afterCmd = scheduler.schedule(afterCmdMs) {
            afterCmd = null
            query()
        }
    }

    private fun scheduleTick() {
        ticks++
        val due = startedAt + ticks * periodMs
        nextTick = scheduler.schedule(due - scheduler.now()) {
            query()
            if (running) scheduleTick()
        }
    }

    private fun query() {
        if (running && !busy()) sendQuery()
    }
}
