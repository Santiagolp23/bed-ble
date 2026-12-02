package bed.core

/** Frames that are not buttons of the official app (so not in docs/okin-cb2442-codes.md). */
object Frames {
    /**
     * Absolute "all massage off" of the CB24 family (key 0x02000000). Source: ha-adjustable-bed
     * (Lucid L600 / Amada owners confirmed it). Not captured from our CB2442 yet: spec 002 A-8.
     */
    const val ALL_MASSAGE_OFF = "05020200000000"

    /** Status query the official app sends after massage keys; replies arrive on 6e400003. */
    const val STATUS_QUERY = "00b0"

    fun bytes(hex: String): ByteArray = ByteArray(hex.length / 2) { i -> hex.substring(2 * i, 2 * i + 2).toInt(16).toByte() }
}
