package bed.core

import org.junit.Test
import kotlin.test.assertEquals

/** AC-27: the bed's mode is not limited to 1..3 (real reply from the A06 device run, 2026-12-01). */
class ModeRangeTest {
    @Test
    fun `AC-27 the real mode 4 reply decodes to mode 4`() {
        val s = StatusDecoder.decode(hexToBytes("a50b0e00023d0401010000000c00000000"))
        assertEquals(MassageStatus(true, 10, 1, 1, 573, 4), s)
    }

    @Test
    fun `AC-27 any mode byte is kept as is`() {
        val s = StatusDecoder.decode(hexToBytes("a50b0e0002570901010000000c00000000"))
        assertEquals(9, s.mode)
    }
}
