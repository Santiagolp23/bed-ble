package bed.core

import bed.core.BedCommand.MASSAGE_FOOT_DOWN
import bed.core.BedCommand.MASSAGE_FOOT_UP
import bed.core.BedCommand.MASSAGE_HEAD_DOWN
import bed.core.BedCommand.MASSAGE_HEAD_UP
import bed.core.BedCommand.MASSAGE_MODE_NEXT
import bed.core.BedCommand.MASSAGE_MODE_PREV
import bed.core.BedCommand.MASSAGE_TIMER
import bed.core.BedCommand.MASSAGE_TOGGLE
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * AC-31: FakeBed massage follows the capture (docs/captures/status-format.md). The exact intensity steps are
 * ✏️ in the spec, so levels are only checked for direction, bounds and memory.
 */
class FakeBedMassageTest {
    private val header = "a50b0e00"

    private fun SimRig.state() = MassageStatus(
        on = bed.massageOn,
        timerMin = StatusDecoder.timerBucket(bed.secondsLeft),
        head = bed.headLevel,
        foot = bed.footLevel,
        remainingSec = bed.secondsLeft,
        mode = bed.mode,
    )

    private fun SimRig.assertOn(sec: Int, what: String) {
        assertEquals(true, bed.massageOn, "$what: on")
        assertEquals(sec, bed.secondsLeft, "$what: seconds left")
    }

    private fun SimRig.assertOff(what: String) {
        assertEquals(false, bed.massageOn, "$what: on")
        assertEquals(0, bed.secondsLeft, "$what: seconds left")
    }

    @Test
    fun `AC-31 a status query is answered once after the reply latency`() {
        for (latency in listOf(200L, 120L)) {
            val rig = SimRig(latency)
            rig.sched.advanceTo(1000)
            rig.sendHex(Frames.STATUS_QUERY)
            rig.sched.advanceTo(1000 + latency - 1)
            assertEquals(0, rig.replies.size, "latency $latency: replied early")
            rig.sched.advanceTo(1000 + latency)
            assertEquals(listOf(1000 + latency), rig.replies.map { it.first }, "latency $latency")
            rig.waitMs(3000)
            assertEquals(1, rig.replies.size, "latency $latency: more than one reply")
        }
    }

    @Test
    fun `AC-31 the reply is the 17-byte status of the bed`() {
        val rig = SimRig()
        val cases = listOf<BedCommand?>(null, MASSAGE_TOGGLE, MASSAGE_HEAD_UP, MASSAGE_TIMER, MASSAGE_MODE_NEXT, MASSAGE_TOGGLE)
        for (key in cases) {
            key?.let(rig::send)
            rig.waitMs(1500)
            val reply = rig.query()
            val raw = rig.replies.last().second
            assertEquals(17, raw.size, "after $key: ${raw.toHex()}")
            assertEquals(header, raw.toHex().take(8), "after $key")
            assertMatches(rig.state(), reply, "after $key: ${raw.toHex()}")
        }
    }

    /** Levels are compared only while on (what the bed reports for them while off is not in the spec). */
    private fun assertMatches(bed: MassageStatus, reply: MassageStatus, what: String) {
        assertEquals(bed.on, reply.on, "$what: on")
        assertEquals(bed.mode, reply.mode, "$what: mode")
        val drift = kotlin.math.abs((bed.remainingSec ?: 0) - (reply.remainingSec ?: 0))
        assertTrue(drift <= 1, "$what: seconds left ${reply.remainingSec}, bed ${bed.remainingSec}")
        if (bed.on == true) assertEquals(bed.head to bed.foot, reply.head to reply.foot, "$what: levels")
    }

    @Test
    fun `AC-31 toggle on starts 599 s with head 0 and foot 1 the first time`() {
        val rig = SimRig()
        rig.waitMs(300)
        rig.send(MASSAGE_TOGGLE)
        rig.assertOn(599, "toggle on")
        assertEquals(0, rig.bed.headLevel, "head level")
        assertEquals(1, rig.bed.footLevel, "foot level")
    }

    @Test
    fun `AC-31 the time counts down one per second and massage ends at 0`() {
        val rig = SimRig()
        rig.waitMs(300)
        rig.send(MASSAGE_TOGGLE)
        rig.waitMs(10_000)
        assertTrue(rig.bed.secondsLeft in 589..590, "after 10 s: ${rig.bed.secondsLeft}")
        rig.waitMs(587_000)
        assertEquals(true, rig.bed.massageOn, "on after 597 s")
        rig.waitMs(4000)
        rig.assertOff("after 601 s")
    }

    @Test
    fun `AC-31 timer cycles 10 to 20 to 30 to off`() {
        val rig = SimRig()
        rig.send(MASSAGE_TOGGLE)
        rig.assertOn(599, "on")
        rig.send(MASSAGE_TIMER)
        rig.assertOn(1199, "first TIMER")
        rig.send(MASSAGE_TIMER)
        rig.assertOn(1799, "second TIMER")
        rig.send(MASSAGE_TIMER)
        rig.assertOff("third TIMER")
    }

    @Test
    fun `AC-31 head or foot plus from off starts 599 s with that level 1`() {
        for ((key, level) in listOf(MASSAGE_HEAD_UP to { b: FakeBed -> b.headLevel }, MASSAGE_FOOT_UP to { b: FakeBed -> b.footLevel })) {
            val rig = SimRig()
            rig.send(key)
            rig.assertOn(599, "$key from off")
            assertEquals(1, level(rig.bed), "$key from off: level")
        }
    }

    @Test
    fun `AC-31 levels go up with plus and down with minus, never below 0`() {
        val keys = listOf(
            Triple(MASSAGE_HEAD_UP, MASSAGE_HEAD_DOWN) { b: FakeBed -> b.headLevel },
            Triple(MASSAGE_FOOT_UP, MASSAGE_FOOT_DOWN) { b: FakeBed -> b.footLevel },
        )
        for ((up, down, level) in keys) {
            val rig = SimRig()
            rig.send(MASSAGE_TOGGLE)
            val seen = mutableListOf(level(rig.bed))
            repeat(5) { rig.send(up); seen += level(rig.bed) }
            assertTrue(seen.zipWithNext().all { (a, b) -> b >= a }, "$up went down: $seen")
            assertTrue(seen.last() > seen.first(), "$up never raised the level: $seen")
            val downs = mutableListOf(level(rig.bed))
            repeat(8) { rig.send(down); downs += level(rig.bed) }
            assertTrue(downs.zipWithNext().all { (a, b) -> b <= a }, "$down went up: $downs")
            assertEquals(0, downs.last(), "$down never reached 0: $downs")
            val upLevels = seen.reversed().distinct()
            assertEquals(upLevels, downs.distinct().take(upLevels.size), "minus does not retrace plus: $seen then $downs")
        }
    }

    @Test
    fun `AC-31 levels are remembered across off and on`() {
        val rig = SimRig()
        rig.send(MASSAGE_TOGGLE)
        rig.send(MASSAGE_HEAD_UP)
        rig.send(MASSAGE_FOOT_UP)
        val head = rig.bed.headLevel
        val foot = rig.bed.footLevel
        rig.send(MASSAGE_TOGGLE)
        rig.assertOff("toggle off")
        rig.send(MASSAGE_TOGGLE)
        rig.assertOn(599, "toggle on again")
        assertEquals(head to foot, rig.bed.headLevel to rig.bed.footLevel, "levels after off and on")
    }

    @Test
    fun `AC-31 A-18 mode stays in 1 to 4 and wraps both ways`() {
        val rig = SimRig()
        rig.send(MASSAGE_TOGGLE)
        assertTrue(rig.bed.mode in 1..4, "start mode ${rig.bed.mode}")
        val start = rig.bed.mode
        val visited = mutableListOf(start)
        repeat(4) { rig.send(MASSAGE_MODE_NEXT); visited += rig.bed.mode }
        assertEquals(start, visited.last(), "four MODE_NEXT: $visited")
        assertEquals(setOf(1, 2, 3, 4), visited.toSet(), "modes visited")
        while (rig.bed.mode != 4) rig.send(MASSAGE_MODE_NEXT)
        rig.send(MASSAGE_MODE_NEXT)
        assertEquals(1, rig.bed.mode, "NEXT from 4")
        rig.send(MASSAGE_MODE_PREV)
        assertEquals(4, rig.bed.mode, "PREV from 1")
        rig.send(MASSAGE_MODE_PREV)
        assertEquals(3, rig.bed.mode, "PREV from 4")
    }

    @Test
    fun `AC-31 ALL_MASSAGE_OFF turns massage off and keeps it off`() {
        val rig = SimRig()
        rig.send(MASSAGE_TOGGLE)
        rig.send(MASSAGE_TIMER)
        rig.sendHex(Frames.ALL_MASSAGE_OFF)
        rig.assertOff("first ALL_MASSAGE_OFF")
        rig.sendHex(Frames.ALL_MASSAGE_OFF)
        rig.assertOff("second ALL_MASSAGE_OFF")
        rig.waitMs(3000)
        rig.assertOff("3 s later")
    }

    @Test
    fun `AC-31 light toggles`() {
        val rig = SimRig()
        val start = rig.bed.light
        rig.send(BedCommand.LIGHT)
        assertEquals(!start, rig.bed.light, "first LIGHT")
        rig.send(BedCommand.LIGHT)
        assertEquals(start, rig.bed.light, "second LIGHT")
    }

    @Test
    fun `AC-31 minus keys never take a level below 0`() {
        val rig = SimRig()
        rig.send(MASSAGE_TOGGLE)
        repeat(6) {
            rig.send(MASSAGE_HEAD_DOWN)
            rig.send(MASSAGE_FOOT_DOWN)
            assertTrue(rig.bed.headLevel >= 0 && rig.bed.footLevel >= 0, "levels ${rig.bed.headLevel}/${rig.bed.footLevel}")
        }
    }
}
