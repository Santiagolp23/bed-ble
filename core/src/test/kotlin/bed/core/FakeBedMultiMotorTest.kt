package bed.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Spec 013 AC-60: FakeBed decodes any `05 02 00 00 00 <bits> 00` frame with only motor bits (0x3f) as a motor
 * frame: each motor whose bit is set moves, both bits of one motor = that motor still, a motor whose bit is absent
 * stops at once. Raw positions use the measured range (head 0..3948, foot 12..2294).
 */
class FakeBedMultiMotorTest {
    /** Sends [hex] every 300 ms for [ms], like a held pair of keys; time is left at the last frame. */
    private fun SimRig.holdHex(hex: String, ms: Long): Long {
        val start = now
        var t = start
        var last = start
        while (t < start + ms) {
            sched.advanceTo(t)
            sendHex(hex)
            last = t
            t += 300
        }
        return last
    }

    /** Head and foot half-way up, tilt half-way: room to move every way. */
    private fun midRig(): SimRig {
        val rig = SimRig()
        rig.hold(BedCommand.BOTH_UP, 12_500)
        rig.hold(BedCommand.TILT_UP, 12_500)
        rig.send(BedCommand.STOP)
        rig.waitMs(1000)
        return rig
    }

    private fun sign(d: Double): Int = if (d > 1e-6) 1 else if (d < -1e-6) -1 else 0

    /** Expected direction per axis for a motor byte, from the codes table bits. */
    private fun expected(bits: Int): Map<Axis, Int> = mapOf(
        Axis.HEAD to dir(bits, 0x01, 0x02),
        Axis.FOOT to dir(bits, 0x04, 0x08),
        Axis.TILT to dir(bits, 0x10, 0x20),
    )

    private fun dir(bits: Int, up: Int, down: Int): Int {
        val u = bits and up != 0
        val d = bits and down != 0
        return if (u == d) 0 else if (u) 1 else -1
    }

    @Test
    fun `AC-60 HEAD_UP plus FOOT_DOWN moves head up and foot down together`() {
        val rig = midRig()
        val before = rig.pos()
        rig.holdHex(motorHex(0x09), 1500)
        val after = rig.pos()
        assertTrue(after.head > before.head, "head: $before -> $after")
        assertTrue(after.foot < before.foot, "foot: $before -> $after")
        assertEquals(before.tilt, after.tilt, "tilt moved")
    }

    @Test
    fun `AC-60 every byte of the AC-54 table moves exactly its motors, each in its direction`() {
        val bytes = MOVING_PAIRS.map { it.third }.toSet() + listOf(0x03, 0x07, 0x0c, 0x30, 0x3f)
        for (bits in bytes) {
            val rig = midRig()
            val before = rig.pos()
            rig.holdHex(motorHex(bits), 1500)
            val after = rig.pos()
            for ((axis, want) in expected(bits)) {
                assertEquals(want, sign(after.of(axis) - before.of(axis)), "bits %02x: $axis $before -> $after".format(bits))
            }
        }
    }

    @Test
    fun `AC-60 a motor whose bit leaves the frame stops at once, the other keeps moving`() {
        val rig = midRig()
        val last = rig.holdHex(motorHex(0x05), 1500) // BOTH_UP
        rig.sched.advanceTo(last + 300)
        rig.sendHex(motorHex(0x01)) // HEAD_UP only, inside the dead-man window: foot's bit is gone
        val footAt = rig.pos().foot
        val headAt = rig.pos().head
        rig.waitMs(300)
        rig.holdHex(motorHex(0x01), 1200)
        assertEquals(footAt, rig.pos().foot, "foot kept moving after its bit left the frame")
        assertTrue(rig.pos().head > headAt, "head stopped")
    }

    @Test
    fun `AC-60 a frame with non-motor bits is not a motor frame`() {
        val rig = midRig()
        val before = rig.pos()
        rig.holdHex("05020000004000", 1500)
        rig.waitMs(1000)
        assertTrue(rig.pos().near(before, eps = 1e-6), "moved on a non-motor frame: $before -> ${rig.pos()}")
    }

    @Test
    fun `AC-60 combined frames are named by parts, table frames keep their names, and both are logged`() {
        val rig = SimRig()
        rig.sendHex(motorHex(0x09))
        rig.waitMs(300)
        rig.sendHex(motorHex(0x05))
        rig.waitMs(300)
        rig.sendHex(motorHex(0x0a))
        val names = rig.bed.frames.map { it.name }
        assertEquals(listOf("HEAD_UP+FOOT_DOWN", "BOTH_UP", "BOTH_DOWN"), names)
        assertEquals(motorHex(0x09), rig.bed.frames[0].hex.lowercase())
        assertTrue(rig.logs.any { "HEAD_UP+FOOT_DOWN" in it }, "not logged: ${rig.logs}")
    }

    @Test
    fun `AC-60 flat reads raw head 0 and foot 12`() {
        val rig = SimRig()
        assertEquals(BedPositions(0, 12), rig.bed.rawPositions)
        assertEquals(BedPositions(0, 12), StatusDecoder.positions(rig.queryRaw()))
    }

    @Test
    fun `AC-60 fully up reads the measured maxima, head 3948 and foot 2294`() {
        val rig = SimRig()
        rig.hold(BedCommand.BOTH_UP, 30_000)
        rig.send(BedCommand.STOP)
        rig.waitMs(1000)
        assertEquals(100.0, rig.bed.head)
        assertEquals(100.0, rig.bed.foot)
        assertEquals(BedPositions(3948, 2294), rig.bed.rawPositions)
        assertEquals(BedPositions(3948, 2294), StatusDecoder.positions(rig.queryRaw()))
    }

    @Test
    fun `AC-60 raw positions follow the percent of travel`() {
        val rig = SimRig()
        rig.hold(BedCommand.BOTH_UP, 10_000)
        rig.send(BedCommand.STOP)
        rig.waitMs(1000)
        val raw = rig.bed.rawPositions
        val head = rig.bed.head * 3948 / 100
        val foot = 12 + rig.bed.foot * (2294 - 12) / 100
        assertTrue(kotlin.math.abs(raw.head - head) <= 1, "head ${rig.bed.head} % -> raw ${raw.head}, want ~$head")
        assertTrue(kotlin.math.abs(raw.foot - foot) <= 1, "foot ${rig.bed.foot} % -> raw ${raw.foot}, want ~$foot")
        assertTrue(raw.head > 1000, "head should be well up after 10 s: $raw")
    }
}
