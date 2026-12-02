package bed.core

import org.junit.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * AC-30: FakeBed presets travel to their target. The target values and travel speed are made up for the sim
 * (✏️ in the spec) and STOP-vs-preset is ✏️ too: neither is asserted here.
 */
class FakeBedPresetTest {
    /** Settles [preset] from the rig's current position and returns where it ended. */
    private fun SimRig.runPreset(preset: BedCommand): Pos {
        send(preset)
        return settle()
    }

    /** Largest change of each axis over one 50 ms step while [action] runs and then for [ms]. */
    private fun SimRig.maxSteps(ms: Long, action: () -> Unit): Map<Axis, Double> {
        val max = Axis.entries.associateWith { 0.0 }.toMutableMap()
        action()
        var prev = pos()
        val end = now + ms
        while (now < end) {
            waitMs(50)
            val p = pos()
            for (axis in Axis.entries) max[axis] = maxOf(max.getValue(axis), abs(p.of(axis) - prev.of(axis)))
            prev = p
        }
        return max
    }

    /** Largest change of [axis] per 50 ms while its up key is held (frames every 300 ms). */
    private fun motorStep(axis: Axis): Double {
        val rig = SimRig()
        rig.hold(downKey(axis), 3000)
        rig.waitMs(1000)
        var max = 0.0
        repeat(7) {
            max = maxOf(max, rig.maxSteps(300) { rig.send(upKey(axis)) }.getValue(axis))
        }
        return max
    }

    /** A rig where [preset] has been reached, then every axis moved away from it; returns the rig and target. */
    private fun awayFromTarget(preset: BedCommand): Pair<SimRig, Pos> {
        val rig = SimRig()
        val target = rig.runPreset(preset)
        rig.moveAwayFrom(target)
        assertFalse(rig.pos().near(target), "$preset: setup did not move away from $target")
        return rig to target
    }

    @Test
    fun `AC-30 a preset reaches the same fixed target from any start`() {
        for (preset in PRESETS) {
            val a = SimRig().runPreset(preset)
            val other = SimRig()
            other.moveAwayFrom(a)
            val b = other.runPreset(preset)
            assertTrue(a.near(b), "$preset: $a from the start vs $b from elsewhere")
        }
    }

    @Test
    fun `AC-30 presets have different targets`() {
        val targets = PRESETS.map { SimRig().runPreset(it) }
        assertTrue(targets.any { !it.near(targets[0]) }, "every preset goes to the same place: $targets")
    }

    @Test
    fun `AC-30 a preset travels at motor speed, not faster`() {
        val motor = Axis.entries.associateWith { motorStep(it) }
        for (preset in PRESETS) {
            val (rig, _) = awayFromTarget(preset)
            val steps = rig.maxSteps(2000) { rig.send(preset) }
            assertTrue(steps.values.any { it > 0 }, "$preset did not move")
            for (axis in Axis.entries) {
                val limit = motor.getValue(axis) * 1.01
                assertTrue(steps.getValue(axis) <= limit, "$preset $axis: ${steps[axis]} per 50 ms, motor ${motor[axis]}")
            }
        }
    }

    @Test
    fun `AC-30 the same preset again stops it`() {
        for (preset in PRESETS) {
            val (rig, target) = awayFromTarget(preset)
            val start = rig.pos()
            rig.send(preset)
            rig.waitMs(600)
            assertFalse(rig.pos() == start, "$preset did not start moving")
            rig.send(preset)
            rig.waitMs(320)
            val stopped = rig.pos()
            rig.waitMs(5000)
            assertEquals(stopped, rig.pos(), "$preset kept moving after the second press")
            assertFalse(stopped.near(target), "$preset reached its target before the second press (test setup)")
        }
    }

    @Test
    fun `AC-30 any motor frame stops a moving preset`() {
        for (preset in PRESETS) {
            for (motor in MOTOR_AXES.keys) {
                val (rig, target) = awayFromTarget(preset)
                rig.send(preset)
                rig.waitMs(600)
                rig.send(motor)
                rig.waitMs(320)
                val stopped = rig.pos()
                rig.waitMs(5000)
                assertEquals(stopped, rig.pos(), "$preset kept moving after a $motor frame")
                assertFalse(stopped.near(target), "$preset reached its target despite a $motor frame")
            }
        }
    }
}
