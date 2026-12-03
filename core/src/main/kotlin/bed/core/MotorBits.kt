package bed.core

/**
 * Motor frames as bits (spec 013 AC-54/55): `05 02 00 00 00 <bits> 00`, byte 5 = head up 01 / down 02, foot up 04 /
 * down 08, tilt up 10 / down 20 [source: docs/okin-cb2442-codes.md]. Two held keys send the OR of their bits, except
 * that a motor asked to go both up and down gets no bit. STOP = no bits.
 */
object MotorBits {
    private enum class Motor(val up: Int, val down: Int) { HEAD(0x01, 0x02), FOOT(0x04, 0x08), TILT(0x10, 0x20) }

    const val MASK = 0x3f
    private const val BYTE = 5

    private val byBits: Map<Int, BedCommand> = BedCommand.entries
        .filter { it.kind == Kind.MOTOR }
        .associateBy { it.frame[BYTE].toInt() and 0xff }

    /** The frame for [keys] held together, or null when no motor bit is left (none held, or only opposites). */
    fun combine(keys: Collection<BedCommand>): ByteArray? {
        val asked = keys.filter { it.kind == Kind.MOTOR }.fold(0) { acc, k -> acc or (k.frame[BYTE].toInt() and 0xff) }
        var bits = 0
        for (m in Motor.entries) {
            val up = asked and m.up != 0
            val down = asked and m.down != 0
            if (up != down) bits = bits or (if (up) m.up else m.down)
        }
        return if (bits == 0) null else frame(bits)
    }

    fun frame(bits: Int): ByteArray = BedCommand.STOP.frame.also { it[BYTE] = bits.toByte() }

    /** The motor byte of a motor or STOP frame (only motor bits, every other byte as in STOP), else null. */
    fun bits(frame: ByteArray): Int? {
        val stop = BedCommand.STOP.frame
        if (frame.size != stop.size) return null
        for (i in frame.indices) if (i != BYTE && frame[i] != stop[i]) return null
        val b = frame[BYTE].toInt() and 0xff
        return if (b and MASK.inv() != 0) null else b
    }

    /** Table name if the frame is a row of the code table, else one part per motor joined by `+`; 0 = STOP. */
    fun name(bits: Int): String {
        if (bits == 0) return "STOP"
        byBits[bits]?.let { return it.name }
        return Motor.entries.mapNotNull { m ->
            val up = bits and m.up != 0
            val down = bits and m.down != 0
            when {
                up && down -> "${m.name}_UP_DOWN"
                up -> "${m.name}_UP"
                down -> "${m.name}_DOWN"
                else -> null
            }
        }.joinToString("+")
    }
}
