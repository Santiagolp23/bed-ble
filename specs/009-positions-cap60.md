# Spec 009: 60 s hold limit, head/foot position on screen, device-test fixes (A06 sim run of v0.1.47)

> Owner: Santi · Status: approved · Date: 2026-12-01

## 0. Owner summary
- Hold limit is now 60 s (your decision); the message says "máximo 60 segundos seguidos".
- The screen shows the real head and foot position as numbers ("Cabeza 119 · Pies 118"); no bar or % until we
  measure the maximum. They keep updating while you hold a key (the app asks the bed once a second between frames).
- PARAR stops a moving preset on the real bed (you saw it); the simulated bed now behaves the same.
- Two failing phone tests were test problems (a touch the system refused, taps lost while the screen animated); fixed.
- To check on the real bed (hub, short): does asking for the position during a hold disturb the movement? (A-25)
- Hub test of v0.1.52: holds all fine; the final number came late and big fonts split words; fixed in spec 010.

## 1. Problem and user
- Owner decisions after v0.1.47: 60 s cap; see the bed's position. Hub run: 2 test failures.

## 2. Scope
- **In**: cap, position decode + display, hold-time queries, FakeBed positions and preset rule, device tests.
- **Out**: a position bar or % (maximum unknown), anything else.

## 3. Risk lane
- [x] **Fast lane**.

## 4. Acceptance criteria

### AC-36: Head and foot position
- `StatusDecoder.positions` reads bytes 9-10 (head) and 11-12 (foot), big-endian, from real replies (flat 0/12,
  Zero-G on the way 73/73, stopped half-way 119/118). The screen shows "Cabeza N" / "Pies N", "–" until known.

### AC-37: The simulated bed reports positions the same way
- FakeBed replies carry its head/foot in bytes 9-12, flat foot = 12, rising while a motor key is held.

### AC-38: Any key press stops a moving preset
- In FakeBed (from the real bed, Q1): a key press, including PARAR's massage-off, stops a preset; a plain STOP and
  a status query do not.

### AC-39: Position updates during a hold without disturbing it
- `HoldQueries`: at most one status query per second [assumption], 150 ms [assumption] after a motor frame; motor frames stay exactly every
  300 ms (fake clock); none after release. On the phone: the head number rises during a 5 s hold, frames stay under
  450 ms [assumption], warns only, apart, and the number stops changing after release.

## 6. Failure table (v0.1.47 run)
| Failure | Kind | Evidence | Fix |
|---|---|---|---|
| Slide-off: "the system refused the injected touch" | test | the hub's manual `input swipe` was accepted and stopped the motor | the test drives the slide with the system's own `input swipe` and times STOP from the edge crossing |
| Slide-off STOP ~0.4 s after leaving the key (hub's estimate) | not an app delay | with the A06 layout the key's top edge is near y ≈ 350 px, so the swipe left it at ~1.68 s, not 1.46 s; STOP at 1.85 s ≈ 0.17 s later; a JVM test (B5) shows the hold ends at the visible edge (keys > 48 dp get no extended touch area) | device test now measures it (must be < 250 ms) |
| ScreenTest: "massage on" timed out | test | logcat: no `tap=` at all after "Conectada"; focus arrived ~1 s before; taps injected during the window's open animation were lost | animations off during the run (restored after); tests wait for window focus and idle |

## 7a. Assumptions
- ✅ A-24: hold cap 60 s (owner, 2026-12-01).
- ✏️ A-25: the real box tolerates a status query between motor frames during a hold (sim: cadence unaffected).
- ✏️ A-26: position maximum unknown; the sim maps its 0..100 to 0..240 raw units.

## 8. Owner test
1. Hub: `a06-sim-test.sh` → RESULT PASS; real-bed short check of A-25 if the owner approves.
2. Owner: hold Subir cabeza and watch "Cabeza N" grow; release, it stops.
