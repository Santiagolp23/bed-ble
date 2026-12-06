package dev.santi.bed.testkit

import dev.santi.bed.testkit.Tokens.CIRCLE
import dev.santi.bed.testkit.Tokens.LAUNCHER
import dev.santi.bed.testkit.Tokens.NULL
import dev.santi.bed.testkit.Tokens.REAL
import dev.santi.bed.testkit.Tokens.SEARCLE
import dev.santi.bed.testkit.Tokens.SIM
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Spec 015 AC-67 / A-39 / A-40, as changed by spec 016 AC-71: the on-device focus guard, on the JVM with a fake
 * phone (FocusGuardSupport.kt). FocusGuardCrashTest has the FAIL or ABORTADA decision.
 */
class FocusGuardTest {
    @Test
    fun `AC-67 the fixture gives the real tokens`() {
        assertTrue(SIM.startsWith("Window{8215e34 u0 dev.santi.bed.sim/"), SIM)
        assertTrue(LAUNCHER.startsWith("Window{754ad6b u0 com.sec.android.app.launcher/"), LAUNCHER)
    }

    @Test
    fun `AC-67 the constants`() {
        assertEquals(2000L, FocusGuard.SETTLE_MS.toLong())
        assertEquals(700L, FocusGuard.AFTER_BACK_MS.toLong())
        assertEquals(3, FocusGuard.MAX_BACKS.toInt())
    }

    @Test
    fun `AC-67 the sim app focused gives Ok 0 with no BACK and nothing saved`() {
        val p = Phone { _, _ -> SIM }
        assertOk(ensure(p), 0)
        assertEquals(0, p.backs)
        assertTrue(p.saved.isEmpty(), "saved: ${p.saved}")
        assertTrue(p.logs.none { "FOCUS-GUARD" in it || "FOCUS-ABORT" in it }, "logs: ${p.logs}")
    }

    @Test
    fun `AC-71 the real app focused is not ours and gives Fail with no BACK`() {
        val p = Phone { _, _ -> REAL }
        assertFail(p, ensure(p))
    }

    @Test
    fun `AC-67 SearcleTip once then the app gives Ok 1 with one dump saved and a FOCUS-GUARD line`() {
        val p = Phone { _, backs -> if (backs == 0) SEARCLE else SIM }
        assertOk(ensure(p), 1)
        assertEquals(1, p.backs)
        assertEquals(1, p.saved.size, "saved: ${p.saved.map { it.first }}")
        assertEquals(1, p.saved[0].first, "attempt number")
        assertTrue("mCurrentFocus=$SEARCLE" in p.saved[0].second, "the saved dump is the dumpsys that showed SearcleTip")
        assertTrue(p.logs.any { "FOCUS-GUARD try=1 focus=SearcleTip" in it }, "logs: ${p.logs}")
        assertTrue(p.logs.none { "FOCUS-ABORT" in it }, "logs: ${p.logs}")
    }

    @Test
    fun `AC-67 a stuck SearcleTip gives Stolen after exactly 3 BACKs and a FOCUS-ABORT line`() {
        val p = Phone { _, _ -> SEARCLE }
        val r = ensure(p)
        if (r !is FocusResult.Stolen) fail("want Stolen(SearcleTip), got $r")
        assertEquals("SearcleTip", r.window)
        assertEquals(3, p.backs)
        assertTrue(p.logs.any { "FOCUS-ABORT foco robado por SearcleTip" in it }, "logs: ${p.logs}")
        (1..3).forEach { n -> assertTrue(p.logs.any { "FOCUS-GUARD try=$n focus=SearcleTip" in it }, "try=$n: ${p.logs}") }
        assertEquals(listOf(1, 2, 3), p.saved.take(3).map { it.first }, "one dump per BACK")
        assertEquals(4, p.saved.size, "3 before the BACKs + 1 at the abort: ${p.saved.map { it.first }}")
        assertTrue(p.saved.all { "mCurrentFocus=$SEARCLE" in it.second })
    }

    @Test
    fun `AC-67 waits 700 ms after each BACK before reading again`() {
        val p = Phone { _, _ -> SEARCLE }
        ensure(p)
        // The fake clock does not move between the read that shows SearcleTip and the BACK it causes, so order (not
        // time) says which reads came after a BACK: every one of them must be at least 700 ms later.
        p.backTimes.forEachIndexed { i, b ->
            val after = p.reads.drop(p.readsBeforeBack[i])
            assertTrue(after.isNotEmpty(), "no read after the BACK at $b: ${p.reads}")
            assertTrue(after.all { it >= b + 700 }, "read within 700 ms of the BACK at $b: ${p.reads}")
        }
    }

    @Test
    fun `A-39 a null focus that becomes the app within 2 s gets no BACK`() {
        val p = Phone { now, _ -> if (now < 1500) NULL else SIM }
        assertOk(ensure(p), 0)
        assertEquals(0, p.backs)
        assertTrue(p.saved.isEmpty(), "saved: ${p.saved}")
    }

    @Test
    fun `A-39 the launcher then the app at 1900 ms gets no BACK`() {
        val p = Phone { now, _ -> if (now < 1900) LAUNCHER else SIM }
        assertOk(ensure(p), 0)
        assertEquals(0, p.backs)
    }

    @Test
    fun `AC-71 the launcher focused for more than 2 s gives Fail with no BACK, never before 2 s`() {
        val p = Phone { _, _ -> LAUNCHER }
        assertFail(p, ensure(p))
        assertTrue(p.t >= 2000, "gave up at ${p.t} ms, before the 2 s settle")
    }

    @Test
    fun `AC-71 a null focus for more than 2 s gives Fail with no BACK`() {
        val p = Phone { _, _ -> NULL }
        assertFail(p, ensure(p))
        assertTrue(p.t >= 2000, "gave up at ${p.t} ms, before the 2 s settle")
    }

    @Test
    fun `A-39 a stuck SearcleTip gets its first BACK only after 2 s`() {
        val p = Phone { _, _ -> SEARCLE }
        ensure(p)
        assertTrue(p.backTimes.first() >= 2000, "first BACK at ${p.backTimes.first()} ms")
    }

    @Test
    fun `A-40 focus parses the real AOSP token`() {
        assertEquals("dev.santi.bed.sim/dev.santi.bed.MainActivity", FocusGuard.focus(dumpsys(SIM)))
        assertEquals(name(LAUNCHER), FocusGuard.focus(dumpsys(LAUNCHER)))
        assertEquals("SearcleTip", FocusGuard.focus(dumpsys(SEARCLE)))
    }

    @Test
    fun `A-40 focus gives the raw value when it is not a token and null for null or missing`() {
        assertEquals("SomethingOdd", FocusGuard.focus(dumpsys("SomethingOdd")))
        assertNull(FocusGuard.focus(dumpsys(NULL)))
        assertNull(FocusGuard.focus("    isKeyguardShowing=false\n"))
        assertNull(FocusGuard.focus(""))
    }

    @Test
    fun `AC-71 isApp accepts the sim app only`() {
        assertTrue(FocusGuard.isApp(name(SIM)), name(SIM))
        val others = listOf(name(REAL), "dev.santi.bed.simulator/x", "dev.santi.bed.sim", "dev.santi.bed.sim.test/x",
            "Application Error: dev.santi.bed.sim", "x dev.santi.bed.sim/y", "SearcleTip", name(LAUNCHER), "", null)
        others.forEach { assertTrue(!FocusGuard.isApp(it), "not our app: $it") }
    }

    // Hub 0.1.77: REAL full `dumpsys window` captures from the A06 with the scrcpy mirror open. Display 11 (scrcpy,
    // focus null) is listed before display 0 (the real focus); mTopFocusedDisplayId=0.
    private val dumpApp by lazy { repoFile("device/test/fixtures/a06-v0.1.77-dumpsys-window-app.txt").readText() }
    private val dumpCircle by lazy { repoFile("device/test/fixtures/a06-v0.1.77-dumpsys-window-circle.txt").readText() }

    @Test
    fun `AC-67 real A06 dump with the scrcpy display first reads display 0 the app`() {
        assertTrue(dumpApp.indexOf("Display: mDisplayId=11") < dumpApp.indexOf("Display: mDisplayId=0"), "fixture order")
        assertEquals("dev.santi.bed.sim/dev.santi.bed.MainActivity", FocusGuard.focus(dumpApp))
    }

    @Test
    fun `AC-67 real A06 dump with Circle to Search reads its window`() {
        assertEquals(CIRCLE, FocusGuard.focus(dumpCircle))
    }

    @Test
    fun `AC-67 mTopFocusedDisplayId picks the display and display 0 is the fallback`() {
        val top11 = dumpApp.replace("mTopFocusedDisplayId=0", "mTopFocusedDisplayId=11")
        assertNull(FocusGuard.focus(top11), "top display 11 has focus null")
        val noTop = dumpApp.lines().filterNot { "mTopFocusedDisplayId=" in it }.joinToString("\n")
        assertEquals("dev.santi.bed.sim/dev.santi.bed.MainActivity", FocusGuard.focus(noTop))
        val crlf = dumpApp.replace("\n", "\r\n")
        assertEquals("dev.santi.bed.sim/dev.santi.bed.MainActivity", FocusGuard.focus(crlf))
    }

    @Test
    fun `AC-67 app focused with the scrcpy display open gives Ok 0 and no BACK`() {
        val p = Phone { _, _ -> SIM }
        assertOk(ensureRaw(p) { dumpApp }, 0)
        assertEquals(0, p.backs)
        assertTrue(p.saved.isEmpty() && p.logs.isEmpty(), "saved ${p.saved.size}, logs ${p.logs}")
    }

    @Test
    fun `AC-67 Circle to Search focused gets exactly one BACK then Ok`() {
        val p = Phone { _, _ -> SIM }
        assertOk(ensureRaw(p) { backs -> if (backs == 0) dumpCircle else dumpApp }, 1)
        assertEquals(1, p.backs)
        assertTrue(p.logs.any { "FOCUS-GUARD try=1 focus=$CIRCLE" in it }, "logs: ${p.logs}")
    }

    @Test
    fun `AC-67 single display dump still works`() {
        val p = Phone { _, backs -> if (backs == 0) SEARCLE else SIM }
        assertOk(ensure(p), 1)
        assertEquals("dev.santi.bed.sim/dev.santi.bed.MainActivity", FocusGuard.focus(dumpsys(SIM)))
    }
}
