# Spec 013: position in percent, two motor keys at once

> Owner: Santi · Status: approved · Date: 2026-12-03
> Approved by the hub (low-risk, ADR 0019). Base: `iter/012-icon` (v0.1.65, hub test round 3 passed).
> Owner request 2026-12-03: "Sí está bien en porcentajes y también quiero poder tocar 2 botones al mismo tiempo;
> claramente si son contrarios del mismo motor se cancela y no hace nada". Reverses ✅ A-31 (spec 011) for motor
> keys only (owner decision 2026-12-03). No other features.

## 0. Owner summary
- Head and foot position now show as a percentage: "Cabeza 45 %", "Pies 0 %". 100 % = the highest point measured on
  your bed (head 3948, foot 2294). The raw number stays in the log.
- You can hold two motor keys at once (e.g. Subir cabeza + Bajar pies): both motors move together.
- Two opposite keys of the same motor (e.g. Subir + Bajar cabeza) cancel: that motor does not move.
- Lift one finger: its motor stops at once, the other keeps going. Lift both: STOP, as today.
- A second finger on anything else (PARAR, a preset, empty space), or a third finger anywhere, still stops everything.
- To try on the real bed (needs your OK): combined keys other than "Ambos" (e.g. head up + foot down) were only
  tried in the simulator.

## 1. Problem and user
- **Who**: the owner, lying in bed, phone in one hand or two.
- **Job**: read how far up head and foot are; move head and foot together in different directions.
- **Why now**: raw numbers (0..3948) mean nothing; the maxima were measured on 2026-12-02. Owner asked for two keys.

## 2. Scope
- **In**: percent display (core conversion + UI + log), multi-hold of up to 2 motor keys (core controller, touch
  guard, motor-key areas for the guard, view model wiring), FakeBed modelling combined frames and the measured raw
  range, JVM + Robolectric + on-device sim tests.
- **Out**: the real bed (no real-bed run without the owner's OK), presets, massage, layout changes beyond the two
  position labels, any change to one-key behaviour (AC-3..AC-7, AC-41..AC-51 stay as they are).

## 3. Risk lane
- [x] **Fast lane** (reversible, no money/auth/personal data). Safety-relevant (motor control): review forced
  (`REVIEW=force`).

## 4. Acceptance criteria

### AC-52: Position as percent
- Core: `PositionPercent.head(raw)` = round(raw × 100 / 3948), `PositionPercent.foot(raw)` =
  round((raw − 12) × 100 / (2294 − 12)); clamped to 0..100, whole numbers (half rounds up).
  Max head 3948, foot 2294 [measured: n=1, real bed 2026-12-02, `/mnt/shared/bed/status-format.md`]; foot flat
  reads 12 [measured: n=1, flat capture `docs/captures/capture-preset-stop-2026-12-01.log`, 0x000c] (A-34).
  Examples: head 0 → 0, 1974 → 50, 3948 → 100; foot 12 → 0, 1153 → 50, 2294 → 100, 0 → 0.
- UI: the labels `pos_head` / `pos_foot` read "Cabeza <n> %" / "Pies <n> %"; unknown stays "Cabeza –" / "Pies –".
- Log: every position change logs `BedUi pos head=<raw> foot=<raw> pct=<head%>/<foot%>` (raw value kept).

### AC-53: Above the measured max
- A reading above the max shows 100 % and logs `BedUi pos-over-max <head|foot>=<raw> max=<max>` once per reading
  that is over (the max is n=1). `PositionPercent.head(4100)` = `Percent(100, overMax = true)`.

### AC-54: Two motor keys send one combined frame
- Core: while two motor keys are held, the controller sends ONE frame every 300 ms whose motor byte (byte 5) is the
  bitwise OR of the two keys' motor bits [source: `docs/okin-cb2442-codes.md` codes]. The second key's press sends
  the combined frame at once (0 ms) and the 300 ms cadence restarts from it.
- Expected motor byte for every pair (– = nothing left, AC-55):

| pair | byte | pair | byte | pair | byte | pair | byte |
|---|---|---|---|---|---|---|---|
| HEAD_UP+HEAD_DOWN | – | HEAD_DOWN+FOOT_UP | 06 | FOOT_UP+BOTH_DOWN | 02 | BOTH_UP+BOTH_DOWN | – |
| HEAD_UP+FOOT_UP | 05 | HEAD_DOWN+FOOT_DOWN | 0a | FOOT_UP+TILT_UP | 14 | BOTH_UP+TILT_UP | 15 |
| HEAD_UP+FOOT_DOWN | 09 | HEAD_DOWN+BOTH_UP | 04 | FOOT_UP+TILT_DOWN | 24 | BOTH_UP+TILT_DOWN | 25 |
| HEAD_UP+BOTH_UP | 05 | HEAD_DOWN+BOTH_DOWN | 0a | FOOT_DOWN+BOTH_UP | 01 | BOTH_DOWN+TILT_UP | 1a |
| HEAD_UP+BOTH_DOWN | 08 | HEAD_DOWN+TILT_UP | 12 | FOOT_DOWN+BOTH_DOWN | 0a | BOTH_DOWN+TILT_DOWN | 2a |
| HEAD_UP+TILT_UP | 11 | HEAD_DOWN+TILT_DOWN | 22 | FOOT_DOWN+TILT_UP | 18 | TILT_UP+TILT_DOWN | – |
| HEAD_UP+TILT_DOWN | 21 | FOOT_UP+FOOT_DOWN | – | FOOT_DOWN+TILT_DOWN | 28 | FOOT_UP+BOTH_UP | 05 |
- Frame = `05 02 00 00 00 <byte> 00`. A single key's frame is unchanged (its table row).

### AC-55: Opposite directions of one motor cancel
- Per motor (head, foot, tilt): if the held keys ask for both up and down, that motor gets no bit. BOTH counts as
  head + foot. If no bit is left, no motor frame is sent; if a motor frame had been sent since the last STOP, one
  STOP goes out at once (once, not every tick). The keys stay held: releasing one of them brings the other's
  motor back on the next frame (A-35).

### AC-56: Releasing one of two keys
- Core: `release(k)` of one of two held keys sends the frame without k's bits in the same call (0 ms); no frame with
  k's bits after it. Phone (sim): next frame without k's bits ≤ 100 ms after the lift [source: ha-adjustable-bed
  smartbed.md, "Release" = 100 ms, as spec 011]; 0 frames with k's bits after the lift.
- Releasing the last key sends STOP at once (AC-41, unchanged).

### AC-57: A second finger that is not on a motor key stops everything
- A second finger landing outside every motor key (PARAR, a preset, a massage key, a caption, empty space) ends
  every hold at once (`why=new-down`, as A-31 today). PARAR keeps its own action (STOP + massage off).
- `TouchGuard.onTouch(POINTER_DOWN, id, onMotorKey = true)` with one hold bound does not end it.
- **Owner decision 2026-12-06 (`/mnt/shared/bed/decision-stop-load-2026-12-06.md`):** the 100 ms STOP limit (spec 011) applies with the
  phone under normal load; under artificial CPU overload the time is only reported and never fails. At any load it still
  blocks if the bed does not stop or anything keeps moving after PARAR's STOP. Measurements: spec 017, AC-74.

### AC-58: Max two motor keys; a third finger stops everything
- A third finger down anywhere while a hold is bound ends every hold at once (`why=third-finger`), and its press, if
  on a motor key, starts nothing (`bind` refuses while 3 or more fingers are down). Core: `add()` with two keys
  already held = `cancel()` (STOP). (A-32.)

### AC-59: Every other end applies to the whole multi-hold
- ACTION_CANCEL, focus lost, pause, screen off (HoldWatch), the watchdog (any held key's finger no longer down) and
  send failure stop every held key at once: STOP ≤ 100 ms (spec 011), no motor frame after.
- 60 s cap: counted from the first key of the multi-hold; adding a second key or releasing one does not restart it
  while a key stays held (A-36). At the cap: one STOP, `CapReached`, no motor frame after.

### AC-60: The simulated bed moves both motors
- FakeBed decodes any frame `05 02 00 00 00 <bits> 00` with only motor bits (0x3f) as a motor frame; it moves each
  motor whose bit is set (both bits of one motor set = that motor still), and a motor whose bit is absent stops at
  once (a motor frame is the full key state; STOP = no bits). Frames not in the code table are logged by parts,
  e.g. `HEAD_UP+FOOT_DOWN`; table frames keep their names (05 = `BOTH_UP`).
- Raw positions use the measured range: head 0..100 % ↔ 0..3948, foot 0..100 % ↔ 12..2294 (closes spec 009 ✏️
  A-26 for the sim).

### AC-61: Phone run (sim) for two keys
- `MultiHoldTest` (androidTestSim), touches by `SystemTouch` as one coherent gesture (pointer 0 DOWN, pointer 1
  POINTER_DOWN, ... ; no shell `input`): (a) every pair of AC-54: combined frames carry the table byte, opposite
  pairs send no motor frame, and FakeBed shows both motors moving (or the cancelled one still); (b) release one
  then the other: AC-56 limits, `BedProof MEASURE multi-release-one ...` and `MEASURE multi-release-last ...`;
  (c) second finger on PARAR and on a preset while one key is held, and a third finger on PARAR while two are held:
  STOP ≤ 100 ms, 0 motor frames after; (d) third finger (on a motor key and on empty space): STOP ≤ 100 ms, 0 motor
  frames after while the fingers stay down; (e) cap once with two keys: STOP at 60 s, 0 frames after.
  A rejected injection fails as TOOL (`InjectGuard`), never as an app result.

## 4a. Test interface
- `bed.core.PositionPercent`: `HEAD_MAX = 3948`, `FOOT_MAX = 2294`, `FOOT_FLAT = 12`;
  `head(raw: Int): Percent`, `foot(raw: Int): Percent`; `data class Percent(val value: Int, val overMax: Boolean)`.
- `bed.core.MotorBits`: `combine(keys: Collection<BedCommand>): ByteArray?` (null = no bit left; non-motor keys
  ignored), `bits(frame: ByteArray): Int?` (the motor byte, or null if the frame is not a motor/STOP frame),
  `name(bits: Int): String` (table name if the frame is in the table, else one part per motor in the order
  HEAD, FOOT, TILT joined by `+`, e.g. `HEAD_UP+FOOT_DOWN`, 15 = `HEAD_UP+FOOT_UP+TILT_UP`; 0 = `STOP`).
- `bed.core.BedController`: `add(cmd)` = a second motor key alongside the held one (no held motor: same as
  `press`; already held: no-op; two held: `cancel()`); `held: Set<BedCommand>`; `release(cmd)` of one of two;
  `ControllerEvent.Released(cmd)` when one of two is released. `press(cmd)` keeps pre-empting (AC-7).
- `bed.core.TouchGuard`: `onTouch(action, pointerId, onMotorKey: Boolean = false)`;
  `bind(cmd, token, alongside: Boolean = false)` (alongside = keep the other alive binding, max 2; false = replace,
  as today; refuses with 3+ fingers down); `held(): Set<BedCommand>` (bound and finger still down);
  `unbind(cmd)`; `onEnd(cmd, why)` once per ended hold, `why` ∈ up | cancel | new-down | third-finger.
- `bed.core.KeyAreas`: `set(cmd, left, top, right, bottom)` (window px), `remove(cmd)`, `at(x, y): BedCommand?`.
- `bed.core.FakeBed.Frame.hex` carries the combined frame; `FakeBed.head/foot/tilt` (0..100) move per AC-60.
- App: `UiState.held: Set<BedCommand>` (keys lit); `BedActions.onMotorKeyBounds(cmd, l, t, r, b)` (default no-op).
- Device: `dev.santi.bed.sim.MultiHoldTest`; `Proof.measure(...)` lines as AC-61.

## 5. Invariants
- **INV-7**: for any random sequence of press / add / release / cancel / tick steps over the 8 motor keys, every
  motor frame sent equals `MotorBits.combine(held)` at that moment, never carries a bit of a key not held, at most
  2 keys are ever held, and after the last key ends nothing but STOP goes out.
- **INV-8**: for any raw value (Int range 0..65535), `PositionPercent.head/foot(raw).value` is in 0..100 and
  `overMax` is true exactly when raw > max.

**Rules touched:** none

## 6. User-facing strings (owner owns them)
| key | text |
|-----|------|
| `pos_head` | Cabeza %1$d % |
| `pos_foot` | Pies %1$d % |

## 7. Thresholds
| where | value | tag | effect |
|---|---|---|---|
| release one / last key → next frame / STOP | 100 ms | [source: ha-adjustable-bed smartbed.md "Release"] | fails |
| frames with a released key's bits after its lift | 0 | [source: same, "invalidate every callback"] | fails |
| frame repeat | 300 ms | [source: docs/okin-cb2442-codes.md] | fails (core) |
| hold cap | 60 s | owner decision 2026-12-01 (spec 009) | fails |
| head / foot max | 3948 / 2294 | [measured: n=1, real bed 2026-12-02] | display only |

## 7a. Assumptions
- ✅ A-32: at most 2 motor keys; a third finger anywhere stops everything (hub default; taste item for the owner).
- ✏️ A-33: the real box accepts combined frames other than 05 / 0a (09, 06, 11..2a) and drives each motor per bit,
  stopping a motor as soon as its bit leaves the frame. Untested on the real bed; needs the owner's OK to try.
- ✅ A-34: 0 % = the flat reading (head 0, foot 12), so a flat bed shows "Pies 0 %" (not 1 %). Taste item.
- ✅ A-35: with two opposite keys held, lifting one starts the other's motor again (it is still held). Taste item.
- ✅ A-36: the 60 s cap counts from the first key while any key stays held (a partial release does not restart it).

## 8. Owner test
1. Hub: `a06-sim-test.sh --class dev.santi.bed.sim.MultiHoldTest` → PASS and `MEASURE multi-*` lines; then the full
   run → RESULT PASS.
2. Owner (sim app, "Cama SIMULADO"): positions read "Cabeza 0 %" / "Pies 0 %" flat; hold Subir cabeza + Bajar pies
   with two fingers → both numbers change; Subir + Bajar cabeza → nothing moves; lift one finger → its motor stops.
3. Real bed (only with your OK): "Ambos" plus one combo (Subir cabeza + Bajar pies, 3 s) to check A-33.
