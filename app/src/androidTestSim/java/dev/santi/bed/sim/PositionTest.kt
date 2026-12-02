package dev.santi.bed.sim

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.santi.bed.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertTrue

/**
 * AC-36 / AC-39 on the phone: during a 5 s Subir cabeza hold the head position shown on screen rises (status queries
 * between motor frames, once a second), the frames stay ~300 ms apart, and after release the number stops changing.
 */
class PositionTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setUp() {
        rule.connected()
        rule.resetBed()
    }

    private fun shownHead(): Int? = Regex("""(\d+)""").find(rule.tagText("pos_head"))?.value?.toInt()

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
        assertTrue(gaps.all { it < 450 }, "status queries broke the 300 ms cadence: max gap ${gaps.maxOrNull()} ms")
        val queries = frames.count { it.name == "STATUS_QUERY" }
        assertTrue(queries in 3..7, "expected about one status query a second during the 5 s hold, got $queries")
        Thread.sleep(1_500)
        val settled = shownHead()
        Thread.sleep(2_500)
        assertTrue(shownHead() == settled, "position kept changing after release: $settled -> ${shownHead()}")
    }
}
