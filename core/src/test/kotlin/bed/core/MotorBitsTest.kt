package bed.core

import bed.core.BedCommand.FLAT
import bed.core.BedCommand.FOOT_DOWN
import bed.core.BedCommand.HEAD_UP
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Spec 013 AC-54 / AC-55 / AC-60: [MotorBits], the combined motor frame of two held keys. */
class MotorBitsTest {
    private fun parts(name: String) = name.split("+").toSet()

    @Test
    fun `AC-54 the test model agrees with the spec table`() {
        // All 28 pairs of the 8 motor keys (FOOT_UP+BOTH_UP added to the spec table after the test-writer flagged it).
        assertEquals(28, PAIR_TABLE.size, "rows copied from the spec table")
        for ((a, b, byte) in PAIR_TABLE) assertEquals(byte, modelBits(listOf(a, b)), "$a+$b")
    }

    @Test
    fun `AC-54 every pair of the table combines to its byte, in either order`() {
        for ((a, b, byte) in MOVING_PAIRS) {
            assertEquals(motorHex(byte), MotorBits.combine(listOf(a, b))?.toHex(), "$a+$b")
            assertEquals(motorHex(byte), MotorBits.combine(listOf(b, a))?.toHex(), "$b+$a")
        }
    }

    @Test
    fun `AC-55 opposite pairs of one motor leave no bit`() {
        assertEquals(4, CANCEL_PAIRS.size)
        for ((a, b) in CANCEL_PAIRS) {
            assertNull(MotorBits.combine(listOf(a, b)), "$a+$b")
            assertNull(MotorBits.combine(listOf(b, a)), "$b+$a")
        }
    }

    @Test
    fun `AC-54 a single key's frame is its table row`() {
        for (cmd in MOTORS) assertEquals(cmd.hex.lowercase(), MotorBits.combine(listOf(cmd))?.toHex(), cmd.name)
        for (cmd in MOTORS) assertEquals(cmd.hex.lowercase(), MotorBits.combine(setOf(cmd))?.toHex(), "${cmd.name} as a set")
    }

    @Test
    fun `AC-54 nothing held or only non-motor keys gives null, non-motor keys are ignored`() {
        assertNull(MotorBits.combine(emptyList()))
        assertNull(MotorBits.combine(listOf(FLAT)))
        assertNull(MotorBits.combine(listOf(BedCommand.STOP)))
        assertEquals(HEAD_UP.hex.lowercase(), MotorBits.combine(listOf(HEAD_UP, FLAT))?.toHex())
        assertEquals(motorHex(0x09), MotorBits.combine(listOf(BedCommand.LIGHT, HEAD_UP, FOOT_DOWN))?.toHex())
    }

    @Test
    fun `AC-54 bits reads the motor byte of motor and STOP frames, null for anything else`() {
        assertEquals(0, MotorBits.bits(BedCommand.STOP.frame))
        for (cmd in MOTORS) assertEquals(cmd.hex.substring(10, 12).toInt(16), MotorBits.bits(cmd.frame), cmd.name)
        for ((a, b, byte) in MOVING_PAIRS) assertEquals(byte, MotorBits.bits(hexToBytes(motorHex(byte))), "$a+$b")
        assertNull(MotorBits.bits(FLAT.frame))
        assertNull(MotorBits.bits(BedCommand.MASSAGE_TOGGLE.frame))
        assertNull(MotorBits.bits(Frames.bytes(Frames.STATUS_QUERY)))
        assertNull(MotorBits.bits(Frames.bytes(Frames.ALL_MASSAGE_OFF)))
        assertNull(MotorBits.bits(ByteArray(0)))
    }

    @Test
    fun `AC-60 name keeps table names and joins the parts of other frames`() {
        assertEquals("STOP", MotorBits.name(0))
        for (cmd in MOTORS) assertEquals(cmd.name, MotorBits.name(cmd.hex.substring(10, 12).toInt(16)), cmd.name)
        assertEquals("BOTH_UP", MotorBits.name(0x05))
        assertEquals("BOTH_DOWN", MotorBits.name(0x0a))
        assertEquals("HEAD_UP+FOOT_DOWN", MotorBits.name(0x09), "the spec example, literally")
        assertEquals(setOf("HEAD_DOWN", "FOOT_UP"), parts(MotorBits.name(0x06)))
        assertEquals(setOf("HEAD_UP", "TILT_UP"), parts(MotorBits.name(0x11)))
        assertEquals(setOf("HEAD_DOWN", "TILT_DOWN"), parts(MotorBits.name(0x22)))
        assertEquals(setOf("FOOT_DOWN", "TILT_UP"), parts(MotorBits.name(0x18)))
    }
}
