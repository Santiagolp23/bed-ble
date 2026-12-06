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
import kotlin.test.fail

/**
 * Spec 011 AC-50 (and AC-48 on the phone): a hold cut short stops at once. Pass = STOP <= 100 ms after the first event
 * of the cut that reached the window, 0 HEAD_UP frames after it, a `BedUi cancel=HEAD_UP` line [threshold source:
 * ha-adjustable-bed smartbed.md "Release" 100 ms, owner decision 2026-12-02].
 *
 * c1b (round 3): the hub's `input motionevent DOWN` + `input tap` + `input motionevent UP` is not a stream a finger can
 * make: all three inject on device -1, so the tap's DOWN comes while pointer 0 is down and Android drops it before any
 * window (hub v0.1.64, InputDispatcher "Inconsistent event"). A real second finger arrives as ACTION_POINTER_DOWN, so
 * c1b now injects exactly that, as one coherent gesture (one downTime, one device). Every round runs and reports;
 * a rejected injection fails as TOOL, never as an app result.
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

    /** One round: the latency and frames after, or what went wrong (TOOL or app). */
    private data class Round(val latency: Long? = null, val framesAfter: Int = 0, val problem: String? = null)

    /** `BedUi cancel=HEAD_UP why=… t=<event time> seen=<when the app saw it>` lines with an event time >= [since]. */
    private fun cuts(since: Long): List<Cut> =
        device.executeShellCommand("logcat -d -v raw -s BedUi:I").lines().mapNotNull { line ->
            val m = Regex("""cancel=HEAD_UP why=(\S+) t=(\d+) seen=(\d+)""").find(line) ?: return@mapNotNull null
            Cut(m.groupValues[1], m.groupValues[2].toLong(), m.groupValues[3].toLong())
        }.filter { it.t >= since }

    /**
     * Judges one cut hold: started at [holdAt], cut injected just after [endAt], the app knew by [lastEndAt].
     * Android's rejections since [injectSince] (wall clock) turn the round into TOOL. Messages list the frames seen,
     * in ms from [endAt], so a failure says what happened instead of a bare timeout.
     */
    private fun judge(what: String, holdAt: Long, endAt: Long, lastEndAt: Long, injectSince: Long): Round {
        val deadline = endAt + WINDOW_MS
        while (now() < deadline && framesBetween(endAt, now()).none { it.name == "STOP" }) Thread.sleep(20)
        Thread.sleep(800)
        val frames = framesBetween(holdAt, now())
        val rejected = InjectGuard.rejections(injectSince)
        if (rejected.isNotEmpty()) return Round(problem = InjectGuard.toolMessage(what, rejected))
        val seen = frames.takeLast(20).joinToString(" ") { "${it.name}@${it.t - endAt}" }
        val cut = cuts(holdAt).firstOrNull()
            ?: return Round(problem = "$what: no 'BedUi cancel=HEAD_UP' line (the app never saw the cut); frames (ms from the cut): $seen")
        val stop = frames.firstOrNull { it.name == "STOP" && it.t >= cut.t }
            ?: return Round(problem = "$what: cut seen ($cut) but no STOP after it; frames (ms from the cut): $seen")
        if (cut.t > lastEndAt) return Round(problem = "$what: the cut was seen only after the last end ($cut, last end $lastEndAt); frames: $seen")
        val inDelivery = frames.count { it.name == "HEAD_UP" && it.t in cut.t..cut.seen }
        if (inDelivery > 0) Proof.note("$what: $inDelivery HEAD_UP frame(s) while the cut was being delivered ($cut)")
        Proof.note("$what: why=${cut.why} STOP ${stop.t - cut.t} ms after the cut; frames (ms from the cut): $seen")
        return Round(stop.t - cut.t, frames.count { it.name == "HEAD_UP" && it.t > cut.seen })
    }

    /** Runs every round even if one fails (cleaning up after it), then reports all of them. */
    private fun rounds(what: String, extra: String = "", round: (Int, SystemTouch) -> Round) {
        val results = (0 until ROUNDS).map { i ->
            val touch = SystemTouch(rule)
            val r = runCatching { round(i, touch) }.getOrElse { Round(problem = "$what #$i: ${it.message}") }
            touch.liftAll()
            if (r.problem != null) { Proof.note("FAIL ${r.problem}"); runCatching { rule.resetBed() } }
            Thread.sleep(300)
            r
        }
        val problems = results.mapNotNull { it.problem }
        if (problems.isNotEmpty()) fail("${problems.size} of $ROUNDS round(s) failed:\n" + problems.joinToString("\n"))
        Proof.measure(what, results.mapNotNull { it.latency }, results.sumOf { it.framesAfter }, LIMIT_MS, extra)
    }

    @Test
    fun `AC-50 AC-48 hub c1b as a real second finger - hold Subir cabeza then a second finger on PARAR stops at its down`() =
        rounds("c1b-cut->STOP", "[c1b: pointer 0 on Subir cabeza, ACTION_POINTER_DOWN pointer 1 on PARAR]") { i, touch ->
            val since = InjectGuard.mark()
            val holdAt = now()
            touch.down("key_HEAD_UP", id = 0)
            waitFor("c1b #$i: HEAD_UP reaches the bed", 1_500) { framesBetween(holdAt, now()).any { it.name == "HEAD_UP" } }
            touch.keep(1_500)
            val endAt = now()
            touch.downAt(touch.center("key_STOP_ALL"), id = 1, retry = false)
            val knownAt = now()
            touch.keep(500)
            touch.up(id = 1)
            touch.keep(300)
            touch.up(id = 0)
            judge("c1b #$i", holdAt, endAt, knownAt, since)
        }

    @Test
    fun `AC-50 AC-48 ACTION_CANCEL mid-hold stops at once`() =
        rounds("cancel->STOP") { i, touch ->
            val since = InjectGuard.mark()
            val holdAt = now()
            touch.down("key_HEAD_UP")
            touch.keep(700L + i * 230)
            val (endAt, knownAt) = touch.cancelTimed()
            judge("cancel #$i", holdAt, endAt, knownAt, since)
        }

    @Test
    fun `AC-50 AC-48 a second finger on a caption mid-hold stops at once`() {
        val caption = rule.activity.getString(R.string.col_tilt)
        rounds("second-finger->STOP") { i, touch ->
            val b = rule.onNodeWithText(caption).fetchSemanticsNode().boundsInWindow
            val loc = IntArray(2).also { rule.activity.window.decorView.getLocationOnScreen(it) }
            val since = InjectGuard.mark()
            val holdAt = now()
            touch.down("key_HEAD_UP", id = 0)
            touch.keep(600L + i * 170)
            val endAt = now()
            touch.downAt((loc[0] + b.center.x) to (loc[1] + b.center.y), id = 1, retry = false)
            val knownAt = now()
            touch.up(id = 1)
            touch.up(id = 0)
            judge("second finger #$i", holdAt, endAt, knownAt, since)
        }
    }

    private companion object {
        const val ROUNDS = 3 // AC-50: n >= 3 each
        const val LIMIT_MS = 100L // owner decision 2026-12-02, sourced above
        const val WINDOW_MS = 1_500L // how long to wait for a STOP after the cut before judging [assumption]
    }
}
