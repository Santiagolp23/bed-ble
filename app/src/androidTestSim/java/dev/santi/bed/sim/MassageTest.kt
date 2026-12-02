package dev.santi.bed.sim

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import bed.core.BedCommand
import dev.santi.bed.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * AC-35 / B2 on the phone: the screen shows the bed's mode and levels (never a guessed value like "Modo 5"),
 * mode wraps 4 -> 1, the timer cycles 10 -> 20 -> 30 -> off.
 */
class MassageTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setUp() {
        rule.connected()
        rule.resetBed()
        rule.startMassage()
    }

    /** Taps [cmd], records every label [tag] shows for 1.5 s, returns them. */
    private fun tapAndWatch(cmd: BedCommand, tag: String): List<String> {
        rule.tap(cmd)
        val seen = mutableListOf<String>()
        val end = now() + 1_500
        while (now() < end) {
            val t = rule.tagText(tag)
            if (seen.lastOrNull() != t) seen += t
            Thread.sleep(25)
        }
        return seen
    }

    @Test
    fun `B2 AC-35 mode wraps 4 to 1 and the screen only ever shows the bed mode`() {
        repeat(6) {
            val before = bed.mode
            val seen = tapAndWatch(BedCommand.MASSAGE_MODE_NEXT, "level_mode")
            val after = bed.mode
            assertEquals(before % 4 + 1, after, "the simulated bed should wrap 1..4")
            val allowed = setOf("Modo $before", "Modo …", "Modo $after")
            assertTrue(seen.all { it in allowed }, "mode $before -> $after showed $seen")
            assertEquals("Modo $after", seen.last(), "the screen did not settle on the bed's mode")
        }
    }

    @Test
    fun `B2 AC-35 head and foot levels show only bed values`() {
        for (cmd in listOf(BedCommand.MASSAGE_HEAD_UP, BedCommand.MASSAGE_HEAD_UP, BedCommand.MASSAGE_HEAD_UP, BedCommand.MASSAGE_HEAD_DOWN)) {
            val before = bed.headLevel
            val seen = tapAndWatch(cmd, "level_head")
            val after = bed.headLevel
            val allowed = setOf("nivel $before", "…", "nivel $after")
            assertTrue(seen.all { it in allowed }, "head $before -> $after showed $seen")
            assertEquals("nivel $after", seen.last())
        }
        for (cmd in listOf(BedCommand.MASSAGE_FOOT_UP, BedCommand.MASSAGE_FOOT_UP, BedCommand.MASSAGE_FOOT_DOWN)) {
            val before = bed.footLevel
            val seen = tapAndWatch(cmd, "level_foot")
            val after = bed.footLevel
            assertTrue(seen.all { it in setOf("nivel $before", "…", "nivel $after") }, "foot $before -> $after showed $seen")
            assertEquals("nivel $after", seen.last())
        }
    }

    @Test
    fun `AC-35 the timer cycles 10 20 30 off and the screen follows`() {
        assertTrue(bed.secondsLeft in 590..599, "massage should start at 10 min, is ${bed.secondsLeft} s")
        waitFor("quedan 10 min") { rule.tagText("massage_timer_left") == "quedan 10 min" }
        rule.tap(BedCommand.MASSAGE_TIMER)
        waitFor("quedan 20 min") { rule.tagText("massage_timer_left") == "quedan 20 min" }
        rule.tap(BedCommand.MASSAGE_TIMER)
        waitFor("quedan 30 min") { rule.tagText("massage_timer_left") == "quedan 30 min" }
        rule.tap(BedCommand.MASSAGE_TIMER)
        waitFor("massage off in the bed") { !bed.massageOn }
        waitFor("no minutes shown") { rule.tagText("massage_timer_left").isEmpty() }
    }
}
