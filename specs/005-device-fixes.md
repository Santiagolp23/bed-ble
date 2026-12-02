# Spec 005: device test reads real phone logs; massage mode has no fixed maximum

> Owner: Santi · Status: approved · Date: 2026-12-01
> From the hub's device run of v0.1.29 on the A06 (`device/test/fixtures/a06-v0.1.29-*`).

## 0. Owner summary
- The A06 test failed only because the test script misread the phone's log (the app itself worked: ~7 ms to
  react on screen, ~220 ms until the bed confirms). Fixed, and its self-test now replays that real phone run.
- Massage mode is not limited to 3: the bed went from 3 to 4. The screen now says "Modo 4" (no "de 3").
- Taste item: the "Modo N" wording (`COPY.md`). Assumption: modes simply go up and down by one (range unknown).
- Nothing else changed.

## 1. Problem and user
- The hub's device tier must give a true PASS/FAIL; the mode label must not claim a maximum the bed doesn't have.

## 2. Scope
- **In**: `device/a06-test.sh` log parsing, its fake-adb self-test (replays real fixtures), mode label/prediction/decoder.
- **Out**: everything else (hub: "do not change anything else").

## 3. Risk lane
- [x] **Fast lane**.

## 4. Acceptance criteria

### AC-27: Mode is any number the bed reports
- `StatusDecoder.decode` keeps byte 6 as is (real sample `a50b0e00023d0401010000000c00000000` → mode 4).
- Prediction: MODE_NEXT → mode + 1 (no wrap), MODE_PREV → mode − 1, never below 1; the bed's reply corrects it.
- The screen shows "Modo N" with no maximum. Supersedes the 1→2→3→1 rule of AC-21 and "1 to 3" of AC-24.

### AC-28: The device script reads the phone's real formats
- `device/test/smoke.sh` replays the real A06 run (`adb logcat -v epoch` with padded tags and CR line ends, real
  `uiautomator dump`) and the script reports PASS with the recorded latencies; a locked phone, a screen that
  disagrees with the bed, and a slow screen still fail.

## 7a. Assumptions
- ✏️ A-17: mode keys step by one; the real range is unknown (seen 1..4).

## 8. Owner test
1. Hub: `device/a06-test.sh` on the A06 → RESULT: PASS.
2. Owner: Modo ▶ a few times while massage runs; the number follows the bed.
