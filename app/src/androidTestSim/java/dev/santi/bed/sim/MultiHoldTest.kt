package dev.santi.bed.sim

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import bed.core.BedCommand
import bed.core.BedCommand.BOTH_DOWN
import bed.core.BedCommand.BOTH_UP
import bed.core.BedCommand.FOOT_DOWN
import bed.core.BedCommand.FOOT_UP
import bed.core.BedCommand.HEAD_DOWN
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.TILT_DOWN
import bed.core.BedCommand.TILT_UP
import bed.core.FakeBed
import dev.santi.bed.MainActivity
import dev.santi.bed.R
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.test.fail

/**
 * Spec 013 AC-61 (AC-54..AC-59 on the phone): two motor keys held with two real fingers, injected by [SystemTouch] as
 * one coherent gesture (pointer 0 ACTION_DOWN, pointer 1 ACTION_POINTER_DOWN, ...; never shell `input`). The simulated
 * bed ([FakeBed]) receives the frames and moves its motors. Limits: next frame / STOP <= 100 ms after a lift or cut,
 * 0 frames with the ended key's bits after it [source: ha-adjustable-bed smartbed.md "Release" 100 ms, as spec 011].
 * A rejected injection fails as TOOL ([InjectGuard]), never as an app result.
 */
class MultiHoldTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setUp() {
        rule.connected()
        rule.resetBed()
    }

    /** Motor byte of a frame the bed got (0 = STOP), or null for anything else (presets, queries, massage). */
    private fun bits(f: FakeBed.Frame): Int? {
        val h = f.hex.lowercase()
        if (h.length != 14 || !h.startsWith("0502000000") || !h.endsWith("00")) return null
        return h.substring(10, 12).toInt(16).takeIf { it and 0x3f.inv() == 0 }
    }

    private fun motorFrames(from: Long, to: Long) = framesBetween(from, to).filter { (bits(it) ?: 0) != 0 }

    private fun tag(cmd: BedCommand) = "key_${cmd.name}"

    private fun positions() = Triple(bed.head, bed.foot, bed.tilt)

    /** Raises every motor to about half-way (two keys held: Ambos subir + Inclinar subir), so each pair can move. */
    private fun midway(touch: SystemTouch) {
        touch.down(tag(BOTH_UP), id = 0)
        touch.downAt(touch.center(tag(TILT_UP)), id = 1)
        val end = now() + 20_000
        while (now() < end && (bed.head < 50 || bed.tilt < 50)) touch.keep(200)
        touch.up(1)
        touch.up(0)
        Thread.sleep(500)
    }

    /** Back to flat for the next tests (Plana), up to 30 s. */
    private fun flat() {
        rule.tap(BedCommand.FLAT)
        waitFor("flat again", 30_000) { bed.head < 0.5 && bed.foot < 0.5 && bed.tilt < 0.5 }
        Thread.sleep(300)
    }

    private fun rounds(what: String, list: List<() -> String?>) {
        val problems = list.mapIndexedNotNull { i, round ->
            val p = runCatching { round() }.getOrElse { "$what #$i: ${it.message}" }
            if (p != null) { Proof.note("FAIL $p"); runCatching { SystemTouch(rule).liftAll(); rule.resetBed() } }
            Thread.sleep(300)
            p
        }
        if (problems.isNotEmpty()) fail("${problems.size} of ${list.size} round(s) failed:\n" + problems.joinToString("\n"))
    }

    @Test
    fun `AC-61 AC-54 AC-55 AC-60 every pair of motor keys sends its combined frame and moves the sim bed`() {
        midway(SystemTouch(rule))
        rounds("pair", PAIRS.map { (a, b, want) -> { pair(a, b, want) } })
        flat()
    }

    /** One pair: A alone, then B as a second finger; judged between B's down (+100 ms) and the first lift. */
    private fun pair(a: BedCommand, b: BedCommand, want: Int?): String? {
        val what = "${a.name}+${b.name}"
        val touch = SystemTouch(rule)
        val since = InjectGuard.mark()
        val t0 = now()
        touch.down(tag(a), id = 0)
        waitFor("$what: ${a.name} reaches the bed", 1_500) { framesBetween(t0, now()).any { bits(it) != null && bits(it) != 0 } }
        touch.keep(300)
        val bAt = now()
        touch.downAt(touch.center(tag(b)), id = 1, retry = false)
        touch.keep(150)
        val p0 = positions()
        val from = now()
        touch.keep(700)
        val p1 = positions()
        val to = now()
        touch.up(1)
        touch.up(0)
        Thread.sleep(400)
        InjectGuard.rejections(since).takeIf { it.isNotEmpty() }?.let { return InjectGuard.toolMessage(what, it) }
        val seen = framesBetween(bAt, to).map { "%02x".format(bits(it) ?: 0xff) + "@" + (it.t - bAt) }
        val judged = framesBetween(bAt + LIMIT_MS, to).mapNotNull(::bits)
        if (want == null) {
            if (judged.any { it != 0 }) return "$what: opposite keys, but motor frames went out: $seen"
        } else {
            if (judged.isEmpty()) return "$what: no frame while both were held: $seen"
            if (judged.any { it != want }) return "$what: want %02x every frame, got $seen".format(want)
        }
        val moved = listOf(p1.first - p0.first, p1.second - p0.second, p1.third - p0.third)
        val dirs = listOf(0x01 to 0x02, 0x04 to 0x08, 0x10 to 0x20).map { (up, down) ->
            val w = want ?: 0
            if (w and up != 0) 1 else if (w and down != 0) -1 else 0
        }
        Proof.note("pair $what frames=$seen moved head/foot/tilt=$moved")
        for ((i, d) in dirs.withIndex()) {
            val m = moved[i]
            val ok = when (d) { 1 -> m > MIN_MOVE; -1 -> m < -MIN_MOVE; else -> kotlin.math.abs(m) < STILL }
            if (!ok) return "$what: sim motor ${listOf("head", "foot", "tilt")[i]} moved $m, want direction $d (from frames $seen)"
        }
        return null
    }

    @Test
    fun `AC-61 AC-56 release one key then the other - next frame and STOP within 100 ms`() {
        val one = mutableListOf<Long>()
        val last = mutableListOf<Long>()
        var after = 0
        val cases = RELEASE_PAIRS.flatMap { (a, b) -> listOf(Triple(a, b, 0), Triple(a, b, 1)) }
        rounds("release", cases.map { (a, b, first) -> {
            val touch = SystemTouch(rule)
            val since = InjectGuard.mark()
            touch.down(tag(a), id = 0)
            touch.keep(400)
            touch.downAt(touch.center(tag(b)), id = 1, retry = false)
            touch.keep(500)
            val gone = if (first == 0) a else b
            val stays = if (first == 0) b else a
            val goneBits = bits(FakeBed.Frame(0, "", gone.hex))!! and (bits(FakeBed.Frame(0, "", stays.hex))!!).inv()
            val (u1, k1) = touch.upTimed(first)
            touch.keep(500)
            val (u2, k2) = touch.upTimed(1 - first)
            Thread.sleep(600)
            val what = "${a.name}+${b.name} lift ${gone.name} first"
            InjectGuard.rejections(since).takeIf { it.isNotEmpty() }?.let { InjectGuard.toolMessage(what, it) }
                ?: run {
                    val next = framesBetween(u1, u2).firstOrNull { bits(it) != null && (bits(it)!! and goneBits) == 0 }
                        ?: return@run "$what: no frame without ${gone.name}'s bits after its lift"
                    val stop = framesBetween(u2, now()).firstOrNull { bits(it) == 0 }
                        ?: return@run "$what: no STOP after the last lift"
                    one += next.t - u1
                    last += stop.t - u2
                    after += framesBetween(k1, u2).count { (bits(it) ?: 0) and goneBits != 0 }
                    after += motorFrames(k2, now()).size
                    null
                }
        } })
        Proof.measure("multi-release-one->frame", one, after, LIMIT_MS, "[2 keys held, one lifted: next frame without its bits]")
        Proof.measure("multi-release-last->STOP", last, 0, LIMIT_MS, "[the remaining key lifted]")
    }

    /** Hold [keys] (one finger each), then [cut] lands as the next finger; STOP <= 100 ms, no motor frame after. */
    private fun cutRound(what: String, keys: List<BedCommand>, cut: (SystemTouch) -> Pair<Float, Float>, out: MutableList<Long>): () -> String? = {
        val touch = SystemTouch(rule)
        val since = InjectGuard.mark()
        keys.forEachIndexed { i, k -> if (i == 0) touch.down(tag(k), id = 0) else touch.downAt(touch.center(tag(k)), id = i, retry = false); touch.keep(300) }
        touch.keep(300)
        val at = cut(touch)
        val before = now()
        touch.downAt(at, id = keys.size, retry = false)
        val known = now()
        touch.keep(600)
        val liftAt = now()
        touch.liftAll()
        Thread.sleep(500)
        InjectGuard.rejections(since).takeIf { it.isNotEmpty() }?.let { InjectGuard.toolMessage(what, it) } ?: run {
            val stop = framesBetween(before, liftAt).firstOrNull { bits(it) == 0 }
            val motors = motorFrames(known, liftAt)
            when {
                stop == null -> "$what: no STOP after the cut; frames ${framesBetween(before, now()).map { it.name }}"
                motors.isNotEmpty() -> "$what: motor frames after the cut: ${motors.map { "${it.name}@${it.t - before}" }}"
                else -> { out += stop.t - before; null }
            }
        }
    }

    private fun captionPoint(touch: SystemTouch): Pair<Float, Float> {
        val b = rule.onNodeWithText(rule.activity.getString(R.string.col_tilt)).fetchSemanticsNode().boundsInWindow
        val loc = IntArray(2).also { rule.activity.window.decorView.getLocationOnScreen(it) }
        return (loc[0] + b.center.x) to (loc[1] + b.center.y)
    }

    @Test
    fun `AC-61 AC-57 a second finger on PARAR or a preset stops at once and a third on PARAR stops two keys`() {
        val out = mutableListOf<Long>()
        val rounds = (0 until ROUNDS).flatMap {
            listOf(
                cutRound("PARAR 2nd", listOf(HEAD_UP), { it.center("key_STOP_ALL") }, out),
                cutRound("Plana 2nd", listOf(FOOT_UP), { it.center(tag(BedCommand.FLAT)) }, out),
                cutRound("PARAR 3rd", listOf(HEAD_UP, FOOT_UP), { it.center("key_STOP_ALL") }, out),
            )
        }
        rounds("not-a-motor-key", rounds)
        Proof.measure("multi-non-motor-finger->STOP", out, 0, LIMIT_MS, "[2nd finger on PARAR / Plana, 3rd on PARAR]")
        flat()
    }

    @Test
    fun `AC-61 AC-58 A-32 a third finger on a motor key or empty space stops everything`() {
        val out = mutableListOf<Long>()
        val rounds = (0 until ROUNDS).flatMap {
            listOf(
                cutRound("3rd on Inclinar subir", listOf(HEAD_UP, FOOT_DOWN), { it.center(tag(TILT_UP)) }, out),
                cutRound("3rd on a caption", listOf(BOTH_UP, TILT_DOWN), ::captionPoint, out),
            )
        }
        rounds("third-finger", rounds)
        Proof.measure("multi-3rd-finger->STOP", out, 0, LIMIT_MS, "[3rd finger while 2 keys held; fingers stay down 600 ms]")
        flat()
    }

    @Test
    fun `AC-61 AC-59 A-36 the 60 s cap stops two held keys once`() {
        val touch = SystemTouch(rule)
        val since = InjectGuard.mark()
        val t0 = now()
        touch.down(tag(HEAD_UP), id = 0)
        waitFor("HEAD_UP reaches the bed", 1_500) { framesBetween(t0, now()).any { bits(it) == 0x01 } }
        val first = framesBetween(t0, now()).first { bits(it) == 0x01 }.t
        touch.keep(2_000)
        touch.downAt(touch.center(tag(FOOT_UP)), id = 1, retry = false)
        touch.keep(60_000 - (now() - first) + 1_500)
        val liftAt = now()
        touch.liftAll()
        InjectGuard.assertAccepted("cap", since)
        val stop = framesBetween(first + 59_000, liftAt).firstOrNull { bits(it) == 0 }
            ?: fail("no STOP at the cap (60 s after the first frame); frames ${framesBetween(first + 59_000, liftAt).map { it.name }}")
        val late = stop.t - (first + 60_000)
        val after = motorFrames(stop.t + 1, liftAt)
        Proof.note("cap two keys: STOP ${stop.t - first} ms after the first frame; combined frames seen " +
            "${framesBetween(first, stop.t).count { bits(it) == 0x05 }}")
        Proof.measure("multi-cap->STOP", listOf(maxOf(0, late)), after.size, LIMIT_MS, "[HEAD_UP, then FOOT_UP 2 s later]")
        flat()
    }

    private fun SystemTouch.upTimed(id: Int): Pair<Long, Long> {
        val before = now()
        up(id)
        return before to now()
    }

    private companion object {
        const val ROUNDS = 3
        const val LIMIT_MS = 100L // spec 011/013, sourced above
        const val MIN_MOVE = 0.5 // % in 700 ms; the sim moves 2.8 % [design: FakeBed 25 s end to end]
        const val STILL = 0.2

        /** The AC-54 table of spec 013, copied (not computed by the app's code). null = nothing left (AC-55). */
        val PAIRS: List<Triple<BedCommand, BedCommand, Int?>> = listOf(
            Triple(HEAD_UP, HEAD_DOWN, null), Triple(HEAD_UP, FOOT_UP, 0x05), Triple(HEAD_UP, FOOT_DOWN, 0x09),
            Triple(HEAD_UP, BOTH_UP, 0x05), Triple(HEAD_UP, BOTH_DOWN, 0x08), Triple(HEAD_UP, TILT_UP, 0x11),
            Triple(HEAD_UP, TILT_DOWN, 0x21), Triple(HEAD_DOWN, FOOT_UP, 0x06), Triple(HEAD_DOWN, FOOT_DOWN, 0x0a),
            Triple(HEAD_DOWN, BOTH_UP, 0x04), Triple(HEAD_DOWN, BOTH_DOWN, 0x0a), Triple(HEAD_DOWN, TILT_UP, 0x12),
            Triple(HEAD_DOWN, TILT_DOWN, 0x22), Triple(FOOT_UP, FOOT_DOWN, null), Triple(FOOT_UP, BOTH_UP, 0x05),
            Triple(FOOT_UP, BOTH_DOWN, 0x02), Triple(FOOT_UP, TILT_UP, 0x14), Triple(FOOT_UP, TILT_DOWN, 0x24),
            Triple(FOOT_DOWN, BOTH_UP, 0x01), Triple(FOOT_DOWN, BOTH_DOWN, 0x0a), Triple(FOOT_DOWN, TILT_UP, 0x18),
            Triple(FOOT_DOWN, TILT_DOWN, 0x28), Triple(BOTH_UP, BOTH_DOWN, null), Triple(BOTH_UP, TILT_UP, 0x15),
            Triple(BOTH_UP, TILT_DOWN, 0x25), Triple(BOTH_DOWN, TILT_UP, 0x1a), Triple(BOTH_DOWN, TILT_DOWN, 0x2a),
            Triple(TILT_UP, TILT_DOWN, null),
        )

        /** Pairs whose keys share no bit, so "without the lifted key's bits" is visible in the frame. */
        val RELEASE_PAIRS = listOf(HEAD_UP to FOOT_DOWN, BOTH_UP to TILT_DOWN, FOOT_UP to TILT_UP)
    }
}
