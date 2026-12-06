package bed.core

import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * AC-45 (spec 011): the phone PositionTest expected a computed head value (51) while the bed had sent 52
 * (hub v0.1.55, logcat `hpos=52`). The simulated bed now keeps every status reply it sent, with its time, so a
 * test can read the value the bed actually reported after the STOP.
 */
class FakeBedRepliesTest {
    @Test
    fun `AC-45 PositionTest can read the hpos the bed sent`() {
        val rig = SimRig()
        assertEquals(emptyList(), rig.bed.replies, "no reply before any query")
        rig.hold(BedCommand.HEAD_UP, 3_000)
        rig.waitMs(150)
        rig.send(BedCommand.STOP)
        rig.waitMs(200)
        val asked = rig.now
        val notified = rig.queryRaw()
        val replies = rig.bed.replies
        assertEquals(1, replies.size, "replies: $replies")
        val reply = replies.single()
        assertEquals(asked + rig.latencyMs, reply.t, "reply time")
        assertContentEquals(notified, reply.bytes, "the recorded reply is the one notified")
        val hpos = StatusDecoder.positions(reply.bytes)!!.head
        assertTrue(hpos > 0, "head did not rise: $hpos")
        assertEquals(rig.bed.rawPositions.head, hpos, "after the STOP the head stays where the bed said")
    }

    @Test
    fun `AC-45 every status reply is recorded in order with its time`() {
        val rig = SimRig()
        val times = mutableListOf<Long>()
        repeat(3) {
            times += rig.now + rig.latencyMs
            rig.queryRaw()
            rig.waitMs(500)
        }
        assertEquals(times, rig.bed.replies.map { it.t })
        assertEquals(rig.replies.map { it.second.toHex() }, rig.bed.replies.map { it.bytes.toHex() })
    }

    @Test
    fun `AC-45 a reply is a FakeBed Reply of time and bytes`() {
        val r = FakeBed.Reply(t = 42L, bytes = byteArrayOf(1, 2))
        assertEquals(42L, r.t)
        assertContentEquals(byteArrayOf(1, 2), r.bytes)
    }
}
