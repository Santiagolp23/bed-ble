package bed.core

/**
 * Status queries during a motor hold (spec 009), so the head/foot position keeps updating while the user holds a
 * key. The regular poller skips queries while busy; this sends at most one per [periodMs], [offsetMs] after a motor
 * frame, i.e. half-way between two frames, so the 300 ms frame cadence is untouched (HoldQueriesTest).
 * Whether the real box minds a query between motor frames is spec 009 A-25 (checked on the real bed by the hub).
 */
class HoldQueries(
    private val scheduler: Scheduler,
    private val holding: () -> Boolean,
    private val periodMs: Long = 1_000,
    private val offsetMs: Long = 150,
    private val afterStopMs: Long = 200,
    private val sendQuery: () -> Unit,
) {
    private var lastAt: Long? = null

    private var stopQueryPending = false

    /**
     * After any STOP (release, slide-off, PARAR, cap): one query [afterStopMs] later so the final position shows
     * at once instead of at the next periodic poll (hub v0.1.52: 0.5-1.6 s late, 49 -> 52). Several STOPs close
     * together give one query.
     */
    fun onStop() {
        if (stopQueryPending) return
        stopQueryPending = true
        scheduler.schedule(afterStopMs) {
            stopQueryPending = false
            sendQuery()
        }
    }

    fun onMotorFrame() {
        val now = scheduler.now()
        val last = lastAt
        if (last != null && now + offsetMs - last < periodMs) return
        lastAt = now + offsetMs
        scheduler.schedule(offsetMs) { if (holding()) sendQuery() }
    }
}
