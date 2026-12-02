package dev.santi.bed.sim

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import bed.core.BedCommand
import dev.santi.bed.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import kotlin.test.assertTrue

private val MOTORS = listOf(
    BedCommand.HEAD_UP, BedCommand.HEAD_DOWN, BedCommand.TILT_UP, BedCommand.TILT_DOWN,
    BedCommand.FOOT_UP, BedCommand.FOOT_DOWN, BedCommand.BOTH_UP, BedCommand.BOTH_DOWN,
)

/**
 * B1 / AC-34 on the phone: holding a motor key must keep that motor's frame coming every ~300 ms for the
 * whole hold (no STOP before release), with massage running so status replies change the screen every 2 s.
 * 1, 5, 15 s for every motor key; 35 s hits the 30 s safety cap.
 */
@RunWith(Parameterized::class)
class HoldTest(private val cmd: BedCommand, private val seconds: Int) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "B1 AC-34 hold {0} {1}s")
        fun cases(): List<Array<Any>> = listOf(1, 5, 15, 35).flatMap { s -> MOTORS.map { arrayOf(it, s) } }
    }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setUp() {
        rule.connected()
        rule.resetBed()
        rule.startMassage()
    }

    @Test
    fun hold() {
        val t0 = now()
        rule.onNodeWithTag("key_${cmd.name}").performTouchInput { down(center) }
        Thread.sleep(seconds * 1_000L)
        val t1 = now()
        rule.onNodeWithTag("key_${cmd.name}").performTouchInput { up() }
        Thread.sleep(800)
        val all = framesBetween(t0 - 50, t1 + 800)
        val motor = all.filter { it.name == cmd.name }
        val stops = all.filter { it.name == "STOP" }
        val capped = seconds > 30
        val holdEnd = if (capped) t0 + 30_000 else t1
        assertTrue(motor.isNotEmpty(), "no ${cmd.name} frame at all; frames: ${all.map { it.name }.distinct()}")
        assertTrue(motor.first().t - t0 < 200, "first ${cmd.name} frame ${motor.first().t - t0} ms after touch")
        val gaps = motor.zipWithNext { a, b -> b.t - a.t }
        assertTrue(gaps.all { it < 450 }, "gap in ${cmd.name} frames during the hold: max ${gaps.maxOrNull()} ms")
        assertTrue(motor.last().t > holdEnd - 450, "${cmd.name} frames stopped ${holdEnd - motor.last().t} ms before the hold ended")
        val early = stops.filter { it.t < holdEnd - 50 }
        assertTrue(early.isEmpty(), "STOP at +${early.firstOrNull()?.let { it.t - t0 }} ms, before the hold ended")
        val stopAfter = stops.firstOrNull { it.t >= holdEnd - 50 }
        assertTrue(stopAfter != null && stopAfter.t - holdEnd < 350, "no STOP within 350 ms of the hold's end")
        if (capped) assertTrue(motor.none { it.t > t0 + 30_100 }, "frames after the 30 s cap")
    }
}
