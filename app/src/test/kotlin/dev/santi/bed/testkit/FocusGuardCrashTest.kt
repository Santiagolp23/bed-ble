package dev.santi.bed.testkit

import dev.santi.bed.testkit.Tokens.ANR_DIALOG
import dev.santi.bed.testkit.Tokens.CIRCLE
import dev.santi.bed.testkit.Tokens.CRASH_DIALOG
import dev.santi.bed.testkit.Tokens.LAUNCHER
import dev.santi.bed.testkit.Tokens.SEARCLE
import dev.santi.bed.testkit.Tokens.SIM
import dev.santi.bed.testkit.Tokens.UNKNOWN
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Spec 016 AC-71: an app crash must never read as "a pop-up stole the screen". BACK only on a known pop-up, with the
 * app alive and a readable log without a crash; anything else is Fail. Crash lines are not captures (A-42).
 */
class FocusGuardCrashTest {
    private companion object {
        const val PKG = "dev.santi.bed.sim"
    }

    private val dumpApp by lazy { repoFile("device/test/fixtures/a06-v0.1.77-dumpsys-window-app.txt").readText() }
    private val dumpCircle by lazy { repoFile("device/test/fixtures/a06-v0.1.77-dumpsys-window-circle.txt").readText() }

    @Test
    fun `AC-71 a crash on launch, dead process and the launcher showing, gives Fail`() {
        val p = Phone(alive = { false }, crashLog = { fatalLog(PKG) }) { _, _ -> LAUNCHER }
        assertFail(p, ensure(p))
    }

    @Test
    fun `AC-71 the crash dialog gives Fail with no BACK`() {
        val p = Phone { _, _ -> CRASH_DIALOG }
        assertFail(p, ensure(p))
    }

    @Test
    fun `AC-71 the not responding dialog gives Fail with no BACK`() {
        val p = Phone { _, _ -> ANR_DIALOG }
        assertFail(p, ensure(p))
    }

    @Test
    fun `AC-71 A-43 an unknown window gives Fail with no BACK`() {
        val p = Phone { _, _ -> UNKNOWN }
        assertFail(p, ensure(p))
    }

    @Test
    fun `AC-71 A-43 a name that only contains a known one is unknown`() {
        for (name in listOf("SearcleTip2", "xSearcleTip", "com.google.android.googlequicksearchbox/x", "$CIRCLE.Other")) {
            val p = Phone { _, _ -> "Window{5d3a9c1 u0 $name}" }
            assertFail(p, ensure(p))
        }
    }

    @Test
    fun `AC-71 a known window with a crash in the log gives Fail`() {
        val p = Phone(crashLog = { HEALTHY_LOG + fatalLog(PKG) }) { _, _ -> SEARCLE }
        assertFail(p, ensure(p))
    }

    @Test
    fun `AC-71 a known window with the app dead gives Fail`() {
        val p = Phone(alive = { false }) { _, _ -> SEARCLE }
        assertFail(p, ensure(p))
    }

    @Test
    fun `AC-71 a known window with an empty log gives Fail`() {
        for (log in listOf("", "\n", " \r\n")) {
            val p = Phone(crashLog = { log }) { _, _ -> SEARCLE }
            assertFail(p, ensure(p))
        }
    }

    @Test
    fun `AC-71 a known window with an unreadable log gives Fail`() {
        val p = Phone(crashLog = { throw java.io.IOException("logcat failed") }) { _, _ -> SEARCLE }
        assertFail(p, ensure(p))
    }

    @Test
    fun `AC-71 a crash after the first BACK gives Fail with no second BACK`() {
        val p = Phone(crashLog = { backs -> if (backs == 0) HEALTHY_LOG else fatalLog(PKG) }) { _, _ -> SEARCLE }
        assertFail(p, ensure(p), backs = 1)
    }

    @Test
    fun `AC-71 the app dying after the first BACK gives Fail`() {
        val p = Phone(alive = { backs -> backs == 0 }) { _, backs -> if (backs == 0) SEARCLE else LAUNCHER }
        assertFail(p, ensure(p), backs = 1)
    }

    @Test
    fun `AC-71 a crash after the third BACK gives Fail, not an abort`() {
        val crashed = Phone(crashLog = { backs -> if (backs < 3) HEALTHY_LOG else fatalLog(PKG) }) { _, _ -> SEARCLE }
        assertFail(crashed, ensure(crashed), backs = 3)
        val dead = Phone(alive = { backs -> backs < 3 }) { _, _ -> SEARCLE }
        assertFail(dead, ensure(dead), backs = 3)
    }

    @Test
    fun `AC-71 another app's crash does not stop the BACK`() {
        val p = Phone(crashLog = { fatalLog("dev.santi.bed") }) { _, backs -> if (backs == 0) SEARCLE else SIM }
        assertOk(ensure(p), 1)
    }

    @Test
    fun `AC-71 dumpsys then screenshot are saved before anything else`() {
        val p = Phone { _, backs -> if (backs == 0) SEARCLE else SIM }
        assertOk(ensure(p), 1)
        assertEquals(listOf("save1", "shot1"), p.order.take(2), "order: ${p.order}")
        assertEquals(setOf("alive", "log"), p.order.subList(2, p.order.indexOf("back")).toSet(), "order: ${p.order}")
    }

    @Test
    fun `AC-71 the proof and the checks come again before every BACK and the abort`() {
        val p = Phone { _, _ -> SEARCLE }
        assertEquals(FocusResult.Stolen("SearcleTip"), ensure(p))
        val rounds = p.order.joinToString(" ").split("back").map { it.trim().split(" ") }
        assertEquals(4, rounds.size, "3 BACKs and the abort: ${p.order}")
        rounds.forEachIndexed { i, r ->
            assertEquals(listOf("save${i + 1}", "shot${i + 1}"), r.take(2), "round ${i + 1}: $r")
            assertTrue("alive" in r && "log" in r, "round ${i + 1} without both checks: $r")
        }
    }

    @Test
    fun `AC-71 Circle to Search in the real dump is known, one BACK or an abort after three`() {
        val once = Phone { _, _ -> SIM }
        assertOk(ensureRaw(once) { backs -> if (backs == 0) dumpCircle else dumpApp }, 1)
        val stuck = Phone { _, _ -> SIM }
        assertEquals(FocusResult.Stolen(CIRCLE), ensureRaw(stuck) { dumpCircle })
        assertEquals(3, stuck.backs)
    }

    @Test
    fun `AC-71 the scrcpy display in the real dump does not matter`() {
        val p = Phone { _, _ -> SIM }
        assertOk(ensureRaw(p) { dumpApp }, 0)
        assertTrue(p.saved.isEmpty() && p.shots.isEmpty(), "saved ${p.order}")
    }

    /** Offending lines for a package, in the standard Android layout (A-42). */
    private fun crashLines(pkg: String) = listOf(
        "12-06 10:00:01.100 19970 19970 E AndroidRuntime: Process: $pkg, PID: 19970",
        "12-06 10:00:01.200  1446  2210 I am_crash: [19970,0,$pkg,545832518,java.lang.IllegalStateException,boom,X.kt,1,0]",
        "12-06 10:00:01.200  1446  2210 I am_anr  : [0,19970,$pkg,545832518,Input dispatching timed out]",
        "12-06 10:00:01.300  1446  2210 E ActivityManager: ANR in $pkg (dev.x/dev.x.MainActivity)",
        "12-06 10:00:01.300  1446  2210 E ActivityManager: ANR in $pkg",
        "12-06 10:00:01.400 20100 20100 F DEBUG   : pid: 19970, tid: 19970, name: ti.bed.sim  >>> $pkg <<<",
    )

    @Test
    fun `AC-71 A-42 crash finds each kind of crash line of the sim app`() {
        for (line in crashLines(PKG)) {
            assertEquals(line, FocusGuard.crash("$HEALTHY_LOG  $line \r\n$HEALTHY_LOG"), "the line, trimmed")
        }
    }

    @Test
    fun `AC-71 A-42 crash gives the first offending line`() {
        val lines = crashLines(PKG)
        assertEquals(lines[0], FocusGuard.crash(lines.joinToString("\n")))
        assertEquals(lines[5], FocusGuard.crash(lines.reversed().joinToString("\n")))
    }

    @Test
    fun `AC-71 A-42 crash ignores other packages and healthy logs`() {
        for (pkg in listOf("dev.santi.bed", "dev.santi.bed.sim2", "dev.santi.bed.simulator", "x.dev.santi.bed.sim", "com.other")) {
            crashLines(pkg).forEach { assertNull(FocusGuard.crash(it), "not the sim app: $it") }
        }
        assertNull(FocusGuard.crash(HEALTHY_LOG))
        assertNull(FocusGuard.crash(""))
    }

    @Test
    fun `AC-71 A-43 the known windows are the two seen and the same in the shell guard`() {
        assertEquals(setOf("SearcleTip", CIRCLE), FocusGuard.KNOWN)
        val sh = repoFile("device/lib/focus-guard.sh").readText()
        val body = Regex("""^FOCUS_KNOWN=\(([^)]*)\)""", RegexOption.MULTILINE).find(sh)?.groupValues?.get(1)
        val shell = body.orEmpty().lines().map { it.substringBefore("#") }.flatMap { it.split(Regex("\\s+")) }
            .map { it.trim('"', '\'') }.filter { it.isNotEmpty() }
        assertEquals(FocusGuard.KNOWN, shell.toSet(), "FOCUS_KNOWN in device/lib/focus-guard.sh")
    }
}
