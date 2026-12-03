package dev.santi.bed.sim

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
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

    /** Two real fingers: one keeps holding Subir cabeza while the other presses PARAR. */
    @Test
    fun `AC-35 AC-43 PARAR while a motor key is held stops the motor`() {
        val touch = SystemTouch(rule)
        touch.down("key_HEAD_UP", id = 0)
        touch.keep(1_000)
        assertPararStops(touch) {
            touch.down("key_STOP_ALL", id = 1)
            Thread.sleep(60)
            touch.up(id = 1)
        }
        // PARAR ends the hold: STOP <= 100 ms after the finger touched it, no HEAD_UP after (spec 011, AC-43).
        val pararAt = touch.lastDownAt
        touch.keep(800) // the first finger is still down
        val frames = framesBetween(pararAt, now())
        val stop = frames.indexOfFirst { it.name == "STOP" }
        assertTrue(stop >= 0 && frames[stop].t - pararAt <= 100, "STOP ${frames.getOrNull(stop)?.let { it.t - pararAt }} ms after PARAR was touched")
        assertTrue(frames.drop(stop + 1).none { it.name == "HEAD_UP" }, "HEAD_UP kept coming after PARAR")
        touch.up(id = 0)
    }

    @Test
    fun `AC-35 PARAR during a preset sends STOP - Q1 asks if the real bed stops a preset`() {
        rule.tap(BedCommand.ZERO_G)
        Thread.sleep(1_000)
        assertPararStops()
    }

    /**
     * Presses PARAR (or runs [press], which must touch PARAR with [touch]) and checks STOP then ALL_MASSAGE_OFF
     * reach the bed within 150 ms [assumption: warns only] of the finger touching PARAR. v0.1.45 timed from before looking the key up on
     * screen (which waits for the screen to settle while massage updates arrive) and saw 152 ms.
     */
    private fun assertPararStops(touch: SystemTouch = SystemTouch(rule), press: (() -> Unit)? = null) {
        val before = now()
        if (press == null) touch.tap("key_STOP_ALL") else press()
        val t = touch.lastDownAt
        waitFor("STOP + ALL_MASSAGE_OFF", 500) {
            val names = framesBetween(t, now()).map { it.name }
            "STOP" in names && "ALL_MASSAGE_OFF" in names
        }
        val first = framesBetween(t, now()).first { it.name == "STOP" }
        Proof.warn(first.t - t < 150, "STOP ${first.t - t} ms after the finger touched PARAR (${t - before} ms to find and touch it)")
    }

    @Test
    fun `B3 AC-33 the lounge preset reads Lounge`() {
        rule.onNodeWithText("Lounge").assertIsDisplayed()
    }
}
