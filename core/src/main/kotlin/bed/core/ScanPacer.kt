package bed.core

/**
 * Paces BLE scans. Android silently returns nothing after ~5 scan starts in 30 s, so starts are
 * kept [minGapMs] apart; a too-early request is deferred. The find timeout is counted from the
 * scan's real start (review B-1: counting from the request cut deferred scans short).
 * One request at a time: [begin] replaces any pending start/timeout. Single-threaded, like [BedController].
 */
class ScanPacer(private val scheduler: Scheduler, private val minGapMs: Long = 6_500) {
    private var lastStart: Long? = null
    private var pendingStart: Cancellable? = null
    private var pendingTimeout: Cancellable? = null

    fun begin(timeoutMs: Long?, start: () -> Unit, onTimeout: () -> Unit = {}) {
        cancel()
        val wait = lastStart?.let { it + minGapMs - scheduler.now() } ?: 0
        val go = {
            pendingStart = null
            lastStart = scheduler.now()
            start()
            if (timeoutMs != null) {
                pendingTimeout = scheduler.schedule(timeoutMs) {
                    pendingTimeout = null
                    onTimeout()
                }
            }
        }
        if (wait <= 0) go() else pendingStart = scheduler.schedule(wait, go)
    }

    /** The device turned up: no timeout. */
    fun found() {
        pendingTimeout?.cancel()
        pendingTimeout = null
    }

    /** Drop a deferred start and the timeout (app to background, user action). */
    fun cancel() {
        pendingStart?.cancel()
        pendingStart = null
        found()
    }
}
