package bed.core

/** How a command is sent: MOTOR repeats while held, ONESHOT is one frame + STOP. */
enum class Kind { MOTOR, ONESHOT, STOP }

/**
 * Single source of truth for the CB2442 frames. [codeName] is the row name in
 * docs/okin-cb2442-codes.md; a test keeps this table equal to that file.
 */
enum class BedCommand(val codeName: String, val hex: String, val kind: Kind) {
    STOP("STOP", "05020000000000", Kind.STOP),
    HEAD_UP("HEAD up", "05020000000100", Kind.MOTOR),
    HEAD_DOWN("HEAD down", "05020000000200", Kind.MOTOR),
    FOOT_UP("FOOT up", "05020000000400", Kind.MOTOR),
    FOOT_DOWN("FOOT down", "05020000000800", Kind.MOTOR),
    BOTH_UP("HEAD+FOOT up", "05020000000500", Kind.MOTOR),
    BOTH_DOWN("HEAD+FOOT down", "05020000000a00", Kind.MOTOR),
    TILT_UP("HEADTILT up", "05020000001000", Kind.MOTOR),
    TILT_DOWN("HEADTILT down", "05020000002000", Kind.MOTOR),
    FLAT("FLAT", "05020800000000", Kind.ONESHOT),
    ZERO_G("ZERO-G", "05020000100000", Kind.ONESHOT),
    LOUNGE("LOUNGE", "05020000200000", Kind.ONESHOT),
    TV_PC("TV/PC", "05020000400000", Kind.ONESHOT),
    ANTI_SNORE("ANTI-SNORE", "05020000800000", Kind.ONESHOT),
    MEMORY("MEMORY (recall, app button)", "05020001000000", Kind.ONESHOT),
    LIGHT("LIGHT toggle", "05020002000000", Kind.ONESHOT),
    MASSAGE_TOGGLE("MASSAGE on/off", "05020000010000", Kind.ONESHOT),
    MASSAGE_TIMER("MASSAGE timer (cycles 10/20/30 min)", "05020000020000", Kind.ONESHOT),
    MASSAGE_HEAD_UP("MASSAGE head +", "05020000080000", Kind.ONESHOT),
    MASSAGE_HEAD_DOWN("MASSAGE head -", "05020080000000", Kind.ONESHOT),
    MASSAGE_FOOT_UP("MASSAGE foot +", "05020000040000", Kind.ONESHOT),
    MASSAGE_FOOT_DOWN("MASSAGE foot -", "05020100000000", Kind.ONESHOT),
    MASSAGE_MODE_NEXT("MASSAGE mode next", "05021000000000", Kind.ONESHOT),
    MASSAGE_MODE_PREV("MASSAGE mode prev", "05020400000000", Kind.ONESHOT),
    ;

    /** Moves the bed: a motor key or a preset. */
    val moves: Boolean get() = kind == Kind.MOTOR || this in PRESETS

    /** A massage key. */
    val massages: Boolean get() = name.startsWith("MASSAGE_")

    /** The 7 bytes to write. A fresh copy each time, so callers can't corrupt the table. */
    val frame: ByteArray
        get() = ByteArray(hex.length / 2) { i -> hex.substring(2 * i, 2 * i + 2).toInt(16).toByte() }

    companion object {
        private val PRESETS = setOf(FLAT, ZERO_G, LOUNGE, TV_PC, ANTI_SNORE, MEMORY)

        /** True if [frame] moves the bed: any motor bit, or a preset. */
        fun moves(frame: ByteArray): Boolean =
            (MotorBits.bits(frame) ?: 0) != 0 || PRESETS.any { it.frame.contentEquals(frame) }

        /** True if [frame] is a massage key (the all-massage-off frame is not). */
        fun massages(frame: ByteArray): Boolean = entries.any { it.massages && it.frame.contentEquals(frame) }
    }
}
