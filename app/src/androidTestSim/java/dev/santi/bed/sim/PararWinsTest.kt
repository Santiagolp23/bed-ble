package dev.santi.bed.sim

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import bed.core.BedCommand
import dev.santi.bed.MainActivity
import dev.santi.bed.ble.Links
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Spec 017 AC-78: PARAR always wins, with real Android touches on the phone. Simulated bed only. The BLE thread is
 * blocked by a stalled write (tapping the light), so the key or preset and PARAR pile up behind it, as in hazard H-1.
 */
class PararWinsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private lateinit var touch: SystemTouch

    @Before
    fun setUp() {
        rule.connected()
        rule.resetBed()
        touch = SystemTouch(rule)
    }

    @After
    fun tearDown() {
        Links.stallNextWriteMs = 0
        touch.liftAll()
        runCatching { rule.resetBed() }
    }

    private val presets = setOf("FLAT", "ZERO_G", "LOUNGE", "TV_PC", "ANTI_SNORE", "MEMORY")

    private fun moving(from: Long) = framesBetween(from, now()).filter {
        it.name in presets || (it.hex.startsWith("0502000000") && it.hex != BedCommand.STOP.hex)
    }.map { "${it.name}@${it.t - from}" }

    /**
     * The tapped light's write (or whichever write comes first) blocks the BLE thread for [STALL_MS]. Key positions are
     * looked up before, so the touches are quick; [piledUp] then fails as TOOL if they were not quick enough.
     */
    private fun stall(): Long {
        val light = touch.center("key_LIGHT")
        Links.stallNextWriteMs = STALL_MS
        touch.downAt(light)
        touch.up()
        waitFor("a write stalls", 2_500) { Links.stallNextWriteMs == 0L }
        return now()
    }

    private fun piledUp(stalledAt: Long) {
        val took = now() - stalledAt
        if (took >= STALL_MS - 50) fail("TOOL: the touches took $took ms, longer than the stall; the case was not tested")
        Proof.note("parar-wins: key and PARAR touched $took ms into a $STALL_MS ms stall")
    }

    private fun pararWentOut(from: Long) =
        waitFor("PARAR reaches the bed") { framesBetween(from, now()).any { it.name == "ALL_MASSAGE_OFF" } }

    @Test
    fun `AC-78 AC-74 a motor key queued before PARAR never moves the bed`() {
        val key = touch.center("key_HEAD_UP")
        val parar = touch.center("key_STOP_ALL")
        val from = now()
        val at = stall()
        touch.downAt(key, id = 0, retry = false)
        touch.downAt(parar, id = 1, retry = false)
        piledUp(at)
        touch.keep(2_500) // both fingers stay down
        pararWentOut(from)
        assertEquals(emptyList(), moving(from), "moved after PARAR")
        touch.up(1)
        touch.keep(500)
        touch.up(0)
        Thread.sleep(500)
        assertEquals(emptyList(), moving(from), "moved after lifting")
        touch.hold("key_HEAD_UP", 700)
        assertTrue(moving(from).isNotEmpty(), "a new touch after PARAR must work")
    }

    @Test
    fun `AC-78 AC-74 a preset queued before PARAR never moves the bed`() {
        val flat = touch.center("key_FLAT")
        val parar = touch.center("key_STOP_ALL")
        val from = now()
        val at = stall()
        touch.downAt(flat, retry = false)
        touch.up()
        touch.downAt(parar, retry = false)
        piledUp(at)
        touch.up()
        Thread.sleep(2_000)
        pararWentOut(from)
        assertEquals(emptyList(), moving(from), "moved after PARAR")
    }

    @Test
    fun `AC-78 AC-75 a preset under a finger when PARAR is touched does not start on lift`() {
        val from = now()
        touch.down("key_FLAT", id = 0)
        touch.downAt(touch.center("key_STOP_ALL"), id = 1, retry = false)
        touch.keep(200)
        touch.up(1)
        touch.up(0)
        Thread.sleep(1_000)
        pararWentOut(from)
        assertEquals(emptyList(), moving(from), "moved after PARAR")
        touch.tap("key_FLAT")
        waitFor("a new tap on the preset works") { "FLAT" in framesBetween(from, now()).map { it.name } }
    }

    @Test
    fun `AC-78 AC-75 a finger left on a key through a reconnection does nothing`() {
        touch.down("key_HEAD_UP")
        touch.keep(700)
        assertTrue(framesBetween(now() - 700, now()).any { it.name == "HEAD_UP" }, "the hold never started")
        Links.dropLink(800)
        Thread.sleep(150) // the BLE thread drops it
        val from = now()
        touch.keep(2_500)
        touch.up()
        rule.connected()
        Thread.sleep(300)
        assertEquals(emptyList(), moving(from), "moved after the reconnection without a new touch")
        touch.hold("key_HEAD_UP", 700)
        assertTrue(moving(from).isNotEmpty(), "a new touch after reconnecting must work")
    }

    private companion object {
        const val STALL_MS = 1_000L // [assumption] long enough for four injected touches; piledUp() checks it each time
    }
}
