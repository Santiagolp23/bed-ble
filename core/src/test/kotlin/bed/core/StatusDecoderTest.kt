package bed.core

import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The hub's capture of 2026-12-01 and the expected decode of each distinct reply (docs/captures/). */
object Captures {
    private fun locate(name: String): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val f = File(dir, "docs/captures/$name")
            if (f.isFile) return f
            dir = dir.parentFile
        }
        error("docs/captures/$name not found above ${System.getProperty("user.dir")}")
    }

    /** Every rx= hex in the capture log, in order (repeats kept). */
    fun replies(): List<String> =
        Regex("rx=([0-9a-fA-F]+)").findAll(locate("capture-massage-2026-12-01.log").readText())
            .map { it.groupValues[1].lowercase() }.toList()

    /** reply hex -> decoded summary, from the table in expected-states.md. */
    fun expected(): Map<String, String> =
        locate("expected-states.md").readLines()
            .map { it.trim() }
            .filter { it.startsWith("|") }
            .map { row -> row.trim('|').split("|").map { it.trim() } }
            .filter { it.size >= 2 && it[0].matches(Regex("[0-9a-f]{34}")) }
            .associate { it[0] to it[1] }
}

/** AC-19 (every captured reply decodes to the documented state), AC-20 (timer light, minutes left), A-14. */
class StatusDecoderTest {
    private fun decode(hex: String) = StatusDecoder.decode(hexToBytes(hex))

    @Test
    fun `AC-19 the test's own capture parsers see the data`() {
        val replies = Captures.replies()
        val expected = Captures.expected()
        assertEquals(27, expected.size, "rows in expected-states.md: ${expected.keys}")
        assertTrue(replies.size >= 40, "rx lines in the capture: ${replies.size}")
        val missing = replies.toSet() - expected.keys
        assertTrue(missing.isEmpty(), "capture replies without an expected state: $missing")
    }

    @Test
    fun `AC-19 every captured reply decodes to its documented summary`() {
        val expected = Captures.expected()
        val wrong = Captures.replies().distinct().mapNotNull { hex ->
            val got = decode(hex).summary()
            if (got == expected[hex]) null else "$hex: expected '${expected[hex]}', got '$got'"
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    @Test
    fun `AC-19 the 10 minute reply after ON decodes to every field`() {
        assertEquals(
            MassageStatus(on = true, timerMin = 10, head = 0, foot = 1, remainingSec = 599, mode = 1),
            decode("a50b0e0002570100010000000c00000000"),
        )
    }

    @Test
    fun `AC-19 an off reply decodes to off with the mode kept`() {
        assertEquals(
            MassageStatus(on = false, timerMin = 0, head = 0, foot = 0, remainingSec = 0, mode = 3),
            decode("a50b0e0000000300000000000c00000000"),
        )
    }

    @Test
    fun `AC-19 replies of another length or header decode to UNKNOWN`() {
        val good = "a50b0e0002570100010000000c00000000"
        val bad = listOf(
            "",
            "a50b0e00",
            good.dropLast(2), // 16 bytes
            good + "00", // 18 bytes
            "b50b0e00" + good.drop(8),
            "a50c0e00" + good.drop(8),
            "a50b0f00" + good.drop(8),
            "a50b0e01" + good.drop(8),
            "0000000000000000000000000000000000",
            "ff".repeat(17),
            "ff".repeat(23),
        )
        for (hex in bad) assertEquals(MassageStatus.UNKNOWN, decode(hex), "'$hex' should decode to UNKNOWN")
    }

    @Test
    fun `AC-19 the decoder is verified`() {
        assertTrue(StatusDecoder.VERIFIED)
    }

    @Test
    fun `AC-20 timerBucket maps seconds left to the 10-20-30 light`() {
        val table = listOf(
            0 to 0, 1 to 10, 2 to 10, 577 to 10, 599 to 10, 600 to 10,
            601 to 20, 1197 to 20, 1199 to 20, 1200 to 20,
            1201 to 30, 1796 to 30, 1799 to 30, 1800 to 30, 5000 to 30,
        )
        for ((sec, bucket) in table) assertEquals(bucket, StatusDecoder.timerBucket(sec), "timerBucket($sec)")
    }

    @Test
    fun `AC-20 minutesLeft is seconds over 60 rounded up`() {
        val table = listOf(
            0 to 0, 1 to 1, 59 to 1, 60 to 1, 61 to 2, 119 to 2, 120 to 2,
            577 to 10, 599 to 10, 600 to 10, 601 to 11, 1199 to 20, 1799 to 30,
        )
        for ((sec, min) in table) assertEquals(min, StatusDecoder.minutesLeft(sec), "minutesLeft($sec)")
    }

    @Test
    fun `A-14 bytes 4-5 seconds big-endian, byte 6 mode, byte 7 head, byte 8 foot`() {
        // 0x0384 = 900 s left (20 min light), mode 2, head 2, foot 3: a combination not in the capture.
        assertEquals(
            MassageStatus(on = true, timerMin = 20, head = 2, foot = 3, remainingSec = 900, mode = 2),
            decode("a50b0e0003840202030000000c00000000"),
        )
        // 0x0100 = 256 s: the high byte counts.
        assertEquals(256, decode("a50b0e0001000101010000000c00000000").remainingSec)
    }
}
