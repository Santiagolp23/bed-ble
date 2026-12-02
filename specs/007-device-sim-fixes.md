# Spec 007: fixes from the first A06 run of the simulated-bed suite (v0.1.40)

> Owner: Santi · Status: approved · Date: 2026-12-01
> Evidence: `/mnt/shared/bed/device-proof/0.1.40-sim/` (logcat, real runner output, 4 videos).

## 0. Owner summary
- The phone run of v0.1.40 had 37 of 45 tests red; the app itself held every key correctly (all 32 holds kept
  the motor going for the full time; the 35 s ones stopped at 30 s, the safety cap).
- Most failures were the tests' own fault (fake touches landing on the wrong key, counting a normal STOP as early).
  Tests now touch the screen like a real finger. One small app glitch fixed: "Sin respuesta de la cama" flashed
  after a long hold.
- B1: with the screen timeout ruled out (30 min on the A06), the 30 s cap is the likely cause. Decide: keep 30 s?
- Nothing else changed in the app.

## 1. Problem and user
- The hub's device-sim tier must give a trustworthy PASS/FAIL; each failure classified as test bug or app bug.

## 2. Scope
- **In**: on-device tests (system touches, assertions), `restartSilence` (B4), lifecycle logging, script pieces.
- **Out**: motor timing, the 30 s cap (owner decision), anything on the real bed.

## 3. Risk lane
- [x] **Fast lane**.

## 4. Acceptance criteria
No new criteria. Regression test `B4` (core): silence the app caused (no queries during a hold) is not STALE.
AC-34/AC-35 on-device tests are reworked to drive the phone like a finger (see section 6).

## 6. Failure table (v0.1.40 run)
| Failure | Kind | Evidence | Fix |
|---|---|---|---|
| 32× HoldTest "STOP at +60–90 ms" | test bug | logcat: STOP 2 ms after `tap=HEAD_UP` is the pre-emption of the Encender/apagar key tapped 100 ms before (AC-7); every hold then sent frames for its full length (span 0.9/4.8/15.0 s, 35 s → 29.7 s + cap STOP) | setup waits out the key's STOP; STOPs before the first motor frame are not counted |
| HoldTest BOTH_DOWN 35 s "No compose hierarchies" | not app (unexplained) | process alive (same PID); hold correct; activity left the screen 0.75 s after the cap (video 3 @175.5 s); not seen in the 7 other 35 s holds | lifecycle now logged (`BedUi life=…`); 35 s only once |
| PARAR while held: "HEAD_UP kept coming" | test bug | logcat: the hold ended by itself at +357 ms (no tap), then the second injected finger re-pressed HEAD_UP (`tap=HEAD_UP` right after `tap=STOP`) | real two-finger system touch |
| Background mid-hold: "no STOP within 500 ms" | test bug | STOP came with the pause (focus/pause STOPs at 596.011/.060/.274); the 0.65 s were Android's Home transition, timed from before `pressHome()` | STOP must come ≤150 ms after the app is paused |
| LOUNGE "never reached the bed" | test bug | logcat: the tap aimed at Lounge arrived as `tap=MASSAGE_MODE_PREV` | system touches at the key's real screen position |
| Timer cycle "massage on" timed out | test bug | logcat: the tap aimed at Encender/apagar arrived as MODE_PREV then TIMER; video 4 @18 s: Modo ◀ stuck pressed | same |
| ScreenTest "only 24 keys" | test bug | 24 is right (8 hold + 7 + 8 massage + PARAR) | checks the exact set |
| "Sin respuesta de la cama" right after a long hold | app bug (B4) | logcat: `src=STALE` 1.3 s after the 30 s cap (queries are skipped while holding) | `restartSilence()` when polling resumes |

## 7a. Assumptions
None.

## 8. Owner test
1. Hub: `a06-sim-test.sh` → RESULT PASS (about 8 min, or class by class).
2. Owner: decide the 30 s hold cap (keep, or longer: a full head raise may take more than 30 s).
