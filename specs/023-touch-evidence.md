# Spec 023: physical touches recorded during sim runs

> Owner: Santi · Status: approved · Date: 2026-12-10
> Asked by the hub chat (bed-design) 2026-12-10 after the 0.1.135 device-sim run. Scripts only: no change in
> `core/src`, `app/src` or Gradle files, no new app version.

## 0. Owner summary
- The 0.1.135 sim run on the A06 had one failure that looked like a stray touch, but nothing could prove it.
- From now on, `device/a06-sim-test.sh` records the phone's real (finger) touches during the run.
- `summary.txt` lists any real touch from 2 s before a failed test to 2 s after it, so the next failure of this kind
  can be shown to be a ghost touch, or not.

## 2. Scope
- **In**: `device/a06-sim-test.sh` records `getevent -lt` into the run folder (`getevent.txt`) and the test runner's
  lines with the monotonic clock (`testrunner-monotonic.txt`); `device/lib/touch-report.awk` writes the touch part
  of `summary.txt`; fake adb and smoke tests in `device/test/`.
- **Out**: app and on-device test code; a pass/fail rule on touches (the report informs, it does not fail a run);
  the per-tap `topResumedActivity` check (open since spec 020).

## 3. Risk lane
- [x] **Fast lane** (reversible, no money/auth/personal data; a test script and its tests).

## 4. Acceptance criteria
### AC-124: Touches are recorded
- **GIVEN** a sim run **WHEN** the suite runs **THEN** `getevent -lt` of every input device is saved in the run
  folder as `getevent.txt`, and is stopped when the run ends (no getevent left running on the phone).

### AC-125: Touches near a failed test are listed
- **GIVEN** a failed test **WHEN** the summary is written **THEN** it lists every physical touch (a new
  `ABS_MT_TRACKING_ID`) from 2 s before the test started to 2 s after it ended, with its time from the failure;
  or says there was none. It also says how many physical touches the whole run had.

### AC-126: A broken recording is said, never shown as "no touches"
- **GIVEN** `getevent.txt` lists no input device, or the failed tests are missing from `testrunner-monotonic.txt`
  **WHEN** the summary is written **THEN** it says the touches were NOT RECORDED or cannot be placed, instead of
  reporting zero touches.

## 5. Assumptions
- A-71 ✅ `getevent` stamps events with CLOCK_MONOTONIC
  [source: https://android.googlesource.com/platform/system/core/+/refs/heads/main/toolbox/getevent.c, `int clkid = CLOCK_MONOTONIC` and `EVIOCSCLOCKID`; read from the GitHub mirror aosp-mirror/platform_system_core].
- A-72 ✏️ `getevent -lt` lines look like `[  12345.678901] /dev/input/event3: EV_ABS ABS_MT_TRACKING_ID 0000001a`
  (from the source's printf, not captured on the A06; the fake uses it until the hub adds a real capture).
- A-73 ✏️ `logcat -v monotonic` prints the same clock as getevent, seconds first on the line (not captured).
- A-74 ✏️ the suite's injected touches (`SystemTouch`) never appear in `getevent`: only fingers on the glass do.
- A-75 ✏️ `adb shell -tt` gives getevent a terminal, so every line is written at once and none is lost when the run
  stops it.

## 6. Hub follow-up
- Capture on the A06 (2 finger taps): `adb shell -tt getevent -lt > getevent-a06.txt` and
  `adb logcat -d -v monotonic -s TestRunner:I` from a short `--class` run, into `device/test/fixtures/`, to confirm
  A-72, A-73 and A-75. In the next full run, `physical touches ... during the run` should be 0 if nobody touched the
  phone (A-74).
