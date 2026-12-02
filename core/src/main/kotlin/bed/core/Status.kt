package bed.core

/** Massage state; null = not known. Intensities 0..3, timer 0/10/20/30 minutes. */
data class MassageStatus(
    val on: Boolean?,
    val timerMin: Int?,
    val head: Int?,
    val foot: Int?,
    val remainingSec: Int? = null,
    val mode: Int? = null,
) {
    fun summary(): String = TODO()

    companion object {
        val UNKNOWN = MassageStatus(null, null, null, null)
    }
}

/**
 * The single place that turns a status notification into state. Until the CB2442's reply format
 * is decoded from captures (spec 002 Q2), [VERIFIED] is false and [decode] claims nothing.
 */
object StatusDecoder {
    const val VERIFIED = false

    fun timerBucket(sec: Int): Int = TODO()
    fun minutesLeft(sec: Int): Int = TODO()

    fun decode(bytes: ByteArray): MassageStatus {
        if (!VERIFIED) return MassageStatus.UNKNOWN
        return MassageStatus.UNKNOWN
    }

    /**
     * A guess for the log only (spec 002 A-9): ha-adjustable-bed's legacy CB layout, which reads
     * timer/head/foot/wave from 10-, 16- or 23-byte replies. Null for other lengths.
     */
    fun candidate(bytes: ByteArray): String? {
        val d = bytes.map { it.toInt() and 0xff }
        val (timer, head, foot, wave) = when (d.size) {
            23 -> listOf(d[19], d[11] and 15, d[12], d[21])
            16 -> listOf(d[14] and 15, d[7] and 15, d[8] and 15, (d[14] and 0xf0) shr 4)
            10 -> listOf(d[8], 0, 0, 0)
            else -> return null
        }
        fun level(v: Int) = when (v) { 1, 2 -> 1; 3, 4 -> 2; 5, 6 -> 3; else -> 0 }
        val minutes = mapOf(1 to 10, 2 to 20, 3 to 30)[timer] ?: 0
        return "timer=$minutes head=${level(head)} foot=${level(foot)} wave=$wave"
    }
}

/** One logcat line per notification, for decoding the format from captures. */
object NotifyLog {
    fun line(rxHex: String, lastTx: String?, msSinceTx: Long?, candidate: String?): String {
        val after = if (lastTx == null) "none" else "$lastTx +${msSinceTx ?: 0}ms"
        val tail = if (candidate == null) "" else " candidate=${candidate.replace('\n', ' ').replace('\r', ' ')}"
        return "rx=$rxHex after=$after$tail"
    }
}
