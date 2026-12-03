package dev.santi.bed.sim

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import bed.core.PositionPercent
import bed.core.StatusDecoder
import dev.santi.bed.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * AC-36 / AC-39 on the phone: during a 5 s Subir cabeza hold the head position shown on screen rises (status queries
 * between motor frames, once a second), the frames stay ~300 ms apart, and after release the number stops changing.
 * Since spec 013 the screen shows percent of the measured range ("Cabeza 21 %"), never the raw value: the test reads
 * the percent from the pos_head node only (so the feet line can't match) and compares it with PositionPercent.head().
 */
class PositionTest { // AC-40 and AC-45 too
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setUp() {
        rule.connected()
        rule.resetBed()
    }

    /** Head percent shown in the pos_head node; null while unknown ("Cabeza –"). Fails if the node holds 2+ numbers. */
    private fun shownHead(): Int? {
        val all = Regex("""(\d+)\s*%""").findAll(rule.tagText("pos_head")).map { it.groupValues[1].toInt() }.toList()
        assertTrue(all.size <= 1, "pos_head shows more than one percent: $all")
        return all.firstOrNull()
    }

    @Test
    fun `AC-36 AC-39 the head position rises during a 5 s hold and stays after release`() {
        waitFor("a position on screen") { shownHead() != null }
        val touch = SystemTouch(rule)
        val t0 = now()
        touch.down("key_HEAD_UP")
        touch.keep(1_500)
        val early = shownHead()!!
        touch.keep(3_000)
        val late = shownHead()!!
        touch.keep(500)
        val t1 = now()
        touch.up()
        assertTrue(late > early, "head position did not rise on screen during the hold: $early -> $late")
        val frames = framesBetween(t0, t1)
        val motor = frames.filter { it.name == "HEAD_UP" }.map { it.t }
        val gaps = motor.zipWithNext { a, b -> b - a }
        Proof.warn(gaps.all { it < 450 }, "status queries broke the 300 ms cadence: max gap ${gaps.maxOrNull()} ms")
        val queries = frames.count { it.name == "STATUS_QUERY" }
        assertTrue(queries in 3..7, "expected about one status query a second during the 5 s hold, got $queries")
        // AC-40 / AC-45: the expected number is the head value in the bed's own first reply after the STOP (hub
        // v0.1.55: the test computed 51 while the bed sent hpos=52). The 400 ms budget is [assumption]: it warns.
        waitFor("STOP after release", 1_000) { framesBetween(t1, now()).any { it.name == "STOP" } }
        val stopAt = framesBetween(t1, now()).first { it.name == "STOP" }.t
        waitFor("a status reply after the STOP", 1_500) { bed.replies.any { it.t > stopAt } }
        val reply = bed.replies.first { it.t > stopAt }
        val finalRaw = StatusDecoder.positions(reply.bytes)?.head ?: fail("reply without positions")
        val finalHead = PositionPercent.head(finalRaw).value
        waitFor("final head $finalHead % (bed reply head=$finalRaw) on screen", 2_000) { shownHead() == finalHead }
        val shownAfter = now() - t1
        Proof.note("MEASURE release->final-position-on-screen n=1 worst=$shownAfter [measured: n=1]")
        Proof.warn(shownAfter <= 400, "final head position on screen $shownAfter ms after release (AC-40 budget 400 ms)")
        Thread.sleep(2_500)
        assertTrue(shownHead() == finalHead, "position kept changing after release: $finalHead -> ${shownHead()}")
    }
}
