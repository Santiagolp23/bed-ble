# Spec 017: PARAR always wins

> Owner: Santi · Status: approved · Date: 2026-12-06
> Approved by the hub (ADR 0019); owner decision 2026-12-06: fix before merging 011..016 to main.
> Base: `iter/016-close`. No other features. The real bed is not touched.

## 0. Owner summary
- If you touched a key and PARAR almost together while Bluetooth was struggling, the bed could move after PARAR. Not any more.
- After any stop, only a new touch can move the bed. A finger left resting on a key does nothing, also after reconnecting.
- Same for presets (Plana, Gravedad cero…): one you were already touching when you hit PARAR no longer starts when you lift.
- Nothing else changes: lifting still stops at once, and two keys together still work.

## 1. Problem and user
- **Who**: the owner, in bed. Hazard H-1 (review-notes.md, spec 016 extra pass); same ordering since spec 008.
- **Root cause**: a press waits in the Bluetooth thread's queue and a stop jumps that queue. When the press finally runs,
  it only asks "is that finger down?", never "was there a stop since that finger went down?".

## 2. Scope
- **In**: motor keys and presets (FLAT, ZERO_G, LOUNGE, TV_PC, ANTI_SNORE, MEMORY) after a stop; simulator faults to test it.
- **Out**: massage and light keys sent late (listed below, not changed); the real bed; merging.

### Commands that can go out late
| what | before | now |
|---|---|---|
| motor key queued behind a busy BLE thread | motor starts after PARAR, until the finger lifts | dropped |
| preset queued the same way | preset travels after PARAR | dropped |
| preset under a finger that was down before the stop (fires on lift) | preset travels after PARAR | dropped |
| motor/preset frame in the write retry loop (6 tries, 15 ms apart: `BleLink`) | retried after PARAR | retry ends, STOP goes out |
| key touched before the (re)connection completed, still queued | could run once connected | dropped |
| massage or light key queued the same way | sent late | unchanged (spec 019 AC-95: PARAR now drops the massage ones) |
| status query `00b0` (timers) | may be sent late | unchanged (reads only) |
| STOP after a one-shot or PARAR (timer) | dropped by any later stop or press | unchanged |

Nothing is stored to be sent on reconnect, except PARAR itself for 10 s (changed by spec 019, AC-89).

## 3. Risk lane
- [x] **Fast lane** (reversible, no money/auth/personal data). Review forced.

## 4. Acceptance criteria
**Stop** = PARAR, gesture cancel (ACTION_CANCEL, slid off), second finger outside motor keys or third finger while a motor
key is pressed, focus lost, pause, screen off, background, disconnect, 60 s cap, write failure.
Lifting a finger is not a stop. **Fresh press** = a finger that went down after the stop, with the app connected.

### AC-74: PARAR beats a queued key
- **GIVEN** the BLE thread busy and a motor key or preset already touched and queued
- **WHEN** PARAR is touched (the key's finger still down or not)
- **THEN** no motor or preset frame goes out after PARAR. Same for every other stop.
- **Owner decision 2026-12-06 (option 1 of 2, `/mnt/shared/bed/decision-stop-load-2026-12-06.md`):** the 100 ms STOP limit (spec 011) applies
  with the phone under normal load. Under artificial CPU overload the time is measured and reported as information; it never
  fails. What still blocks at any load: the bed must stop, and nothing may keep moving after PARAR's STOP.
  v0.1.93: no load worst 3 ms (n=65); 24 processes 151 ms motor (n=7), 171 ms preset (n=4); 64 processes 705 ms preset (n=5)
  [measured: A06 + sim bed, `/mnt/shared/bed/device-proof/0.1.93-sim/hub-test-0.1.93.md`].

### AC-75: A finger still down after a stop does nothing
- Not while it stays down, not when it lifts (preset), not after a (re)connect, not when another finger lifts.

### AC-76: A stop ends a retry
- **GIVEN** a motor or preset frame being retried **WHEN** a stop comes **THEN** that frame is never written; STOP is.
  STOP, massage and light frames keep all their tries (spec 019 AC-95: a massage frame does not survive PARAR).

### AC-77: What stays
- A fresh press after a stop works, even while the stop is still queued or the old finger is still down.
- Lifting one finger never drops another finger's queued press. Release → STOP <= 100 ms (spec 011). A-35 (spec 013): lifting
  one of two opposite keys restarts the other; not if a stop happened.

### AC-78: On the phone, simulated bed
- The sim can stall its next write and drop/restore its link. AC-74 (motor, preset) and AC-75 (reconnect) run there.

## 4a. Test interface
- `BedRemote` (core): all the wiring between touches and `BedController` (was in `BedViewModel`).
  `BedRemote(queue: BleQueue, scheduler: Scheduler, sink: FrameSink, ready: () -> Boolean, screenOn: () -> Boolean, ...)`.
  UI thread: `onTouch(action, pointerId, onMotorKey, eventTime)` (raw event, first), then what the screen does in that same
  event (`press(cmd)`, `release(cmd)`, `stopAll()`, `stop(why)`), then `onTouchDone()`.
  BLE thread: `onConnected(Boolean)` (link state CONNECTED or not), `linkLost()`.
- `BleQueue`: `post`, `postFirst`. Test double: one BLE thread whose queue only runs when it is not busy.
- `WriteRetry(mayMove: (ByteArray) -> Boolean, sleep: (Long) -> Unit).send(frame, write: (ByteArray) -> Boolean)`; throws
  `StopRequested` when a moving frame may no longer go out, `IOException` after 6 refused tries. In production
  `mayMove = remote::mayMove`, around every write.
- A preset is pressed on lift: `onTouch(UP)` then `press(FLAT)`. A press with no touch event (TalkBack) counts as fresh.

## 5. Invariants
- **INV-9**: for any sequence and timing of press / lift / PARAR / second and third finger / disconnect / reconnect / write
  retry: after a stop, zero motor or preset frames until a fresh press, and then only bits of keys pressed after that stop.

**Rules touched:** none

## 6. User-facing strings (owner owns them)
- none.

## 7a. Assumptions
- ✏️ A-44: a frame Android accepted but had not yet transmitted is lost when the link drops (not testable without the real bed).

## 8. Owner test
1. Hub: `a06-sim-test.sh --class dev.santi.bed.sim.PararWinsTest`, then the full suite → PASS.
2. Owner (real bed, when the hub says): hold a key, touch PARAR with another finger, keep the first one down → it stops and stays stopped.
