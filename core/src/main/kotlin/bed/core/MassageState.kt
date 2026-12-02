package bed.core

/**
 * What a massage key will most likely do, shown at once so the screen reacts on touch; the bed's
 * next reply confirms or corrects it. Rules from the capture (docs/captures/status-format.md).
 * Intensity steps of one are a guess (spec 004 A-15): the bed once went 1 -> 3.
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
            BedCommand.MASSAGE_HEAD_UP -> (if (on) status else started(status)).copy(head = (status.head ?: 0) + 1)
            BedCommand.MASSAGE_FOOT_UP -> (if (on) status else started(status)).copy(foot = (status.foot ?: 0) + 1)
            BedCommand.MASSAGE_HEAD_DOWN -> status.copy(head = ((status.head ?: 0) - 1).coerceAtLeast(0))
            BedCommand.MASSAGE_FOOT_DOWN -> status.copy(foot = ((status.foot ?: 0) - 1).coerceAtLeast(0))
            // The mode range is unknown (the bed went 3 -> 4): step by one, never below 1 (spec 005 A-17).
            BedCommand.MASSAGE_MODE_NEXT -> status.copy(mode = (status.mode ?: 1) + 1)
            BedCommand.MASSAGE_MODE_PREV -> status.copy(mode = ((status.mode ?: 1) - 1).coerceAtLeast(1))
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
    val pending: BedCommand? get() = TODO()

    private val createdAt = clock()
    private var lastReplyAt: Long? = null
    private var keyAt: Long? = null // a prediction is waiting for its confirmation
    private var queriedAfterKey = false

    fun onKey(cmd: BedCommand) = predict(MassagePredict.after(status, cmd))

    fun onAllOff() = predict(MassagePredict.allOff(status))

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
        show(reply, Source.BED)
    }

    /** Re-evaluate staleness; call it on every poll tick. */
    fun tick() {
        val since = lastReplyAt ?: createdAt
        if (clock() - since > staleMs && source != Source.STALE) show(status, Source.STALE)
    }

    private fun predict(next: MassageStatus) {
        keyAt = clock()
        queriedAfterKey = false
        if (next.on != null) show(next, Source.PREDICTED) // from unknown there is nothing to predict
    }

    private fun show(next: MassageStatus, src: Source) {
        val changed = next != status || src != source
        status = next
        source = src
        if (changed) onChange(next, src)
    }
}
