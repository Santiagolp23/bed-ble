package dev.santi.bed.sim

import android.content.Intent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import bed.core.BedCommand
import bed.core.BedCommand.FOOT_DOWN
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.TILT_UP
import bed.core.FakeBed
import dev.santi.bed.MainActivity
import dev.santi.bed.ble.Links
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Spec 024 AC-131 (H-12) on the phone, simulated bed only: Bluetooth busy (`Links.busyFor`, the adb `busy_ms` fault) set right
 * after a motor frame, then a hold ends. Pass: the bed gets STOP <= 100 ms after the link is usable again
 * (max of `Links.busyUntil` and `Links.readyAt`) and 0 motor frames from the end on, also while fingers stay down
 * [source: https://github.com/kristofferR/ha-adjustable-bed/blob/main/docs/beds/smartbed.md , "Release" = 100 ms; spec 011].
 * Touches are one coherent gesture per hold ([SystemTouch]); a rejected injection fails as TOOL ([InjectGuard]).
 */
class ReleaseStopSimTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Before
    fun setUp() {
        rule.connected()
        rule.resetBed()
    }

    @After
    fun tearDown() {
        Links.busyFor(0)
        SystemTouch(rule).liftAll()
        runCatching { rule.connected(); rule.resetBed() }
    }

    private data class Round(val latency: Long? = null, val framesAfter: Int = 0, val problem: String? = null)

    /** Motor byte of a frame the bed got (0 = STOP), or null for anything else (presets, queries, massage). */
    private fun bits(f: FakeBed.Frame): Int? {
        val h = f.hex.lowercase()
        if (h.length != 14 || !h.startsWith("0502000000") || !h.endsWith("00")) return null
        return h.substring(10, 12).toInt(16).takeIf { it and 0x3f.inv() == 0 }
    }

    private fun isMotor(f: FakeBed.Frame) = (bits(f) ?: 0) != 0

    private fun motorFrames(from: Long, to: Long = now()) = framesBetween(from, to).filter(::isMotor)

    private fun tag(cmd: BedCommand) = "key_${cmd.name}"

    private fun notice() = rule.onAllNodes(
        SemanticsMatcher.expectValue(SemanticsProperties.TestTag, "stop_not_sent"), useUnmergedTree = true,
    ).fetchSemanticsNodes().isNotEmpty()

    /**
     * Waits for the next motor frame, then makes Bluetooth busy for [ms]: an end right after this falls before the next
     * 300 ms tick, so it is that end's own STOP that meets the busy link. Returns `Links.busyUntil`.
     */
    private fun busyAfterNextFrame(ms: Long): Long {
        val from = now()
        val end = from + 1_000
        while (now() < end && motorFrames(from).isEmpty()) Thread.sleep(5)
        if (motorFrames(from).isEmpty()) fail("no motor frame within 1 s: the hold never started")
        Links.busyFor(ms)
        return Links.busyUntil
    }

    /**
     * Judges one end at [endAt] with Bluetooth busy until [busyUntil]: waits for the STOP, keeps the fingers down
     * [FINGERS_STAY_MS] more (they must not move the bed), then [lift]s them. Frames in messages are in ms from the end.
     */
    private fun judge(what: String, endAt: Long, busyUntil: Long, since: Long, lift: () -> Unit = {}): Round {
        val deadline = maxOf(busyUntil, now()) + WAIT_MS
        while (now() < deadline && framesBetween(endAt, now()).none { it.name == "STOP" }) Thread.sleep(10)
        Thread.sleep(FINGERS_STAY_MS)
        lift()
        Thread.sleep(500)
        val readyAt = Links.readyAt
        val frames = framesBetween(endAt, now())
        val seen = frames.take(12).joinToString(" ") { "${it.name}@${it.t - endAt}" }
        val rejected = InjectGuard.rejections(since)
        if (rejected.isNotEmpty()) return Round(problem = InjectGuard.toolMessage(what, rejected))
        val stop = frames.firstOrNull { it.name == "STOP" }
            ?: return Round(problem = "$what: no STOP after the end (busy until +${busyUntil - endAt} ms); frames: $seen")
        val usable = maxOf(busyUntil, readyAt)
        Proof.note("$what: STOP ${stop.t - usable} ms after the link was usable (busy until +${busyUntil - endAt}, " +
            "ready at +${readyAt - endAt}); frames: $seen")
        return Round(stop.t - usable, frames.count(::isMotor))
    }

    /** Runs every round even if one fails (cleaning up after it), then reports all of them and logs one MEASURE line. */
    private fun rounds(what: String, n: Int, extra: String, round: (Int, SystemTouch) -> Round) {
        val results = (0 until n).map { i ->
            val touch = SystemTouch(rule)
            val r = runCatching { round(i, touch) }.getOrElse { Round(problem = "$what #$i: ${it.message}") }
            touch.liftAll()
            Links.busyFor(0)
            if (r.problem != null) {
                Proof.note("FAIL ${r.problem}")
                runCatching { rule.connected(); rule.resetBed() }
            }
            Thread.sleep(300)
            r
        }
        val problems = results.mapNotNull { it.problem }
        if (problems.isNotEmpty()) fail("${problems.size} of $n round(s) failed:\n" + problems.joinToString("\n"))
        Proof.measure("busy-$what->STOP", results.mapNotNull { it.latency }, results.sumOf { it.framesAfter }, LIMIT_MS, extra)
    }

    /** Subir cabeza (finger 0), then Bajar pies as a second finger: no shared bits, so each key's frame is visible. */
    private fun twoKeys(touch: SystemTouch) {
        touch.down(tag(HEAD_UP), id = 0)
        touch.keep(300)
        touch.downAt(touch.center(tag(FOOT_DOWN)), id = 1, retry = false)
        touch.keep(400)
    }

    @Test
    fun `H-12 AC-131 AC-127 release with Bluetooth busy - STOP within 100 ms of the link freeing`() =
        rounds("release", ROUNDS, "[Subir cabeza lifted]") { i, touch ->
            val since = InjectGuard.mark()
            touch.down(tag(HEAD_UP))
            touch.keep(400L + i * 170)
            val busyUntil = busyAfterNextFrame(BUSY_MS)
            val endAt = now()
            touch.up()
            judge("release #$i", endAt, busyUntil, since)
        }

    @Test
    fun `H-12 AC-131 AC-127 two keys held and one lifted with Bluetooth busy - the other never moves again`() =
        rounds("multi-release-one", ROUNDS, "[Bajar pies lifted, Subir cabeza stays down]") { i, touch ->
            val since = InjectGuard.mark()
            twoKeys(touch)
            val busyUntil = busyAfterNextFrame(BUSY_MS)
            val endAt = now()
            touch.up(1)
            judge("multi-release-one #$i", endAt, busyUntil, since) { touch.up(0) }
        }

    @Test
    fun `H-12 AC-131 AC-127 two keys held and one lifted then the last lifted with Bluetooth busy`() =
        rounds("multi-release-last", ROUNDS, "[Bajar pies lifted with a free link, then Subir cabeza]") { i, touch ->
            val since = InjectGuard.mark()
            twoKeys(touch)
            touch.up(1)
            touch.keep(400)
            val busyUntil = busyAfterNextFrame(BUSY_MS)
            val endAt = now()
            touch.up(0)
            judge("multi-release-last #$i", endAt, busyUntil, since)
        }

    @Test
    fun `H-12 AC-131 AC-127 AC-128 a third finger with Bluetooth busy - none of the three moves the bed`() =
        rounds("third-finger", ROUNDS, "[2 keys held, 3rd on Inclinar subir; fingers stay down]") { i, touch ->
            val since = InjectGuard.mark()
            twoKeys(touch)
            val busyUntil = busyAfterNextFrame(BUSY_MS)
            val endAt = now()
            touch.downAt(touch.center(tag(TILT_UP)), id = 2, retry = false)
            judge("third finger #$i", endAt, busyUntil, since) { touch.liftAll() }
        }

    @Test
    fun `H-12 AC-131 AC-127 the 60 s cap with Bluetooth busy`() {
        rounds("cap", 1, "[Subir cabeza held; busy set after the last frame before the cap]") { _, touch ->
            val since = InjectGuard.mark()
            val t0 = now()
            touch.down(tag(HEAD_UP))
            waitFor("HEAD_UP reaches the bed", 1_500) { motorFrames(t0).isNotEmpty() }
            val first = motorFrames(t0).first().t
            // The cap STOP is due 60 s after the first frame; the last tick before it comes 300 ms earlier: busy right after it.
            touch.keep(first + CAP_MS - 1_500 - now())
            while (now() < first + CAP_MS && motorFrames(first + CAP_MS - 500).isEmpty()) touch.keep(10)
            if (motorFrames(first + CAP_MS - 500).isEmpty()) return@rounds Round(problem = "no motor frame in the last 500 ms before the cap")
            Links.busyFor(BUSY_MS)
            val busyUntil = Links.busyUntil
            val endAt = now()
            Proof.note("cap: busy set ${endAt - first} ms after the first frame (cap due at $CAP_MS)")
            if (endAt > first + CAP_MS - 50) return@rounds Round(problem = "TOOL: busy set too late (${endAt - first} ms), the cap case was not tested")
            judge("cap", endAt, busyUntil, since) { touch.liftAll() }
        }
        flat()
    }

    /** Brings the app's task back to the front, as tapping its icon in Recents would. */
    private fun bringBack() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        ctx.startActivity(
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
        )
    }

    /** Busy for [busyMs] right after a frame, Home at once, back after [awayMs] (both well within the 10 s). */
    private fun homeRound(what: String, busyMs: Long, awayMs: Long, touch: SystemTouch): Round {
        val since = InjectGuard.mark()
        touch.down(tag(BedCommand.FOOT_UP))
        touch.keep(700)
        val busyUntil = busyAfterNextFrame(busyMs)
        val endAt = now()
        device.pressHome()
        touch.abandon()
        Thread.sleep(awayMs)
        bringBack()
        rule.connected() // also clears a known pop-up left by Home (spec 015)
        return judge(what, endAt, busyUntil, since)
    }

    @Test
    fun `H-12 AC-131 AC-130 app to the background with Bluetooth busy - STOP first on coming back`() =
        rounds("home", 2, "[Subir pies held, busy, Home, back within 10 s]") { i, touch ->
            if (i == 0) homeRound("home, busy ends while away", busyMs = 1_500, awayMs = 3_000, touch = touch)
            else homeRound("home, busy ends after coming back", busyMs = 5_000, awayMs = 2_000, touch = touch)
        }

    @Test
    fun `H-12 AC-131 AC-129 Bluetooth busy for more than 10 s across a release shows No se pudo parar`() {
        val touch = SystemTouch(rule)
        val since = InjectGuard.mark()
        touch.down(tag(HEAD_UP))
        touch.keep(600)
        val busyUntil = busyAfterNextFrame(13_000)
        val endAt = now()
        touch.up()
        waitFor("the screen says it could not stop", 12_000) { notice() }
        val shownAfter = now() - endAt
        Proof.note("release-stop: 'No se pudo parar' seen $shownAfter ms after the release")
        Proof.warn(shownAfter >= 9_900, "'No se pudo parar' after $shownAfter ms, before the 10 s")
        while (now() < busyUntil + 1_500) Thread.sleep(50)
        InjectGuard.assertAccepted("busy 13 s", since)
        val frames = framesBetween(endAt, now())
        assertTrue(frames.none { it.name == "STOP" }, "STOP tried after its 10 s: ${frames.map { "${it.name}@${it.t - endAt}" }}")
        assertTrue(frames.none(::isMotor), "the bed moved: ${frames.map { it.name }}")
        assertTrue(notice(), "the message stays until something goes out")
        touch.tap("key_STOP_ALL")
        waitFor("a PARAR that goes out removes it") { !notice() }
    }

    /** Back to flat for the next tests (Plana), up to 30 s. */
    private fun flat() {
        rule.tap(BedCommand.FLAT)
        waitFor("flat again", 30_000) { bed.head < 0.5 && bed.foot < 0.5 && bed.tilt < 0.5 }
        Thread.sleep(300)
    }

    private companion object {
        const val ROUNDS = 3 // as AC-50 / AC-61: n >= 3 each
        const val LIMIT_MS = 100L // spec 011 / 024, sourced above
        const val CAP_MS = 60_000L // the hold cap (owner decision 2026-12-01, spec 009)
        const val BUSY_MS = 1_500L // [assumption] long enough for the end to fall inside it; the hub's C1 uses 2000
        const val WAIT_MS = 2_000L // how long to wait for the STOP once the link is free before judging [assumption]
        const val FINGERS_STAY_MS = 600L // fingers still down after the STOP, which must not move the bed [assumption]
    }
}
