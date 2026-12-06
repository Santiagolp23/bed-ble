# Spec 015: foot 100 % at the measured top, focus guard for the phone suite

> Owner: Santi · Status: approved · Date: 2026-12-06
> Approved by the hub (low-risk, ADR 0019). Base: `iter/014-taste-fixes` (v0.1.73, hub test ENTREGAR CON NOTAS,
> `/mnt/shared/bed/device-proof/0.1.73-sim/hub-test-0.1.73.md`). No other features. The real bed is not touched.

## 0. Owner summary
- The foot now shows 100 % at its top. On 2026-12-05 the foot topped out at 2195, lower than the 2294 we had
  measured before, so it stopped at 96 %. We now use the lower of the two readings as 100 %, for head (3948) and
  foot (2195). A reading above that still shows 100 % and is written to the log.
- The simulated bed uses the same range, so the sim's 100 % is the same number.
- Phone test tool only (you never see it): if a Samsung pop-up (like the "Circle to Search" tip) takes the screen
  before a test, the tool presses Back up to 3 times. If the pop-up stays, the run stops at once with "foco robado
  por <window>" instead of reporting 55 failed tests that never touched the app.
- No change: the "enciende el masaje" hint stays low contrast (alpha 0.35, spec 014). Your call (section 9).

## 1. Problem and user
- **Who**: the owner (foot percent); the hub running the phone suite (guard).
- **Job**: read 100 % when the bed is at the top; trust a red phone run.
- **Why now**: real-bed session 2026-12-05; hub test 0.1.73 debt D-2 (confirmed TOOL by devils-advocate).

## 2. Scope
- **In**: `PositionPercent` maxima, FakeBed range, on-device focus guard before each test, the same guard in
  `a06-sim-test.sh` before the suite, the abort report, fake-adb tests.
- **Out**: any other UI or motor change; the real bed; the hint's contrast (owner decides).

## 3. Risk lane
- [x] **Fast lane** (reversible, no money/auth/personal data). Display constant + test tooling.

## 4. Acceptance criteria

### AC-65: 100 % is the lower measured top
- `PositionPercent.HEAD_MAX = 3948`, `FOOT_MAX = 2195`, `FOOT_FLAT = 12`. Head tops 3948 / 3978, foot tops 2294 / 2195
  [measured: n=2 each, /mnt/shared/bed/status-format.md "Real-bed session 2026-12-05"]; the lower one is 100 %.
- `foot(2195)` = 100 (not over); `foot(2294)` = 100, `overMax = true`; `head(3978)` = 100, `overMax = true`;
  `foot(12)` = 0, `foot(1104)` = 50 (round((raw − 12) × 100 / 2183), half up), clamped 0..100 (spec 013 rules kept).
- A reading above a max still logs `BedUi pos-over-max foot=<raw> max=2195` (head likewise).

### AC-66: The simulated bed uses the same range
- FakeBed fully up replies head 3948, foot 2195; at any sim position p (0..100) the screen percent equals p.

### AC-67: On-device focus guard before each test
- `dev.santi.bed.testkit.FocusGuard.ensure()` runs in `SimRule.connected()` (every device test that opens the app),
  before the window-focus wait. It reads `dumpsys window` → `mCurrentFocus` of the display named by
  `mTopFocusedDisplayId` (else display 0; a dump without `Display:` headers: the first `mCurrentFocus`). Hub 0.1.77:
  the scrcpy mirror adds display 11 (focus null) listed before display 0; reading the first line saw `null` and
  pressed BACK on the app. Fixtures: the real A06 dumps `device/test/fixtures/a06-v0.1.77-dumpsys-window-*.txt`.
- Focus on a window whose name starts with `dev.santi.bed` → returns `Ok`, no BACK.
- Otherwise (another window, or `null`) it first waits up to 2 s for the app to take focus by itself (A-39); then
  it saves that dumpsys as proof, logs `BedProof FOCUS-GUARD try=<n> focus=<window>`, presses BACK, waits 700 ms and
  reads again; at most 3 BACKs.
- Still not the app after the 3rd BACK → logs `BedProof FOCUS-ABORT foco robado por <window>`, saves the dumpsys, and
  returns `Stolen(window)`; the device suite then ends the instrumentation, so no further test runs.
- Tested on the JVM with a fake adb shell (scripted `dumpsys window` replies, counted BACKs, saved dumps).

### AC-68: The script guards before the suite and reports the abort
- `a06-sim-test.sh` opens the sim app and runs the same guard over adb (`device/lib/focus-guard.sh`) before
  `am instrument`: each non-app focus saves `focus-guard-<n>.txt` (the dumpsys) in the run folder and sends
  `KEYCODE_BACK`; at most 3. Still stolen → prints `ABORTADA: foco robado por <window>`, runs no test, exit 3.
  Same display rule as AC-67 (`focus_name`); the fake adb serves the real two-display dump by default.
- After the suite, a `FOCUS-ABORT` line in the logcat → summary.txt starts with `ABORTADA: <reason> … Not an app
  failure.`, labels the runner's `Process crashed` as the guard's designed cut, and ends with
  `RESULT: ABORTADA foco robado por <window>`, exit 3; the device's saved dumpsys files are pulled into the run folder.
- Exit codes: 0 PASS, 1 FAIL, 2 refused, 3 aborted by the tool (not an app result).
- Tested with `device/test/fake-adb-sim` (`FAKE_FOCUS`: the focus before each BACK) in `device/test/sim-smoke.sh`.

## 4a. Test interface
- `bed.core.PositionPercent` as in spec 013, new `FOOT_MAX`.
- `dev.santi.bed.testkit.FocusGuard(dumpsys: () -> String, back: () -> Unit, save: (attempt: Int, dump: String) -> Unit,
  log: (String) -> Unit, sleep: (Long) -> Unit, now: () -> Long)` (app/src/sharedTest); `ensure(): FocusResult`
  (`FocusResult.Ok(backs: Int)` | `FocusResult.Stolen(window: String)`); `FocusGuard.focus(dump: String): String?`
  (the window name in `mCurrentFocus=Window{<hash> u0 <name>}`, or the raw value, null for `null`/missing);
  `FocusGuard.isApp(name: String?): Boolean`. Constants `SETTLE_MS = 2000`, `AFTER_BACK_MS = 700`, `MAX_BACKS = 3`.
- `device/lib/focus-guard.sh`: `focus_guard <out-dir>` (needs `sh_` and `adb`), prints the stolen window and
  returns 1, or returns 0. `focus_name` parses one dumpsys.
- `device/test/fake-adb-sim`: `FAKE_FOCUS=a,b,c` (`app`, `launcher`, `searcle`, `null`): the focus shown before
  BACK 0, 1, 2…; the last value sticks. BACKs logged to `$FAKE_DIR/keys.log`.

## 5. Invariants
- none new.

**Rules touched:** none

## 6. User-facing strings (owner owns them)
- none (the abort text is tool output for the hub, not app UI).

## 7. Thresholds
| where | value | tag | effect |
|---|---|---|---|
| head / foot 100 % | 3948 / 2195 | [measured: n=2 each, status-format.md 2026-12-02 + 2026-12-05], lower of two | display only |
| wait for the app's own focus before BACK | 2 s | [assumption] | tool only |
| wait after BACK | 700 ms | [assumption] | tool only |
| BACKs before abort | 3 | hub request (D-2 fix) | tool only |

## 7a. Assumptions
- ✅ A-39: the guard waits up to 2 s for the app to take focus by itself before the first BACK, so a BACK never lands
  on the app while it is still coming up (a BACK on the app would close it). 700 ms after each BACK.
- ✅ A-40: `dumpsys window` on the A06 prints `mCurrentFocus=Window{<hash> u0 <name>}` (AOSP format). The window
  tokens in the fixture are copied from the real A06 logcat (`Window{8215e34 u0 dev.santi.bed.sim/...}`); a full
  real `dumpsys window` with SearcleTip focused was not captured (hub: one command, see section 8). Hub 0.1.77
  captured two full dumps (app focused; Circle to Search focused), both with the scrcpy display: format confirmed,
  one `mCurrentFocus` per display.
- ✅ A-41: a reading above the max shows 100 % and is logged (spec 013 AC-53), so the head reading 3978 shows 100 %.

## 8. Owner test
1. Hub: `a06-sim-test.sh --class dev.santi.bed.sim.PositionTest` → PASS; foot to the top in the sim shows 100 %.
2. Hub: full suite → PASS 57/57, or `RESULT: ABORTADA foco robado por …` (never 55 FAILs at `window focus`).
3. Hub (capture, 1 min): `adb shell dumpsys window > dumpsys-window-a06.txt` with the app open, so the fixture can be a
   real capture (A-40).
4. Owner (real app, optional): Subir pies to the top → 100 %.

## 9. Owner taste note (recorded, no change)
- The "enciende el masaje" hint under Temporizador is low contrast by design (alpha 0.35, spec 014 AC-63). Hub
  0.1.73: "readable up close, low contrast". Owner decides whether to raise it; until then it stays.
