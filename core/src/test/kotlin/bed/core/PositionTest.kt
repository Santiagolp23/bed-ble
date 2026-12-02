package bed.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * AC-36 (spec 009): head and foot position from status bytes 9-10 / 11-12, big-endian (hub, real bed,
 * docs/captures/capture-preset-stop-2026-12-01.log: flat 0/12, Zero-G on the way 73/73, stopped half-way 119/118).
 */
class PositionTest {
    @Test
    fun `AC-36 positions decode from real replies`() {
        assertEquals(BedPositions(0, 12), StatusDecoder.positions(hexToBytes("a50b0e0000000300000000000c00000000")))
        assertEquals(BedPositions(73, 73), StatusDecoder.positions(hexToBytes("a50b0e0000000200000049004900000000")))
        assertEquals(BedPositions(119, 118), StatusDecoder.positions(hexToBytes("a50b0e0000000200000077007600000000")))
    }

    @Test
    fun `AC-36 every reply in both captures has positions`() {
        for (log in listOf("capture-massage-2026-12-01.log", "capture-preset-stop-2026-12-01.log")) {
            val text = CodesFile.locate().parentFile.resolve("captures/$log").readText()
            val hexes = Regex("rx=([0-9a-f]+)").findAll(text).map { it.groupValues[1] }.toList()
            assertTrue(hexes.isNotEmpty(), log)
            for (h in hexes) assertTrue(StatusDecoder.positions(hexToBytes(h)) != null, "$log $h")
        }
    }

    @Test
    fun `AC-36 not a status reply gives no positions`() {
        assertNull(StatusDecoder.positions(ByteArray(0)))
        assertNull(StatusDecoder.positions(hexToBytes("a50b0e00025701")))
        assertNull(StatusDecoder.positions(hexToBytes("ff0b0e0000000300000000000c00000000")))
    }

    @Test
    fun `AC-37 the simulated bed reports positions in bytes 9-12, flat foot 12 like the real bed`() {
        val rig = SimRig()
        assertEquals(BedPositions(0, 12), StatusDecoder.positions(rig.queryRaw()))
        rig.hold(BedCommand.HEAD_UP, 5_000)
        rig.waitMs(1_000)
        val p = StatusDecoder.positions(rig.queryRaw())!!
        assertTrue(p.head > 0, "head did not rise: $p")
        assertEquals(12, p.foot, "foot moved: $p")
    }

    @Test
    fun `AC-38 any key press stops a moving preset, a plain STOP or a status query does not (Q1, real bed)`() {
        val rig = SimRig()
        rig.send(BedCommand.ZERO_G)
        rig.waitMs(105); rig.send(BedCommand.STOP) // as the app sends every preset
        rig.waitMs(500); rig.sendHex(Frames.STATUS_QUERY)
        rig.waitMs(500)
        val moving = rig.pos()
        rig.waitMs(500)
        assertTrue(rig.pos() != moving, "the preset stopped after STOP or a status query")
        rig.sendHex(Frames.ALL_MASSAGE_OFF) // PARAR = STOP + ALL_MASSAGE_OFF + STOP
        val stopped = rig.pos()
        rig.waitMs(2_000)
        assertEquals(stopped, rig.pos(), "PARAR did not stop the preset")
    }
}
