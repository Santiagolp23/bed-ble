# Spec 016: technical close (status bar, version label, focus guard)

> Owner: Santi · Status: approved · Date: 2026-12-06
> Approved by the hub (low-risk, ADR 0019); the owner approved this close on 2026-12-06 after testing v0.1.78 on the
> real bed (all OK). Base: `iter/015-foot-max-focus-guard` (fe5110b). No other features. The real bed is not touched.

## 0. Owner summary
- The clock and the phone's status icons are now white on the app's dark screen, whatever theme the phone uses.
- The version on the download page is now always the one you install; if they differ, publishing stops.
- Phone test tool only (you never see it): an app crash can no longer be reported as "a pop-up stole the screen".

## 1. Problem and user
- **Who**: the owner (status bar, version); the hub running the phone suite (guard).
- **Why now**: owner screenshot 2026-12-06; hub test 0.1.79 (page said 0.1.79, APK 0.1.78; before, 0.1.70 / 0.1.69);
  devils-advocate finding on the guard (kit ADR 0036).
- **Root cause, status bar**: `enableEdgeToEdge()` picks icon color from the phone's theme; the app is always dark.
- **Root cause, version**: versionName is the commit count when Gradle runs; the page used the count when publish
  runs. A commit between the two moved the page's number.

## 2. Scope
- **In**: system bar icon color, the publish version check, both focus guards and the run's verdict, their tests.
- **Out**: any other UI or motor change; the real bed; merging to main (the hub says when).

## 3. Risk lane
- [x] **Fast lane** (reversible, no money/auth/personal data).

## 4. Acceptance criteria

### AC-69: Light system bar icons in both phone themes
- **GIVEN** the phone in light theme (`notnight`) or dark theme (`night`)
- **WHEN** MainActivity opens
- **THEN** `isAppearanceLightStatusBars` and `isAppearanceLightNavigationBars` are both false (= light icons).
- Checked on the JVM (Robolectric, both flavors) and on the phone (sim suite, both themes, the phone's own setting
  restored after).

### AC-70: Publish refuses a wrong version label
- The page's version must equal the versionName inside each published APK: bed-debug.apk, bed-sim.apk (minus its
  `-sim` suffix) and bed-sim-test.apk. Any difference, or a missing/unreadable versionName → publish prints both
  numbers, exits non-zero, and has copied nothing. After copying it checks the published copies again.

### AC-71: The guard decides FAIL or ABORTADA
Replaces spec 015's "anything not ours gets a BACK" (AC-67, AC-68). Same in `FocusGuard.kt` and `focus-guard.sh`:
- "Our app" = the focused window's name starts with `dev.santi.bed.sim/`. The real app (`dev.santi.bed/`) is not ours.
- Waits 2 s for our app (A-39). Still not → saves dumpsys, then screenshot, before anything else. Then BACK only if all of:
  1. the process `dev.santi.bed.sim` (exactly) is alive;
  2. `logcat -d -b crash,system,events` could be read, is not empty, and has no FATAL/ANR of exactly that package;
  3. the window's name is exactly one of the known ones: `SearcleTip`,
     `com.google.android.googlequicksearchbox/com.google.android.apps.lens.ContextualSearchEntrypoint`.
- Anything else (launcher, null, `Application Error: …`, `Application Not Responding: …`, unknown window, the real
  app, unreadable log) → **Fail**, no BACK. The checks run again before every BACK and before the abort.
- Known window still there after the 3rd BACK, checks still good → **Stolen** (ABORTADA).
- Both lists of known windows are the same.

### AC-72: The script reports it
- Before the suite: Fail → `FAIL: <reason>`, summary.txt ends `RESULT: FAIL`, no test run, exit 1. Stolen → `ABORTADA: foco
  robado por <window>`, summary.txt ends `RESULT: ABORTADA foco robado por <window>`, no test run, exit 3.
  `focus-guard-<n>.txt` (dumpsys) and `focus-guard-<n>.png` (screenshot) are saved in the run folder.
- The log buffers the guard reads (crash, system, events) are cleared at the start, so an old crash does not count.
- On the phone, Fail fails that test (log `BedProof FOCUS-FAIL <reason>`); the process is not killed.

### AC-73: An aborted run never reads as PASS, and never hides a failure
- `FOCUS-ABORT` in the log → never exit 0. It is exit 3 only if no test failed before it and the run's crash/system/events log has no
  FATAL/ANR of the sim app; otherwise `RESULT: FAIL`, exit 1.
- `RESULT: PASS` needs the runner's normal end (`INSTRUMENTATION_CODE: -1`) and every announced test (`numtests`) finished;
  output cut short (cable pulled) is FAIL.

## 4a. Test interface
- AC-69: `dev.santi.bed.MainActivity` via `Robolectric.buildActivity(..)`; `WindowCompat.getInsetsController`.
- AC-70: `checks/lib/version-match.sh <page.html> <apk>...` (env `AAPT2` = aapt2 binary; reads `Versión: <v> (` from the
  page, `aapt2 dump badging <apk>` → `versionName='<v>'`); exit 0 match, 1 otherwise. `checks/publish` env: `APK_ROOT`
  (default `app/build/outputs/apk`), `EXCHANGE_DIR` (default `/mnt/shared/bed`), `SITE_DIR` (default `site/public`),
  `PUBLISH_PREVIEW=off` skips the page service. APK paths under APK_ROOT: `real/debug/app-real-debug.apk`, `sim/debug/app-sim-debug.apk`,
  `androidTest/sim/debug/app-sim-debug-androidTest.apk`. Page version = `0.1.<git rev-list --count HEAD>`.
- AC-71 Kotlin: `FocusGuard(dumpsys, back, save: (Int, String) -> Unit, screenshot: (Int) -> Unit, alive: () -> Boolean,
  crashLog: () -> String, log, sleep, now)`; results `Ok(backs)`, `Stolen(window)`, `Fail(reason)`;
  `FocusGuard.crash(log: String): String?` (the first offending line, trimmed), `FocusGuard.KNOWN: Set<String>`, `FocusGuard.isApp`.
- AC-71 shell: `focus_guard <out-dir>` returns 0 / 1 Fail / 3 Stolen and prints the reason / the window; `focus_crash` (log on
  stdin) prints the first offending line; `FOCUS_KNOWN` array. Uses `sh_ pidof <pkg>`, `sh_ logcat -d -b crash,system,events`, `adb exec-out
  screencap -p`.
- Fake adb (`device/test/fake-adb-sim`): new FAKE_FOCUS words `error`, `anr`, `real`, `unknown`; `FAKE_DEAD=1` (pidof finds
  nothing), `FAKE_CRASH=fatal|anr|native|other|empty` (the crash/system/events log), `FAKE_CUT=1` (instrument output stops
  mid-run). With FAKE_ABORT, `FAKE_INSTRUMENT=fail` = tests failed before the abort.

## 5. Invariants
- none new.

**Rules touched:** none

## 6. User-facing strings (owner owns them)
- none.

## 7a. Assumptions
- ✅ A-42: crash and ANR log lines on the A06 have the standard Android layout (`AndroidRuntime: Process: <pkg>, PID: <n>`,
  `am_crash: [..,<pkg>,..]`, `am_anr`, `ANR in <pkg>`, `>>> <pkg> <<<`). No real crash of this app was ever captured,
  so the fake adb's crash lines are not real captures. The window title `Application Error: <pkg>` likewise.
- ✅ A-43: only the two pop-ups seen on the A06 are "known"; a new one gives FAIL until the hub adds it.

## 8. Owner test
1. Owner: install, phone in light theme, open the app → clock and icons are white and readable.
2. Hub: `a06-sim-test.sh` full suite → PASS. Then, with Circle to Search open (hold Home), `--class dev.santi.bed.sim.PositionTest` →
   one BACK and PASS.
