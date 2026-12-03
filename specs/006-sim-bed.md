# Spec 006: simulated bed, on-device tests on the A06, owner bugs B1–B3

> Owner: Santi · Status: approved · Date: 2026-12-01
> Owner direction: stop features; explore and test on the real phone against a SIMULATED bed, never the real one.

## 0. Owner summary
- New "Cama SIMULADO" app (installs next to the real one): same screen, fake bed inside; all exploring and
  automatic tests now run on the A06 against it, never the real bed.
- B1 (hold stops): JVM checks rule out screen updates; prime suspects are the 30 s safety cap and the screen
  timing out while the finger is still. The on-phone tests (1/5/15/35 s holds) will show which; not fixed blind.
- B2: mode and intensity no longer guess; the key shows "…" until the bed answers (~0.2 s). B3: "Descanso" → "Lounge".
- Open question for you: does PARAR stop a preset that is moving (Plana etc.)? Unknown on the real bed (see Q1).

## 1. Problem and user
- v0.1.34 bugs found by the owner; testing on the real bed costs energy and moves motors with people around.

## 2. Scope
- **In**: `FakeBed` (core), `sim` flavor (`dev.santi.bed.sim`), on-device instrumented suite, `device/a06-sim-test.sh`,
  `device/a06-hold.sh`, B2 and B3 fixes, real-bed script reduced to a final smoke, tiers in CLAUDE.md.
- **Out**: new features; any change to motor timing or the 30 s cap without the owner (B1 cause first).

## 3. Risk lane
- [x] **Fast lane**.

## 4. Acceptance criteria

### AC-29: FakeBed motors follow the dead-man rule
- A motor moves (position 0..100, ~25 s full travel [assumption]) only while its frames arrive; it stops within one period
  (≤ 320 ms [assumption]) after the last frame and at once on STOP. HEAD+FOOT moves both. Every received frame is recorded with
  its time and name (`frames`) and logged.

### AC-30: FakeBed presets travel to their target
- A preset frame makes head/foot/tilt travel to fixed targets at motor speed; the same preset again or any motor
  frame stops it. STOP does not stop it (the official app sends STOP 105 ms after every preset; see Q1).

### AC-31: FakeBed massage follows the capture
- Replies to `00b0` after ~200 ms [assumption; spec 005 saw ~220 ms on the real bed] in the exact 17-byte format. Toggle on → 599 s (counts down 1/s, off at 0) with the
  remembered levels (first time head 0, foot 1); timer 10 → 20 → 30 → off; HEAD+/FOOT+ from off start 599 s with that
  level 1; levels step 0 → 1 → 3 (down 3 → 1 → 0); mode 1..4 wraps both ways; ALL_MASSAGE_OFF → off; light toggles.

### AC-32: No guessed values for mode and intensity (B2)
- After a mode or intensity key the screen keeps the last bed value and marks that field pending ("…") until the bed
  replies; only on/off and the timer cycle are predicted. Supersedes AC-21 (levels, mode) and AC-27 (mode +1).

### AC-33: "Lounge" (B3)
- The lounge preset key reads "Lounge".

### AC-34: Hold-to-move survives everything but release, cancel and the cap (B1)
- On the A06 (sim): holds of 1, 5, 15 s on every motor key, with massage running (status updates every 2 s), send
  that motor's frame every ~300 ms (no gap > 450 ms [assumption], warns only) for the whole hold, no STOP before release, STOP ≤ 100 ms after
  release (spec 011, sourced; was 300 ms); a 35 s hold stops at 30 s (cap). Sliding off or sending the app to the background stops at once.
  JVM: a hold survives recompositions (status, highlight, message).

### AC-35: Every key works on the phone (sim)
- Each tap key sends its frame; PARAR sends STOP (+ massage off) in every state; mode wraps 4 → 1 and the screen
  shows the bed's mode; levels follow the bed; timer cycle shown; everything fits on the A06 screen; no split words.

## 4a. Test interface
- `bed.core.FakeBed(scheduler, replyLatencyMs = 200, log: (String) -> Unit = {}, notify: (ByteArray) -> Unit = {})`:
  `receive(frame: ByteArray)`, `start()` (50 ms motion tick, 1 s countdown), `frames: List<FakeBed.Frame(t, name, hex)>`,
  `head`, `foot`, `tilt` (Double 0..100), `massageOn`, `secondsLeft`, `mode`, `headLevel`, `footLevel`, `light`.
- `MassagePredict.after` for MODE_* and level keys returns the status unchanged in those fields;
  `MassageState.pending: BedCommand?` (key waiting for the bed), cleared by an accepted reply.

## 5. Invariants and rules
- **INV-4**: in FakeBed, for any sequence of motor frames, no motor position changes more than 320 ms after the last
  frame of that motor (or after a STOP), and positions stay in 0..100 for any frame sequence. Presets are outside the
  320 ms rule: they travel on after STOP by design (AC-30, A-21).

**Rules touched:** none

## 7. Open questions
- [ ] Q1 (safety, for the owner): does STOP (PARAR) halt a moving preset on the real bed? Evidence says no (the official
  app sends STOP 105 ms after each preset and presets keep moving). Safe check: press Plana, then PARAR after 1 s.

## 7a. Assumptions
- ✅ A-18: modes 1..4 wrap (owner, v0.1.34).
- ✏️ A-19: intensity levels are 0, 1, 3 (seen on the bed); the sim uses them.
- ✏️ A-20: motor full travel ~25 s; preset targets and memory position are made up for the sim.
- ✏️ A-21: STOP does not stop presets (AC-30), from the official app's frame sequence. (Refined in spec 009 with real-bed evidence: a plain STOP does not, any key press does; Q1 answered.)

## 8. Owner test
1. Hub runs `device/a06-sim-test.sh` on the A06: RESULT PASS, video in device-proof.
2. Owner (sim app, no bed): hold each Subir/Bajar 15 s; try Modo ▶ to 4 and back to 1; find Lounge.
