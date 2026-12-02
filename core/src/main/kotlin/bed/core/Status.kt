package bed.core

/**
 * Massage state as the bed reports it; null = not known.
 * [timerMin] is the 10/20/30 light (0 = off) derived from [remainingSec]; [mode] as reported (seen 1..4).
 */
data class MassageStatus(
    val on: Boolean?,
    val timerMin: Int?,
    val head: Int?,
    val foot: Int?,
    val remainingSec: Int? = null,
    val mode: Int? = null,
) {
    /** For logs: `on=1 left=599 timer=10 mode=1 head=0 foot=1`, unknown fields as `?`. */
    fun summary(): String =
        "on=${flag(on)} left=${q(remainingSec)} timer=${q(timerMin)} mode=${q(mode)} head=${q(head)} foot=${q(foot)}"

    /** What the screen renders (minutes, not seconds): the BedUi log line and the device test compare this. */
    fun uiSummary(): String {
        val min = remainingSec?.let(StatusDecoder::minutesLeft)
        return "on=${flag(on)} min=${q(min)} timer=${q(timerMin)} mode=${q(mode)} head=${q(head)} foot=${q(foot)}"
    }

    companion object {
        val UNKNOWN = MassageStatus(null, null, null, null)

        private fun q(v: Int?) = v?.toString() ?: "?"
        private fun flag(v: Boolean?) = when (v) { true -> "1"; false -> "0"; null -> "?" }
    }
}

/** Head and foot position as the bed reports them (raw units; the maximum is not known yet). */
data class BedPositions(val head: Int, val foot: Int)

/**
 * The single place that turns a status notification into state. Format decoded by the hub from a real
 * capture (docs/captures/status-format.md): 17 bytes, header a5 0b 0e 00; bytes 4-5 seconds left
 * (big-endian, 0 = massage off); byte 6 mode; byte 7 head level; byte 8 foot level.
 */
object StatusDecoder {
    const val VERIFIED = true
    private val HEADER = byteArrayOf(0xa5.toByte(), 0x0b, 0x0e, 0x00)

    /** The 10/20/30 light for the seconds left: 0 = off. */
    fun timerBucket(sec: Int): Int = when {
        sec <= 0 -> 0
        sec <= 600 -> 10
        sec <= 1200 -> 20
        else -> 30
    }

    /** Minutes left, rounded up (599 s -> 10). */
    fun minutesLeft(sec: Int): Int = (sec.coerceAtLeast(0) + 59) / 60

    /** Head = bytes 9-10, foot = bytes 11-12, big-endian (hub capture 2026-12-01, docs/captures/status-format.md). */
    fun positions(bytes: ByteArray): BedPositions? {
        if (bytes.size != 17 || !bytes.copyOfRange(0, 4).contentEquals(HEADER)) return null
        val u = { i: Int -> bytes[i].toInt() and 0xff }
        return BedPositions(head = u(9) shl 8 or u(10), foot = u(11) shl 8 or u(12))
    }

    fun decode(bytes: ByteArray): MassageStatus {
        if (bytes.size != 17 || !bytes.copyOfRange(0, 4).contentEquals(HEADER)) return MassageStatus.UNKNOWN
        val u = { i: Int -> bytes[i].toInt() and 0xff }
        val left = u(4) shl 8 or u(5)
        return MassageStatus(
            on = left > 0,
            timerMin = timerBucket(left),
            head = u(7),
            foot = u(8),
            remainingSec = left,
            mode = u(6),
        )
    }
}

/** One logcat line per notification (tag BedNotify): raw bytes, the key before it, and the decoded state. */
object NotifyLog {
    fun line(rxHex: String, lastTx: String?, msSinceTx: Long?, decoded: String?): String {
        val after = if (lastTx == null) "none" else "$lastTx +${msSinceTx ?: 0}ms"
        val tail = if (decoded == null) "" else " decoded=${decoded.replace('\n', ' ').replace('\r', ' ')}"
        return "rx=$rxHex after=$after$tail"
    }
}
