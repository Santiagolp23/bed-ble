package bed.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * AC-29: FakeBed motors follow the dead-man rule. Full-travel time is ✏️ in the spec and not asserted:
 * only direction, which axes move, and when they stop.
 */
class FakeBedMotorTest {
    private fun opposite(cmd: BedCommand): BedCommand {
        val (axes, dir) = MOTOR_AXES.getValue(cmd)
        return MOTOR_AXES.entries.first { it.value.first == axes && it.value.second == -dir }.key
    }

    /** A rig where [cmd]'s axes have room to move in its direction (moved the other way first). */
    private fun rigWithRoomFor(cmd: BedCommand): SimRig {
        val rig = SimRig()
        rig.hold(opposite(cmd), 3000)
        rig.waitMs(1000)
        return rig
    }

    @Test
    fun `AC-29 a held motor key keeps moving its axes in its direction at every frame`() {
        for ((cmd, spec) in MOTOR_AXES) {
            val (axes, dir) = spec
            val rig = rigWithRoomFor(cmd)
            val seen = mutableListOf<Pos>()
            rig.hold(cmd, 2100) { seen += rig.pos() }
            for (axis in axes) {
                for (i in 1 until seen.size) {
                    val step = (seen[i].of(axis) - seen[i - 1].of(axis)) * dir
                    assertTrue(step > 0, "$cmd: $axis did not move between frames ${i - 1} and $i: $seen")
                }
            }
        }
    }

    @Test
    fun `AC-29 a motor key moves only its own axes and HEAD+FOOT moves both`() {
        for ((cmd, spec) in MOTOR_AXES) {
            val rig = rigWithRoomFor(cmd)
            val before = rig.pos()
            rig.hold(cmd, 1500)
            rig.waitMs(1000)
            val after = rig.pos()
            for (axis in Axis.entries) {
                val moved = after.of(axis) != before.of(axis)
                assertEquals(axis in spec.first, moved, "$cmd: $axis moved=$moved ($before -> $after)")
            }
        }
    }

    @Test
    fun `AC-29 a motor stops within 320 ms after its last frame`() {
        for (cmd in MOTOR_AXES.keys) {
            val rig = rigWithRoomFor(cmd)
            val last = rig.hold(cmd, 1500)
            rig.sched.advanceTo(last + 320)
            val stopped = rig.pos()
            rig.waitMs(5000)
            assertEquals(stopped, rig.pos(), "$cmd still moving more than 320 ms after its last frame")
        }
    }

    @Test
    fun `AC-29 a motor keeps moving between frames sent 300 ms apart`() {
        val rig = rigWithRoomFor(BedCommand.HEAD_UP)
        val last = rig.hold(BedCommand.HEAD_UP, 1500)
        val atLast = rig.pos().head
        rig.sched.advanceTo(last + 250)
        assertTrue(rig.pos().head > atLast, "head stopped before the next frame was due (${rig.pos().head} vs $atLast)")
    }

    @Test
    fun `AC-29 STOP halts a moving motor at once`() {
        for (cmd in MOTOR_AXES.keys) {
            val rig = rigWithRoomFor(cmd)
            val last = rig.hold(cmd, 1500)
            rig.sched.advanceTo(last + 100)
            rig.send(BedCommand.STOP)
            val atStop = rig.pos()
            rig.waitMs(5000)
            assertEquals(atStop, rig.pos(), "$cmd moved after STOP")
        }
    }

    @Test
    fun `AC-29 every received frame is recorded with its time, name and hex`() {
        val rig = SimRig()
        rig.sched.advanceTo(1000)
        rig.send(BedCommand.HEAD_UP)
        rig.sched.advanceTo(1120)
        rig.sendHex(Frames.STATUS_QUERY)
        rig.sched.advanceTo(1500)
        rig.send(BedCommand.STOP)
        rig.sched.advanceTo(1800)
        rig.send(BedCommand.MASSAGE_TOGGLE)
        val expected = listOf(
            1000L to BedCommand.HEAD_UP.hex, 1120L to Frames.STATUS_QUERY, 1500L to BedCommand.STOP.hex,
            1800L to BedCommand.MASSAGE_TOGGLE.hex,
        )
        assertEquals(expected.map { it.first to it.second.lowercase() }, rig.bed.frames.map { it.t to it.hex.lowercase() })
        val named = listOf(BedCommand.HEAD_UP, null, BedCommand.STOP, BedCommand.MASSAGE_TOGGLE)
        for ((frame, cmd) in rig.bed.frames.zip(named)) {
            assertTrue(frame.name.isNotBlank(), "frame ${frame.hex} has no name")
            if (cmd != null) assertTrue(frame.name == cmd.name || frame.name == cmd.codeName, "name of $cmd: ${frame.name}")
        }
    }

    @Test
    fun `AC-29 every received frame is logged`() {
        val rig = SimRig()
        val sent = listOf(BedCommand.HEAD_UP, BedCommand.STOP, BedCommand.LIGHT, BedCommand.FLAT)
        for (cmd in sent) {
            rig.send(cmd)
            rig.waitMs(400)
        }
        rig.sendHex(Frames.STATUS_QUERY)
        rig.waitMs(400)
        assertEquals(5, rig.bed.frames.size, "frames: ${rig.bed.frames}")
        for (f in rig.bed.frames) {
            assertTrue(rig.logs.any { f.name in it || f.hex.lowercase() in it.lowercase() }, "frame $f not in the log: ${rig.logs}")
        }
    }
}
