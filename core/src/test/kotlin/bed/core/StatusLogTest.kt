package bed.core

import org.junit.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * AC-13 (BedNotify log line), AC-14 (decoder claims nothing for replies it does not know) and
 * AC-26 (the line carries the decoded state). Spec 004 made the decoder VERIFIED and renamed the
 * log's "candidate=" tail to "decoded=".
 */
class StatusLogTest {
    @Test
    fun `AC-13 log line names the rx bytes, the last command and the delay`() {
        assertEquals("rx=0a0b0c after=STATUS_QUERY +42ms", NotifyLog.line("0a0b0c", "STATUS_QUERY", 42, null))
        assertEquals("rx=ff after=STOP +105ms", NotifyLog.line("ff", "STOP", 105, null))
    }

    @Test
    fun `AC-13 a decoded summary is appended`() {
        assertEquals(
            "rx=0a0b0c after=MASSAGE_TOGGLE +300ms decoded=on timer=10",
            NotifyLog.line("0a0b0c", "MASSAGE_TOGGLE", 300, "on timer=10"),
        )
    }

    @Test
    fun `AC-13 after=none when nothing was sent yet`() {
        val line = NotifyLog.line("0a0b", null, null, null)
        assertTrue(line.startsWith("rx=0a0b after=none"), line)
        assertFalse("null" in line, line)
        assertFalse("decoded=" in line, line)
        assertFalse("candidate=" in line, line)
    }

    @Test
    fun `AC-13 it is always a single line`() {
        val lines = listOf(
            NotifyLog.line("0a0b", null, null, "x"),
            NotifyLog.line("0a0b", "STOP", 0, "head=1 foot=2"),
            NotifyLog.line("0a0b", "STOP", 0, "head=1\nfoot=2\r"),
            NotifyLog.line("", "STOP", 12, null),
        )
        for (l in lines) assertFalse('\n' in l || '\r' in l, l)
    }

    @Test
    fun `AC-14 the decoder is verified and returns UNKNOWN for anything but a 17-byte a50b0e00 reply`() {
        assertTrue(StatusDecoder.VERIFIED, "spec 004: the reply format is decoded from the capture")
        val rnd = Random(2)
        val inputs = mutableListOf(ByteArray(0), ByteArray(10), ByteArray(16), ByteArray(17), ByteArray(23), ByteArray(23) { -1 })
        repeat(500) { inputs += rnd.nextBytes(rnd.nextInt(0, 40)) }
        val header = hexToBytes("a50b0e00").toList()
        val foreign = inputs.filterNot { it.size == 17 && it.take(4) == header }
        for (b in foreign) assertEquals(MassageStatus.UNKNOWN, StatusDecoder.decode(b), b.toHex())
    }

    @Test
    fun `AC-14 UNKNOWN has every field null`() {
        assertEquals(MassageStatus(null, null, null, null), MassageStatus.UNKNOWN)
        assertEquals(null, MassageStatus.UNKNOWN.remainingSec)
        assertEquals(null, MassageStatus.UNKNOWN.mode)
    }

    @Test
    fun `AC-26 summary lists on, left, timer, mode, head and foot`() {
        assertEquals(
            "on=1 left=599 timer=10 mode=1 head=0 foot=1",
            MassageStatus(on = true, timerMin = 10, head = 0, foot = 1, remainingSec = 599, mode = 1).summary(),
        )
        assertEquals(
            "on=0 left=0 timer=0 mode=3 head=0 foot=0",
            MassageStatus(on = false, timerMin = 0, head = 0, foot = 0, remainingSec = 0, mode = 3).summary(),
        )
    }

    @Test
    fun `AC-26 unknown fields show as a question mark`() {
        assertEquals("on=? left=? timer=? mode=? head=? foot=?", MassageStatus.UNKNOWN.summary())
        assertEquals("on=1 left=? timer=20 mode=? head=2 foot=?", MassageStatus(true, 20, 2, null).summary())
    }

    @Test
    fun `AC-26 the BedNotify line carries the decoded summary of a real reply`() {
        val hex = "a50b0e0002570100010000000c00000000"
        val decoded = StatusDecoder.decode(hexToBytes(hex)).summary()
        assertEquals(
            "rx=$hex after=MASSAGE_TOGGLE +391ms decoded=on=1 left=599 timer=10 mode=1 head=0 foot=1",
            NotifyLog.line(hex, "MASSAGE_TOGGLE", 391, decoded),
        )
    }
}
