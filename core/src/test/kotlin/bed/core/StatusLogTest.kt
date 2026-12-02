package bed.core

import org.junit.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** AC-13 (BedNotify log line) and AC-14 (decoder claims nothing until verified). */
class StatusLogTest {
    @Test
    fun `AC-13 log line names the rx bytes, the last command and the delay`() {
        assertEquals("rx=0a0b0c after=STATUS_QUERY +42ms", NotifyLog.line("0a0b0c", "STATUS_QUERY", 42, null))
        assertEquals("rx=ff after=STOP +105ms", NotifyLog.line("ff", "STOP", 105, null))
    }

    @Test
    fun `AC-13 a candidate decode is appended`() {
        assertEquals(
            "rx=0a0b0c after=MASSAGE_TOGGLE +300ms candidate=on timer=10",
            NotifyLog.line("0a0b0c", "MASSAGE_TOGGLE", 300, "on timer=10"),
        )
    }

    @Test
    fun `AC-13 after=none when nothing was sent yet`() {
        val line = NotifyLog.line("0a0b", null, null, null)
        assertTrue(line.startsWith("rx=0a0b after=none"), line)
        assertFalse("null" in line, line)
        assertFalse("candidate=" in line, line)
    }

    @Test
    fun `AC-13 it is always a single line`() {
        val lines = listOf(
            NotifyLog.line("0a0b", null, null, "x"),
            NotifyLog.line("0a0b", "STOP", 0, "head=1 foot=2"),
            NotifyLog.line("", "STOP", 12, null),
        )
        for (l in lines) assertFalse('\n' in l || '\r' in l, l)
    }

    @Test
    fun `AC-14 decode returns UNKNOWN for every input while unverified`() {
        if (StatusDecoder.VERIFIED) return
        val rnd = Random(2)
        val inputs = mutableListOf(ByteArray(0), ByteArray(10), ByteArray(16), ByteArray(23), ByteArray(23) { -1 })
        repeat(500) { inputs += rnd.nextBytes(rnd.nextInt(0, 40)) }
        for (b in inputs) assertEquals(MassageStatus.UNKNOWN, StatusDecoder.decode(b), b.toHex())
    }

    @Test
    fun `AC-14 UNKNOWN has every field null`() {
        assertEquals(MassageStatus(null, null, null, null), MassageStatus.UNKNOWN)
    }
}
