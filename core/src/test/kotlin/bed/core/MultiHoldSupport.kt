package bed.core

import bed.core.BedCommand.BOTH_DOWN
import bed.core.BedCommand.BOTH_UP
import bed.core.BedCommand.FOOT_DOWN
import bed.core.BedCommand.FOOT_UP
import bed.core.BedCommand.HEAD_DOWN
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.TILT_DOWN
import bed.core.BedCommand.TILT_UP

/** Spec 013: the frame `05 02 00 00 00 <byte> 00`, as lowercase hex. */
fun motorHex(bits: Int): String = "0502000000%02x00".format(bits)

/** Spec 013 AC-54 table, copied as written (27 pairs; FOOT_UP+BOTH_UP is missing there): byte, null = "–" (AC-55). */
val PAIR_TABLE: List<Triple<BedCommand, BedCommand, Int?>> = listOf(
    Triple(HEAD_UP, HEAD_DOWN, null),
    Triple(HEAD_UP, FOOT_UP, 0x05),
    Triple(HEAD_UP, FOOT_DOWN, 0x09),
    Triple(HEAD_UP, BOTH_UP, 0x05),
    Triple(HEAD_UP, BOTH_DOWN, 0x08),
    Triple(HEAD_UP, TILT_UP, 0x11),
    Triple(HEAD_UP, TILT_DOWN, 0x21),
    Triple(HEAD_DOWN, FOOT_UP, 0x06),
    Triple(HEAD_DOWN, FOOT_DOWN, 0x0a),
    Triple(HEAD_DOWN, BOTH_UP, 0x04),
    Triple(HEAD_DOWN, BOTH_DOWN, 0x0a),
    Triple(HEAD_DOWN, TILT_UP, 0x12),
    Triple(HEAD_DOWN, TILT_DOWN, 0x22),
    Triple(FOOT_UP, FOOT_DOWN, null),
    Triple(FOOT_UP, BOTH_UP, 0x05),
    Triple(FOOT_UP, BOTH_DOWN, 0x02),
    Triple(FOOT_UP, TILT_UP, 0x14),
    Triple(FOOT_UP, TILT_DOWN, 0x24),
    Triple(FOOT_DOWN, BOTH_UP, 0x01),
    Triple(FOOT_DOWN, BOTH_DOWN, 0x0a),
    Triple(FOOT_DOWN, TILT_UP, 0x18),
    Triple(FOOT_DOWN, TILT_DOWN, 0x28),
    Triple(BOTH_UP, BOTH_DOWN, null),
    Triple(BOTH_UP, TILT_UP, 0x15),
    Triple(BOTH_UP, TILT_DOWN, 0x25),
    Triple(BOTH_DOWN, TILT_UP, 0x1a),
    Triple(BOTH_DOWN, TILT_DOWN, 0x2a),
    Triple(TILT_UP, TILT_DOWN, null),
)

/** Pairs that leave at least one motor bit. */
val MOVING_PAIRS = PAIR_TABLE.filter { it.third != null }.map { Triple(it.first, it.second, it.third!!) }

/** Pairs where every asked motor cancels (AC-55). */
val CANCEL_PAIRS = PAIR_TABLE.filter { it.third == null }.map { it.first to it.second }

/**
 * Trivially-correct model of the combined motor byte (AC-54 / AC-55), written from the spec, not from the code:
 * per motor, up and down asked together cancel; BOTH counts as head + foot. Null = no bit left.
 */
fun modelBits(keys: Collection<BedCommand>): Int? {
    fun asks(vararg k: BedCommand) = keys.any { it in k }
    val head = motorBits(asks(HEAD_UP, BOTH_UP), asks(HEAD_DOWN, BOTH_DOWN), 0x01, 0x02)
    val foot = motorBits(asks(FOOT_UP, BOTH_UP), asks(FOOT_DOWN, BOTH_DOWN), 0x04, 0x08)
    val tilt = motorBits(asks(TILT_UP), asks(TILT_DOWN), 0x10, 0x20)
    val bits = head or foot or tilt
    return if (bits == 0) null else bits
}

private fun motorBits(up: Boolean, down: Boolean, upBit: Int, downBit: Int): Int = when {
    up && down -> 0
    up -> upBit
    down -> downBit
    else -> 0
}

/** The motor byte of a sent frame if it is `05 02 00 00 00 xx 00`, else null. */
fun sentBits(hex: String): Int? =
    if (hex.length == 14 && hex.startsWith("0502000000") && hex.endsWith("00")) hex.substring(10, 12).toInt(16) else null

/** True if [hex] is a frame that drives a motor (motor byte not 0). */
fun isMotorFrame(hex: String): Boolean = (sentBits(hex) ?: 0) != 0
