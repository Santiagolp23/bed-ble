package dev.santi.bed.testkit

import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Spec 015 AC-67 / A-39 / A-40: the on-device focus guard, on the JVM with a fake adb shell.
 *
 * The window tokens are the REAL ones from the A06 logcat (device/test/fixtures/a06-v0.1.73-focus-logcat.txt).
 * Two are derived, not captured: the real app's token (the sim token with `dev.santi.bed.sim/` -> `dev.santi.bed/`)
 * and the SearcleTip token (same AOSP layout, name as the hub recorded it; A-40 says it was not captured yet).
 */
class FocusGuardTest {
    private companion object {
        val TOKENS: List<String> by lazy {
            val text = fixture("device/test/fixtures/a06-v0.1.73-focus-logcat.txt").readText()
            Regex("""Window\{[0-9a-f]+ u0 [^}]+\}""").findAll(text).map { it.value }.distinct().toList()
        }
        val SIM: String by lazy { TOKENS.single { " u0 dev.santi.bed.sim/" in it } }
        val LAUNCHER: String by lazy { TOKENS.single { " u0 com.sec.android.app.launcher/" in it } }
        val REAL: String by lazy { SIM.replace(" u0 dev.santi.bed.sim/", " u0 dev.santi.bed/") }
        const val SEARCLE = "Window{5d3a9c1 u0 SearcleTip}"
        const val NULL = "null"

        /** Finds a repo file from Gradle's working dir (the module) or the repo root. */
        fun fixture(path: String): File {
            var dir: File? = File(System.getProperty("user.dir")).absoluteFile
            while (dir != null) {
                val f = File(dir, path)
                if (f.isFile) return f
                dir = dir.parentFile
            }
            fail("fixture not found: $path")
        }

        fun name(token: String): String = token.substringAfter(" u0 ").removeSuffix("}")
    }

    /** One `dumpsys window` reply with [focus] as mCurrentFocus, around other windows like the real output. */
    private fun dumpsys(focus: String): String = listOf(
        "WINDOW MANAGER WINDOWS (dumpsys window windows)",
        "  Window #0 $LAUNCHER:",
        "    mDisplayId=0 rootTaskId=1 mSession=Session{1234 1446:u0a10123} mClient=android.os.BinderProxy@1",
        "  mGlobalConfiguration={1.0 ?mcc?mnc [es_ES] ldltr sw360dp w360dp h736dp}",
        "  mCurrentFocus=$focus",
        "    isKeyguardShowing=false",
    ).joinToString("\n")

    /**
     * Fake phone: [focusAt] gives the focused token for (time ms, BACKs so far). Records BACKs with their time,
     * saved dumps, log lines and every dumpsys read time.
     */
    private class Phone(val focusAt: (now: Long, backs: Int) -> String) {
        var t = 0L
        val backTimes = mutableListOf<Long>()
        val reads = mutableListOf<Long>()
        val readsBeforeBack = mutableListOf<Int>() // how many dumpsys reads had happened when each BACK was sent
        val saved = mutableListOf<Pair<Int, String>>()
        val logs = mutableListOf<String>()
        val backs get() = backTimes.size
    }

    private fun guard(p: Phone) = FocusGuard(
        dumpsys = {
            p.reads += p.t
            if (p.reads.size > 10_000) fail("dumpsys read 10000 times: the guard never gives up")
            dumpsys(p.focusAt(p.t, p.backs))
        },
        back = { p.backTimes += p.t; p.readsBeforeBack += p.reads.size },
        save = { attempt, dump -> p.saved += attempt to dump },
        log = { p.logs += it },
        sleep = { ms -> p.t += ms },
        now = { p.t },
    )

    private fun ensure(p: Phone): FocusResult = guard(p).ensure()

    private fun assertOk(r: FocusResult, backs: Int) {
        if (r !is FocusResult.Ok) fail("want Ok($backs), got $r")
        assertEquals(backs, r.backs, "backs in $r")
    }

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
    fun `AC-67 the real app focused gives Ok 0 with no BACK`() {
        val p = Phone { _, _ -> REAL }
        assertOk(ensure(p), 0)
        assertEquals(0, p.backs)
        assertTrue(p.saved.isEmpty(), "saved: ${p.saved}")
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
    fun `A-39 the launcher focused for more than 2 s gets a BACK, never before 2 s`() {
        val p = Phone { _, backs -> if (backs == 0) LAUNCHER else SIM }
        assertOk(ensure(p), 1)
        assertEquals(1, p.backs)
        assertTrue(p.backTimes[0] >= 2000, "BACK at ${p.backTimes[0]} ms, before the 2 s settle")
        assertTrue(p.logs.any { "FOCUS-GUARD try=1 focus=${name(LAUNCHER)}" in it }, "logs: ${p.logs}")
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
    fun `AC-67 isApp accepts the real and the sim app only`() {
        assertTrue(FocusGuard.isApp(name(SIM)), name(SIM))
        assertTrue(FocusGuard.isApp(name(REAL)), name(REAL))
        assertTrue(!FocusGuard.isApp("SearcleTip"))
        assertTrue(!FocusGuard.isApp(name(LAUNCHER)))
        assertTrue(!FocusGuard.isApp(null))
    }

    // Hub 0.1.77: REAL full `dumpsys window` captures from the A06 with the scrcpy mirror open. Display 11 (scrcpy,
    // focus null) is listed before display 0 (the real focus); mTopFocusedDisplayId=0.
    private val dumpApp by lazy { fixture("device/test/fixtures/a06-v0.1.77-dumpsys-window-app.txt").readText() }
    private val dumpCircle by lazy { fixture("device/test/fixtures/a06-v0.1.77-dumpsys-window-circle.txt").readText() }
    private val circle = "com.google.android.googlequicksearchbox/com.google.android.apps.lens.ContextualSearchEntrypoint"

    /** A guard over raw dumps: [dumpFor] gives the reply for the number of BACKs so far. */
    private fun ensureRaw(p: Phone, dumpFor: (backs: Int) -> String): FocusResult = FocusGuard(
        dumpsys = { p.reads += p.t; if (p.reads.size > 10_000) fail("never gives up"); dumpFor(p.backs) },
        back = { p.backTimes += p.t; p.readsBeforeBack += p.reads.size },
        save = { attempt, dump -> p.saved += attempt to dump },
        log = { p.logs += it },
        sleep = { ms -> p.t += ms },
        now = { p.t },
    ).ensure()

    @Test
    fun `AC-67 real A06 dump with the scrcpy display first reads display 0 the app`() {
        assertTrue(dumpApp.indexOf("Display: mDisplayId=11") < dumpApp.indexOf("Display: mDisplayId=0"), "fixture order")
        assertEquals("dev.santi.bed.sim/dev.santi.bed.MainActivity", FocusGuard.focus(dumpApp))
    }

    @Test
    fun `AC-67 real A06 dump with Circle to Search reads its window`() {
        assertEquals(circle, FocusGuard.focus(dumpCircle))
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
        assertTrue(p.logs.any { "FOCUS-GUARD try=1 focus=$circle" in it }, "logs: ${p.logs}")
    }

    @Test
    fun `AC-67 single display dump still works`() {
        val p = Phone { _, backs -> if (backs == 0) SEARCLE else SIM }
        assertOk(ensure(p), 1)
        assertEquals("dev.santi.bed.sim/dev.santi.bed.MainActivity", FocusGuard.focus(dumpsys(SIM)))
    }
}
