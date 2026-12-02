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
    private val sendQuery: () -> Unit,
) {
    private var lastAt: Long? = null

    fun onStop(): Unit = TODO()

    fun onMotorFrame() {
        val now = scheduler.now()
        val last = lastAt
        if (last != null && now + offsetMs - last < periodMs) return
        lastAt = now + offsetMs
        scheduler.schedule(offsetMs) { if (holding()) sendQuery() }
    }
}
