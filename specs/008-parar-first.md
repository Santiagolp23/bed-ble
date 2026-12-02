# Spec 008: PARAR jumps the queue; two device-test fixes (A06 sim run of v0.1.45)

> Owner: Santi · Status: approved · Date: 2026-12-01

## 0. Owner summary
- On the phone (simulated bed), every hold test passed: all 8 keys hold 1, 5 and 15 s for the full time; 35 s stops at 30 s.
- PARAR (and the STOP sent when a finger leaves a key) now goes ahead of anything already waiting to be sent.
- Two failing tests were the tests' fault (a timing measured from the wrong moment, a fake finger slid off the screen); fixed.
- Still pending your decision: keep the 30 s hold limit, or longer? Nothing else changed.

## 1. Problem and user
- The hub's device-sim tier: 2 of 13 non-hold tests failed on v0.1.45.

## 2. Scope
- **In**: `BedViewModel` posts STOP/PARAR at the front of the BLE queue; KeysTest timing; CancelTest slide-off;
  one output folder per device run.
- **Out**: the 30 s cap (owner), anything on the real bed.

## 3. Risk lane
- [x] **Fast lane**.

## 4. Acceptance criteria
No new criteria; AC-34/AC-35 on-device tests corrected (section 6).

## 6. Failure table (v0.1.45 run)
| Failure | Kind | Evidence | Fix |
|---|---|---|---|
| PARAR during massage: "STOP 152 ms after PARAR" | test (timing) + app hardening | the run's logcat was overwritten by the hold run; the test started its clock before looking PARAR up on screen, which waits for the screen to settle while massage updates arrive; in the app, PARAR waited behind anything already queued on the BLE thread | test times from the injected finger-down; app posts STOP/PARAR at the front of the queue; each device run now keeps its own folder |
| Slide-off: "the system refused the injected touch" | test bug | the test moved the finger 1500 px down from Subir cabeza (y ≈ 500 px) on a 1600 px screen: off the display | slide onto another key (Memoria), still on screen |

## 7a. Assumptions
None.

## 8. Owner test
1. Hub: `a06-sim-test.sh` class by class → RESULT PASS.
2. Owner: decide the 30 s hold limit.
