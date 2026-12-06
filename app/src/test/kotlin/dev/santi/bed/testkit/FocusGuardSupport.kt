package dev.santi.bed.testkit

import java.io.File
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * Fake phone and window names shared by FocusGuardTest and FocusGuardCrashTest (specs 015, 016).
 * The window tokens are the REAL ones from the A06 logcat (device/test/fixtures/a06-v0.1.73-focus-logcat.txt). Derived,
 * not captured: the real app's token (the sim's, renamed), SearcleTip (A-40) and the crash and ANR dialogs (A-42).
 */
internal object Tokens {
    private val all: List<String> by lazy {
        val text = repoFile("device/test/fixtures/a06-v0.1.73-focus-logcat.txt").readText()
        Regex("""Window\{[0-9a-f]+ u0 [^}]+\}""").findAll(text).map { it.value }.distinct().toList()
    }
    val SIM: String by lazy { all.single { " u0 dev.santi.bed.sim/" in it } }
    val LAUNCHER: String by lazy { all.single { " u0 com.sec.android.app.launcher/" in it } }
    val REAL: String by lazy { SIM.replace(" u0 dev.santi.bed.sim/", " u0 dev.santi.bed/") }
    const val SEARCLE = "Window{5d3a9c1 u0 SearcleTip}"
    const val CRASH_DIALOG = "Window{6e4b0d2 u0 Application Error: dev.santi.bed.sim}"
    const val ANR_DIALOG = "Window{7f5c1e3 u0 Application Not Responding: dev.santi.bed.sim}"
    const val UNKNOWN = "Window{8a6d2f4 u0 com.example.popup/com.example.popup.TipActivity}"
    const val NULL = "null"
    const val CIRCLE = "com.google.android.googlequicksearchbox/com.google.android.apps.lens.ContextualSearchEntrypoint"
}

/** Finds a repo file from Gradle's working dir (the module) or the repo root. */
internal fun repoFile(path: String): File {
    var dir: File? = File(System.getProperty("user.dir")).absoluteFile
    while (dir != null) {
        val f = File(dir, path)
        if (f.isFile) return f
        dir = dir.parentFile
    }
    fail("file not found: $path")
}

internal fun name(token: String): String = token.substringAfter(" u0 ").removeSuffix("}")

/** One `dumpsys window` reply with [focus] as mCurrentFocus, around other windows like the real output. */
internal fun dumpsys(focus: String): String = listOf(
    "WINDOW MANAGER WINDOWS (dumpsys window windows)",
    "  Window #0 ${Tokens.LAUNCHER}:",
    "    mDisplayId=0 rootTaskId=1 mSession=Session{1234 1446:u0a10123} mClient=android.os.BinderProxy@1",
    "  mGlobalConfiguration={1.0 ?mcc?mnc [es_ES] ldltr sw360dp w360dp h736dp}",
    "  mCurrentFocus=$focus",
    "    isKeyguardShowing=false",
).joinToString("\n")

/** A healthy crash/system/events log: it names the sim app, but with no crash and no ANR. */
internal const val HEALTHY_LOG =
    "12-06 10:00:00.100  1446  2210 I am_proc_start: [0,19970,10456,dev.santi.bed.sim,next-top-activity,{dev.santi.bed.sim/dev.santi.bed.MainActivity}]\n"

/** Standard Android layout, NOT a capture: no crash of this app was ever captured (A-42). */
internal fun fatalLog(pkg: String) =
    "12-06 10:00:01.100 19970 19970 E AndroidRuntime: FATAL EXCEPTION: main\n" +
        "12-06 10:00:01.100 19970 19970 E AndroidRuntime: Process: $pkg, PID: 19970\n" +
        "12-06 10:00:01.100 19970 19970 E AndroidRuntime: java.lang.IllegalStateException: boom\n"

/**
 * Fake phone: [focusAt] gives the focused token for (time ms, BACKs so far). [alive] and [crashLog] get the BACKs so
 * far. Records BACKs with their time, saved dumps, screenshots, log lines, every dumpsys read time, and [order].
 */
internal class Phone(
    val alive: (backs: Int) -> Boolean = { true },
    val crashLog: (backs: Int) -> String = { HEALTHY_LOG },
    val focusAt: (now: Long, backs: Int) -> String,
) {
    var t = 0L
    val backTimes = mutableListOf<Long>()
    val reads = mutableListOf<Long>()
    val readsBeforeBack = mutableListOf<Int>() // how many dumpsys reads had happened when each BACK was sent
    val saved = mutableListOf<Pair<Int, String>>()
    val shots = mutableListOf<Int>()
    val logs = mutableListOf<String>()
    val order = mutableListOf<String>() // save1, shot1, alive, log, back...
    val backs get() = backTimes.size
}

internal fun guard(p: Phone, dump: () -> String = { dumpsys(p.focusAt(p.t, p.backs)) }) = FocusGuard(
    dumpsys = {
        p.reads += p.t
        if (p.reads.size > 10_000) fail("dumpsys read 10000 times: the guard never gives up")
        dump()
    },
    back = { p.backTimes += p.t; p.readsBeforeBack += p.reads.size; p.order += "back" },
    save = { attempt, text -> p.saved += attempt to text; p.order += "save$attempt" },
    screenshot = { attempt -> p.shots += attempt; p.order += "shot$attempt" },
    alive = { p.order += "alive"; p.alive(p.backs) },
    crashLog = { p.order += "log"; p.crashLog(p.backs) },
    log = { p.logs += it },
    sleep = { ms -> p.t += ms },
    now = { p.t },
)

internal fun ensure(p: Phone): FocusResult = guard(p).ensure()

/** A guard over raw dumps: [dumpFor] gives the reply for the number of BACKs so far. */
internal fun ensureRaw(p: Phone, dumpFor: (backs: Int) -> String): FocusResult = guard(p) { dumpFor(p.backs) }.ensure()

internal fun assertOk(r: FocusResult, backs: Int) {
    if (r !is FocusResult.Ok) fail("want Ok($backs), got $r")
    assertEquals(backs, r.backs, "backs in $r")
}

/** Fail after [backs] BACKs: the proof of every look is saved, FOCUS-FAIL is logged with the reason, no FOCUS-ABORT. */
internal fun assertFail(p: Phone, r: FocusResult, backs: Int = 0): String {
    if (r !is FocusResult.Fail) fail("want Fail, got $r after ${p.backs} BACKs")
    assertEquals(backs, p.backs, "BACKs sent")
    assertEquals((1..backs + 1).toList(), p.saved.map { it.first }, "dumpsys saved")
    assertEquals((1..backs + 1).toList(), p.shots, "screenshots saved")
    if (r.reason.isBlank()) fail("Fail without a reason")
    if (p.logs.none { "FOCUS-FAIL ${r.reason}" in it }) fail("no FOCUS-FAIL line: ${p.logs}")
    if (p.logs.any { "FOCUS-ABORT" in it }) fail("a Fail must not read as an abort: ${p.logs}")
    return r.reason
}
