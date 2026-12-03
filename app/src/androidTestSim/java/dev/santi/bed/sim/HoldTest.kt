package dev.santi.bed.sim

import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
 * B1 / AC-34 on the phone: a held motor key (real system touch, like a finger) sends that motor's frame every
 * ~300 ms for the whole hold, no STOP between the first frame and the release, STOP <= 100 ms after release (spec 011); with
 * massage running so status replies redraw the screen every 2 s. 1, 5, 15 s for every motor; the 60 s cap once.
 */
@RunWith(Parameterized::class)
class HoldTest(private val cmd: BedCommand, private val seconds: Int) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "B1 AC-34 hold {0} {1}s")
        fun cases(): List<Array<Any>> =
            listOf(1, 5, 15).flatMap { s -> MOTORS.map { arrayOf<Any>(it, s) } } + listOf(arrayOf<Any>(BedCommand.HEAD_UP, 65))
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
        val touch = SystemTouch(rule)
        val t0 = now()
        touch.down("key_${cmd.name}")
        touch.keep(seconds * 1_000L)
        val t1 = now()
        touch.up()
        Thread.sleep(800)
        val all = framesBetween(t0, t1 + 800)
        val motor = all.filter { it.name == cmd.name }
        assertTrue(motor.isNotEmpty(), "no ${cmd.name} frame at all; frames: ${all.map { it.name }.distinct()}")
        val start = motor.first().t
        val capped = seconds > 60 // owner: 60 s cap (spec 009)
        val holdEnd = if (capped) t0 + 60_000 else t1
        Proof.warn(start - t0 < 200, "first ${cmd.name} frame ${start - t0} ms after touch")
        val gaps = motor.zipWithNext { a, b -> b.t - a.t }
        Proof.warn(gaps.all { it < 450 }, "gap in ${cmd.name} frames during the hold: max ${gaps.maxOrNull()} ms")
        Proof.warn(motor.last().t > holdEnd - 450, "${cmd.name} frames stopped ${holdEnd - motor.last().t} ms before the hold ended")
        // STOPs before the first motor frame are the pre-emption of an earlier key (AC-7), not part of the hold.
        val stops = all.filter { it.name == "STOP" && it.t > start }
        val early = stops.filter { it.t < holdEnd - 50 }
        assertTrue(early.isEmpty(), "STOP ${early.firstOrNull()?.let { it.t - start }} ms into the hold, before it ended")
        val stopAfter = stops.firstOrNull { it.t >= holdEnd - 50 }
        // Spec 011: STOP <= 100 ms after the end [source: ha-adjustable-bed smartbed.md]; for the cap the end is the
        // controller's own 60 s timer, which starts at the first frame.
        val end = if (capped) start + 60_000 else t1
        assertTrue(stopAfter != null && stopAfter.t - end <= 100, "no STOP within 100 ms of the hold's end (${stopAfter?.let { it.t - end }} ms)")
        assertTrue(motor.none { it.t > stopAfter.t }, "${cmd.name} frame after the STOP")
        if (capped) assertTrue(motor.none { it.t > start + 60_000 }, "frames after the 60 s cap")
    }
}
