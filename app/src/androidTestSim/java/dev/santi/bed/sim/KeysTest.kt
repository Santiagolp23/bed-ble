package dev.santi.bed.sim

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import bed.core.BedCommand
import bed.core.Kind
import dev.santi.bed.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertTrue

/** AC-33 / AC-35 on the phone: every key reaches the bed, PARAR works in every state, Lounge is there. */
class KeysTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setUp() {
        rule.connected()
        rule.resetBed()
    }

    @Test
    fun `AC-35 every tap key sends its frame to the bed`() {
        val tapKeys = BedCommand.entries.filter { it.kind == Kind.ONESHOT }
        for (cmd in tapKeys) {
            val t = now()
            rule.tap(cmd)
            waitFor("${cmd.name} reaches the bed", 1_000) { framesBetween(t, now()).any { it.name == cmd.name } }
            Thread.sleep(300)
            if (cmd.name.startsWith("MASSAGE_") || cmd in setOf(BedCommand.FLAT, BedCommand.ZERO_G, BedCommand.LOUNGE,
                    BedCommand.TV_PC, BedCommand.ANTI_SNORE, BedCommand.MEMORY)) rule.resetBed()
        }
    }

    @Test
    fun `AC-35 PARAR when idle sends STOP and massage off`() = assertPararStops()

    @Test
    fun `AC-35 PARAR during massage turns it off`() {
        rule.startMassage()
        assertPararStops()
        waitFor("massage off") { !bed.massageOn }
    }

    @Test
    fun `AC-35 PARAR while a motor key is held stops the motor`() {
        rule.onNodeWithTag("key_HEAD_UP").performTouchInput { down(0, center) }
        Thread.sleep(1_000)
        assertPararStops { rule.onNodeWithTag("key_STOP_ALL").performTouchInput { down(1, center); up(1) } }
        val t = now()
        Thread.sleep(800)
        assertTrue(framesBetween(t, now()).none { it.name == "HEAD_UP" }, "HEAD_UP kept coming after PARAR")
        rule.onNodeWithTag("key_HEAD_UP").performTouchInput { up(0) }
    }

    @Test
    fun `AC-35 PARAR during a preset sends STOP - Q1 asks if the real bed stops a preset`() {
        rule.tap(BedCommand.ZERO_G)
        Thread.sleep(1_000)
        assertPararStops()
    }

    /** Presses PARAR (or runs [press]) and checks STOP then ALL_MASSAGE_OFF reach the bed within 150 ms. */
    private fun assertPararStops(press: (() -> Unit)? = null) {
        val t = now()
        if (press == null) rule.tapTag("key_STOP_ALL") else press()
        waitFor("STOP + ALL_MASSAGE_OFF", 500) {
            val names = framesBetween(t, now()).map { it.name }
            "STOP" in names && "ALL_MASSAGE_OFF" in names
        }
        val first = framesBetween(t, now()).first { it.name == "STOP" }
        assertTrue(first.t - t < 150, "STOP ${first.t - t} ms after PARAR")
    }

    @Test
    fun `B3 AC-33 the lounge preset reads Lounge`() {
        rule.onNodeWithText("Lounge").assertIsDisplayed()
    }
}
