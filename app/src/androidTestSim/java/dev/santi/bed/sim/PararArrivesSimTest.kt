package dev.santi.bed.sim

import android.os.SystemClock
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import bed.core.BedCommand
import dev.santi.bed.MainActivity
import dev.santi.bed.R
import dev.santi.bed.ble.Links
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/** Spec 019 on the phone, simulated bed only: PARAR with no link, with a busy one, massage and the third finger. */
class PararArrivesSimTest {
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
        Links.busyFor(0)
        Links.stallNextWriteMs = 0
        touch.liftAll()
        runCatching { rule.connected(); rule.resetBed() }
    }

    private fun notice() = rule.onAllNodes(
        SemanticsMatcher.expectValue(SemanticsProperties.TestTag, "parar_not_arrived"), useUnmergedTree = true,
    ).fetchSemanticsNodes().isNotEmpty()

    private fun isConnected() = rule.tagText("status_chip") == rule.activity.getString(R.string.status_connected)

    private fun names(from: Long) = framesBetween(from, now()).map { it.name }

    /** A preset with at least 35 of 100 to travel (about 9 s in the sim), seen moving. */
    private fun startPreset() {
        val key = if (bed.head < 35) BedCommand.TV_PC else BedCommand.FLAT
        val was = bed.head
        rule.tap(key)
        waitFor("the preset travels") { kotlin.math.abs(bed.head - was) > 1 }
    }

    private fun assertStill(what: String) {
        val at = bed.head
        Thread.sleep(1_500)
        assertEquals(at, bed.head, 0.01, what)
    }

    /** Drops the link and waits until the app knows. */
    private fun drop(ms: Long): Long {
        val at = now()
        Links.dropLink(ms)
        waitFor("the link is down", 1_000) { !isConnected() }
        return at
    }

    @Test
    fun `H-5 AC-89 PARAR with no link is told at once and sent first on reconnecting`() {
        startPreset()
        val parar = touch.center("key_STOP_ALL")
        val at = drop(3_000)
        val t = now()
        touch.downAt(parar, retry = false)
        touch.up()
        waitFor("the screen says PARAR did not arrive", 1_000) { notice() }
        Proof.note("parar-arrives: notice seen ${now() - t} ms after the touch")
        waitFor("the link is back", 5_000) { isConnected() }
        waitFor("PARAR reaches the bed") { names(at).count { it == "STOP" } >= 2 }
        assertEquals(listOf("STOP", "ALL_MASSAGE_OFF", "STOP"), names(at).take(3), "the first frames after reconnecting")
        assertStill("the preset must have stopped")
        waitFor("the notice goes") { !notice() }
    }

    @Test
    fun `H-9 AC-91 PARAR older than 10 s is never sent`() {
        val at = drop(12_000)
        touch.tap("key_STOP_ALL")
        waitFor("the link is back", 15_000) { isConnected() }
        Thread.sleep(1_500)
        assertTrue(names(at).none { it == "ALL_MASSAGE_OFF" || it == "STOP" }, "sent: ${names(at)}")
        assertTrue(notice(), "the notice stays")
        rule.tap(BedCommand.LIGHT)
        waitFor("a key that goes out removes the notice") { !notice() }
    }

    @Test
    fun `H-6 AC-93 PARAR insists with Bluetooth busy and nothing else goes out first`() {
        startPreset()
        val at = now()
        Links.busyFor(2_500)
        touch.tap("key_STOP_ALL")
        waitFor("PARAR reaches the bed", 5_000) { names(at).count { it == "STOP" } >= 2 }
        assertEquals(listOf("STOP", "ALL_MASSAGE_OFF", "STOP"), names(at).take(3))
        assertStill("the preset must have stopped")
        assertFalse(notice(), "it did arrive")
    }

    @Test
    fun `H-6 AC-93 Bluetooth busy for more than 10 s is told`() {
        val at = now()
        Links.busyFor(13_000)
        touch.tap("key_STOP_ALL")
        waitFor("the screen says PARAR did not arrive", 12_000) { notice() }
        Thread.sleep(3_500)
        assertTrue("ALL_MASSAGE_OFF" !in names(at), "sent: ${names(at)}")
        touch.tap("key_STOP_ALL")
        waitFor("a PARAR that arrives removes the notice") { !notice() }
    }

    /** The tapped light's write blocks the BLE thread; [touches] then pile up behind it. */
    private fun piledUp(touches: () -> Unit): Long {
        val light = touch.center("key_LIGHT")
        val from = now()
        Links.stallNextWriteMs = STALL_MS
        touch.downAt(light)
        touch.up()
        waitFor("a write stalls", 2_500) { Links.stallNextWriteMs == 0L }
        val at = now()
        touches()
        val took = now() - at
        if (took >= STALL_MS - 50) fail("TOOL: the touches took $took ms, longer than the stall; the case was not tested")
        return from
    }

    @Test
    fun `H-8 AC-95 a massage key waiting when PARAR is touched does not turn massage on`() {
        val key = touch.center("key_MASSAGE_TOGGLE")
        val parar = touch.center("key_STOP_ALL")
        val from = piledUp {
            touch.downAt(key, retry = false)
            touch.up()
            touch.downAt(parar, retry = false)
            touch.up()
        }
        waitFor("PARAR reaches the bed") { "ALL_MASSAGE_OFF" in names(from) }
        Thread.sleep(1_500)
        assertTrue(names(from).none { it.startsWith("MASSAGE_") }, "sent: ${names(from)}")
        assertFalse(bed.massageOn)
        rule.tap(BedCommand.MASSAGE_TOGGLE)
        waitFor("a new touch turns massage on") { bed.massageOn }
    }

    @Test
    fun `H-7 AC-94 a third finger with Bluetooth busy never moves the bed`() {
        val rest = touch.center("pos_head")
        val rest2 = touch.center("pos_foot")
        val key = touch.center("key_TILT_UP")
        val tilt = bed.tilt
        piledUp {
            touch.downAt(rest, id = 0, retry = false)
            touch.downAt(rest2, id = 1, retry = false)
            touch.downAt(key, id = 2, retry = false)
            touch.up(1)
        }
        touch.keep(2_500)
        touch.liftAll()
        assertEquals(tilt, bed.tilt, 0.01, "the third finger moved the bed")
        touch.hold("key_TILT_UP", 1_000)
        assertTrue(bed.tilt > tilt, "a new touch must work")
    }

    @Test
    fun `AC-96 the faults work over adb`() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()) // its shell is adb's
        device.executeShellCommand("$FAULT --el drop_ms 2000")
        waitFor("the link drops", 2_000) { !isConnected() }
        waitFor("the link is back", 5_000) { isConnected() }
        device.executeShellCommand("$FAULT --el busy_ms 1500")
        waitFor("Bluetooth is busy", 2_000) { Links.busyUntil > SystemClock.uptimeMillis() }
    }

    private companion object {
        const val STALL_MS = 1_500L // [assumption] long enough for the injected touches; piledUp() checks it each time
        const val FAULT = "am broadcast -a dev.santi.bed.sim.FAULT -p dev.santi.bed.sim"
    }
}
