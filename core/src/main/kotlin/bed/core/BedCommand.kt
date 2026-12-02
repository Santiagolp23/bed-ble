package bed.core

/** How a command is sent: MOTOR repeats while held, ONESHOT is one frame + STOP. */
enum class Kind { MOTOR, ONESHOT, STOP }

/**
 * Single source of truth for the CB2442 frames. [codeName] is the row name in
 * docs/okin-cb2442-codes.md; a test keeps this table equal to that file.
 */
enum class BedCommand(val codeName: String, val hex: String, val kind: Kind) {
    STOP("STOP", "", Kind.STOP),
    HEAD_UP("HEAD up", "", Kind.MOTOR),
    HEAD_DOWN("HEAD down", "", Kind.MOTOR),
    FOOT_UP("FOOT up", "", Kind.MOTOR),
    FOOT_DOWN("FOOT down", "", Kind.MOTOR),
    BOTH_UP("HEAD+FOOT up", "", Kind.MOTOR),
    BOTH_DOWN("HEAD+FOOT down", "", Kind.MOTOR),
    TILT_UP("HEADTILT up", "", Kind.MOTOR),
    TILT_DOWN("HEADTILT down", "", Kind.MOTOR),
    FLAT("FLAT", "", Kind.ONESHOT),
    ZERO_G("ZERO-G", "", Kind.ONESHOT),
    LOUNGE("LOUNGE", "", Kind.ONESHOT),
    TV_PC("TV/PC", "", Kind.ONESHOT),
    ANTI_SNORE("ANTI-SNORE", "", Kind.ONESHOT),
    MEMORY("MEMORY (recall, app button)", "", Kind.ONESHOT),
    LIGHT("LIGHT toggle", "", Kind.ONESHOT),
    MASSAGE_TOGGLE("MASSAGE on/off", "", Kind.ONESHOT),
    MASSAGE_TIMER("MASSAGE timer (cycles 10/20/30 min)", "", Kind.ONESHOT),
    MASSAGE_HEAD_UP("MASSAGE head +", "", Kind.ONESHOT),
    MASSAGE_HEAD_DOWN("MASSAGE head -", "", Kind.ONESHOT),
    MASSAGE_FOOT_UP("MASSAGE foot +", "", Kind.ONESHOT),
    MASSAGE_FOOT_DOWN("MASSAGE foot -", "", Kind.ONESHOT),
    MASSAGE_MODE_NEXT("MASSAGE mode next", "", Kind.ONESHOT),
    MASSAGE_MODE_PREV("MASSAGE mode prev", "", Kind.ONESHOT),
    ;

    val frame: ByteArray get() = TODO()
}
