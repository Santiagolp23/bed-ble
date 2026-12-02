package bed.core

data class MassageStatus(val on: Boolean?, val timerMin: Int?, val head: Int?, val foot: Int?) {
    companion object {
        val UNKNOWN = MassageStatus(null, null, null, null)
    }
}

object StatusDecoder {
    const val VERIFIED = false
    fun decode(bytes: ByteArray): MassageStatus = TODO()
    fun candidate(bytes: ByteArray): String? = TODO()
}

object NotifyLog {
    fun line(rxHex: String, lastTx: String?, msSinceTx: Long?, candidate: String?): String = TODO()
}
