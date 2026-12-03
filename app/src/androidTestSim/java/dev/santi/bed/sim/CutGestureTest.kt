package dev.santi.bed.sim

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import dev.santi.bed.MainActivity
import dev.santi.bed.R
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Spec 011 round 2, AC-50 (and AC-48 on the phone). Hub v0.1.59 c1b, with the hub's own commands: `input motionevent
 * DOWN` on Subir cabeza, 1.5 s, `input tap` on PARAR, 1 s, `input motionevent UP`. v0.1.59 sent HEAD_UP for 58 s with
 * no finger on screen. Now: STOP <= 100 ms after the first event of the cut that reached the window, no HEAD_UP after
 * the app saw it, and a `BedUi cancel=HEAD_UP` line [threshold source: ha-adjustable-bed smartbed.md "Release" 100 ms,
 * owner decision 2026-12-02]. Also Android's ACTION_CANCEL and a second finger on a caption, mid-hold.
 */
class CutGestureTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Before
    fun setUp() {
        rule.connected()
        rule.resetBed()
    }

    /** Whatever happens, no finger is left down for the next test. */
    @After
    fun lift() {
        runCatching { rule.resetBed() }
    }

    private data class Cut(val why: String, val t: Long, val seen: Long)

    /** `BedUi cancel=HEAD_UP why=… t=<event time> seen=<when the app saw it>` lines with an event time >= [since]. */
    private fun cuts(since: Long): List<Cut> =
        device.executeShellCommand("logcat -d -v raw -s BedUi:I").lines().mapNotNull { line ->
            val m = Regex("""cancel=HEAD_UP why=(\S+) t=(\d+) seen=(\d+)""").find(line) ?: return@mapNotNull null
            Cut(m.groupValues[1], m.groupValues[2].toLong(), m.groupValues[3].toLong())
        }.filter { it.t >= since }

    /** Checks one cut hold that started at [holdAt]; [lastEndAt] = latest time the end could have reached the app. */
    private fun check(what: String, holdAt: Long, lastEndAt: Long, latencies: MutableList<Long>): Int {
        waitFor("$what: STOP", 1_500) { framesBetween(holdAt, now()).any { it.name == "STOP" } }
        Thread.sleep(800)
        val cut = cuts(holdAt).firstOrNull() ?: fail("$what: no 'BedUi cancel=HEAD_UP' line (the app never saw the cut)")
        val frames = framesBetween(holdAt, now())
        val stop = frames.firstOrNull { it.name == "STOP" && it.t >= cut.t } ?: fail("$what: no STOP after the cut at ${cut.t}")
        latencies += stop.t - cut.t
        assertTrue(cut.t <= lastEndAt, "$what: the cut was seen only after the last end ($cut, last end $lastEndAt)")
        val inDelivery = frames.count { it.name == "HEAD_UP" && it.t in cut.t..cut.seen }
        if (inDelivery > 0) Proof.note("$what: $inDelivery HEAD_UP frame(s) while the cut was being delivered ($cut)")
        return frames.count { it.name == "HEAD_UP" && it.t > cut.seen }
    }

    @Test
    fun `AC-50 AC-48 hub c1b - adb input DOWN then input tap PARAR then UP stops at the tap`() {
        val latencies = mutableListOf<Long>()
        var after = 0
        val touch = SystemTouch(rule)
        repeat(ROUNDS) { i ->
            val (hx, hy) = touch.center("key_HEAD_UP")
            val (px, py) = touch.center("key_STOP_ALL")
            val holdAt = now()
            device.executeShellCommand("input motionevent DOWN ${hx.toInt()} ${hy.toInt()}")
            waitFor("c1b #$i: HEAD_UP reaches the bed", 1_500) { framesBetween(holdAt, now()).any { it.name == "HEAD_UP" } }
            Thread.sleep(1_500)
            device.executeShellCommand("input tap ${px.toInt()} ${py.toInt()}")
            Thread.sleep(1_000)
            device.executeShellCommand("input motionevent UP ${hx.toInt()} ${hy.toInt()}")
            after += check("c1b #$i", holdAt, lastEndAt = now(), latencies)
            Thread.sleep(500)
        }
        Proof.measure("c1b-cut->STOP", latencies, after, LIMIT_MS, "[hub c1b sequence with adb input]")
    }

    @Test
    fun `AC-50 AC-48 ACTION_CANCEL mid-hold stops at once`() {
        val latencies = mutableListOf<Long>()
        var after = 0
        repeat(ROUNDS) { i ->
            val touch = SystemTouch(rule)
            val holdAt = now()
            touch.down("key_HEAD_UP")
            touch.keep(700L + i * 230)
            val (_, knownAt) = touch.cancelTimed()
            after += check("cancel #$i", holdAt, knownAt, latencies)
            Thread.sleep(300)
        }
        Proof.measure("cancel->STOP", latencies, after, LIMIT_MS)
    }

    @Test
    fun `AC-50 AC-48 a second finger on a caption mid-hold stops at once`() {
        val latencies = mutableListOf<Long>()
        var after = 0
        val caption = rule.activity.getString(R.string.col_tilt)
        repeat(ROUNDS) { i ->
            val touch = SystemTouch(rule)
            val b = rule.onNodeWithText(caption).fetchSemanticsNode().boundsInWindow
            val loc = IntArray(2).also { rule.activity.window.decorView.getLocationOnScreen(it) }
            val holdAt = now()
            touch.down("key_HEAD_UP", id = 0)
            touch.keep(600L + i * 170)
            touch.downAt((loc[0] + b.center.x) to (loc[1] + b.center.y), id = 1)
            val knownAt = now()
            after += check("second finger #$i", holdAt, knownAt, latencies)
            touch.up(id = 1)
            touch.up(id = 0)
            Thread.sleep(300)
        }
        Proof.measure("second-finger->STOP", latencies, after, LIMIT_MS)
    }

    private companion object {
        const val ROUNDS = 3 // AC-50: n >= 3 each
        const val LIMIT_MS = 100L // owner decision 2026-12-02, sourced above
    }
}
