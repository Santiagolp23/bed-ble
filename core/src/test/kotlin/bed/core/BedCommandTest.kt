package bed.core

import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BedCommandTest {
    private val table = CodesFile.parse()

    @Test
    fun `AC-1 codes file parser sees every row of the table`() {
        // Sanity check of the test's own parser (24 buttons once "a / b" rows are split), then the real check.
        assertEquals(24, table.size, "parsed rows: $table")
        assertEquals(table.size, BedCommand.entries.size)
        assertEquals(table.map { it.first }.toSet(), BedCommand.entries.map { it.codeName }.toSet())
        BedCommand.entries.forEach { assertTrue(it.hex.isNotEmpty(), "${it.name} has no hex") }
    }

    @Test
    fun `AC-1 codeName and hex pairs equal the codes file table`() {
        val fromFile = table.map { (name, hex) -> name to hex.lowercase() }.toSet()
        val fromEnum = BedCommand.entries.map { it.codeName to it.hex.lowercase() }.toSet()
        assertEquals(fromFile, fromEnum)
    }

    @Test
    fun `AC-1 every hex is 14 hex chars`() {
        BedCommand.entries.forEach {
            assertTrue(it.hex.matches(Regex("[0-9a-fA-F]{14}")), "${it.name} hex '${it.hex}' is not 7 bytes")
        }
    }

    @Test
    fun `AC-1 frame is the decoded hex bytes`() {
        BedCommand.entries.forEach {
            val frame = it.frame
            assertEquals(7, frame.size, "${it.name} frame size")
            assertContentEquals(hexToBytes(it.hex), frame, "${it.name} frame")
        }
        assertContentEquals(hexToBytes("05020000000000"), BedCommand.STOP.frame)
        assertContentEquals(hexToBytes("05020000000100"), BedCommand.HEAD_UP.frame)
    }

    @Test
    fun `AC-1 motor buttons are MOTOR and STOP is STOP and the rest ONESHOT`() {
        assertEquals("05020000000000", BedCommand.STOP.hex.lowercase())
        BedCommand.entries.forEach {
            val expected = when (it) {
                BedCommand.STOP -> Kind.STOP
                in MOTORS -> Kind.MOTOR
                else -> Kind.ONESHOT
            }
            assertEquals(expected, it.kind, it.name)
        }
    }
}
