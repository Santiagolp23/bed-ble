package bed.core

/**
 * What a massage key will do, shown at once so the screen reacts on touch; the bed's next reply confirms it.
 * Only what the capture proves is predicted: on/off and the timer cycle 10 -> 20 -> 30 -> off. Mode and
 * intensity are NOT guessed (the bed has 4 modes and levels 0/1/3; guesses showed "Modo 5"): they keep the
 * last value and the screen marks them pending until the bed answers (spec 006 AC-32).
 */
object MassagePredict {
    private const val TEN_MIN = 599
    private const val TWENTY_MIN = 1199
    private const val THIRTY_MIN = 1799

    fun after(status: MassageStatus, cmd: BedCommand): MassageStatus {
        val on = status.on ?: return status
        return when (cmd) {
            BedCommand.MASSAGE_TOGGLE -> if (on) allOff(status) else started(status)
            BedCommand.MASSAGE_TIMER -> if (!on) status else when (status.timerMin) {
                10 -> status.copy(remainingSec = TWENTY_MIN, timerMin = 20)
                20 -> status.copy(remainingSec = THIRTY_MIN, timerMin = 30)
                else -> allOff(status)
            }
            // From off, HEAD+/FOOT+ start massage at 10 min (capture); the level itself is not guessed.
            BedCommand.MASSAGE_HEAD_UP, BedCommand.MASSAGE_FOOT_UP -> if (on) status else started(status)
            else -> status
        }
    }

    fun allOff(status: MassageStatus): MassageStatus {
        if (status.on == null) return status
        return status.copy(on = false, remainingSec = 0, timerMin = 0, head = 0, foot = 0)
    }

    private fun started(status: MassageStatus) = status.copy(on = true, remainingSec = TEN_MIN, timerMin = 10)
}

/**
 * Which massage state the screen shows. After a key: the prediction, until a reply arrives after a query
 * sent after that key (replies to queries sent before the key show the old state and would flicker; they
 * arrive within ~130 ms, before the 150 ms post-key query), or the prediction is older than [pendingMaxMs].
 * Replies are not paired with queries by count: the bed sometimes answers twice and replies can be lost (B-3).
 * No reply for more than [staleMs]: source STALE. [onChange] fires once per change of status or source.
 * Single-threaded, like the rest of bed.core.
 */
class MassageState(
    private val clock: () -> Long,
    private val staleMs: Long = 5_000,
    private val pendingMaxMs: Long = 1_500,
    private val onChange: (MassageStatus, Source) -> Unit = { _, _ -> },
) {
    enum class Source { NONE, PREDICTED, BED, STALE }

    var status: MassageStatus = MassageStatus.UNKNOWN
        private set
    var source: Source = Source.NONE
        private set

    /** The key whose result the screen is waiting for (shown as pending), or null. */
    var pending: BedCommand? = null
        private set

    private val createdAt = clock()
    private var silenceFrom = Long.MIN_VALUE
    private var lastReplyAt: Long? = null
    private var keyAt: Long? = null // a prediction is waiting for its confirmation
    private var queriedAfterKey = false

    fun onKey(cmd: BedCommand) = predict(MassagePredict.after(status, cmd), cmd)

    fun onAllOff() = predict(MassagePredict.allOff(status), null)

    fun onQuerySent() {
        if (keyAt != null) queriedAfterKey = true
    }

    fun onReply(reply: MassageStatus) {
        val now = clock()
        lastReplyAt = now
        if (reply == MassageStatus.UNKNOWN) return
        val pendingSince = keyAt
        if (pendingSince != null && !queriedAfterKey && now - pendingSince <= pendingMaxMs) return
        keyAt = null
        queriedAfterKey = false
        show(reply, Source.BED, pendingKey = null)
    }

    /** Polling resumes after a pause the app chose (a motor hold): that silence is not the bed's fault. */
    fun restartSilence() {
        silenceFrom = clock()
    }

    /** Re-evaluate staleness; call it on every poll tick. */
    fun tick() {
        val since = maxOf(lastReplyAt ?: createdAt, silenceFrom)
        // Silence: show STALE and drop a pending "…" (its answer is not coming).
        if (clock() - since > staleMs && source != Source.STALE) show(status, Source.STALE, pendingKey = null)
    }

    private fun predict(next: MassageStatus, key: BedCommand?) {
        keyAt = clock()
        queriedAfterKey = false
        // From unknown there is nothing to predict; the key is still pending.
        show(next, if (next.on != null) Source.PREDICTED else source, pendingKey = key)
    }

    private fun show(next: MassageStatus, src: Source, pendingKey: BedCommand? = pending) {
        val changed = next != status || src != source || pendingKey != pending
        status = next
        source = src
        pending = pendingKey
        if (changed) onChange(next, src)
    }
}
