# Spec 024: release STOP arrives

> Owner: Santi · Status: approved · Date: 2026-12-13 · Type: mobile
> Behaviour ordered by the hub; hazard H-12 signed by the owner (5a). Base: `main` (47cb87c, v0.1.135 accepted 2026-12-13).
> The real bed is not touched.

## 0. Owner summary
- With Bluetooth busy, the STOP after you let go could be lost [measured: 18 of 21 trials, sim bed on the A06, hub test 0.1.112].
- Now it keeps trying for up to 10 s, like PARAR does, also for two fingers, a third finger, the 60 s limit and leaving the app.
- If it still did not go out after 10 s, the PARAR key says "No se pudo parar" in red: use the physical remote.
- While it tries, no key moves the bed; only a new touch after the STOP went out.
- Taste, yours at the test: the wording and how it looks.

## Clarifications
- 2026-12-13, hub: reuse the PARAR machinery of spec 019 (10 s, message inside the PARAR key). Risks: moves something physical →
  lane physical. Closes spec 019 Q1.

## 1. Problem and user
- **Who**: the owner, in bed, holding a motor key. **Job**: the motor stops when the finger lifts, or the app says it could not.
- **Why now**: hub test 0.1.112, Bluetooth busy: a STOP that is not PARAR is not sent in 18 of 21 trials until the next press
  [measured: n=21, sim bed on the A06, hub test 0.1.112].

## 2. Scope
- **In**: every STOP that is not PARAR (release, lifting the last or one of two fingers, third finger, 60 s cap, leaving the app:
  pause, focus lost, screen off, Home; a cut gesture; the finger watchdog; a one-shot's closing STOP; the STOP after a refused
  frame), the message, simulator tests.
- **Out**: PARAR itself (spec 019, unchanged); what the real box does with a busy link (only the owner's real-bed test says it);
  a frozen screen thread.

## 3. Risk lane
- [x] **Physical lane**: moves hardware, people or energy (motors, heat, locks...).

## 4. Acceptance criteria
**End of a hold** = any of the cases in section 2 "In". **Insisting** = a STOP that is not PARAR, refused, less than 10 s since it was
first tried. 10 s [assumption, signed by the owner in H-12, the same as PARAR's H-6].

### AC-127: The STOP after any end of a hold insists while Bluetooth is busy (key)
- **GIVEN** connected and Bluetooth refusing writes **WHEN** a hold ends (any case of section 2)
- **THEN** STOP is tried again until Bluetooth accepts it, at most 10 s after its first try; once accepted it is not repeated.
- A refused motor frame (for example lifting one of two keys: the frame of the other key) ends everything, as today, and the STOP
  after it insists the same way.
- With a free link nothing changes: STOP at once.

### AC-128: While it insists nothing moves (key)
- No motor, preset or massage frame and no status query goes out while it insists.
- A key touched while it insists does nothing, also later (a finger still down, a key that fires on lift). Only a touch after the
  STOP was accepted moves the bed.
- PARAR touched while it insists: PARAR takes over (spec 019: its own frames, 10 s from the PARAR touch, its own message).
  Another stop while it insists: it keeps insisting, the 10 s do not restart.

### AC-129: It gives up after 10 s and says so (key)
- **GIVEN** 10 s since the first try and STOP not accepted **THEN** it is not tried any more, and the PARAR key shows
  "No se pudo parar" in red, like "PARAR no llegó" (spec 019 AC-92: inside the key, whole at fonts 0.9 to 1.3, nothing moves).
- It stays until a STOP or PARAR is accepted or another key is sent. "PARAR no llegó" wins if both are true. It hides
  "No se pudo enviar la orden. Se detuvo todo." (it says the opposite).
- Touching the message is PARAR.

### AC-130: Link lost or app left while it insists
- **GIVEN** it insists **WHEN** the link drops or the app goes to the background (the app lets go of the bed there)
- **THEN** it keeps its 10 s: if the link is usable again within them, STOP is the first frame sent. No message before the 10 s.
- The clock is the PARAR clock (monotonic, counts phone sleep). Nothing is kept if Android kills the app.

### AC-131: Measured on the phone, simulated bed only
- With Bluetooth busy (adb `busy_ms`) during the end of a hold: the bed gets STOP ≤ 100 ms after the link is usable again, and zero
  motor frames between the end and that STOP, for: release, lifting one of two fingers, lifting the last of two, third finger,
  the 60 s cap, leaving the app (Home). 100 ms [source: https://github.com/kristofferR/ha-adjustable-bed/blob/main/docs/beds/smartbed.md
  , profile table column "Release" = 100 ms; spec 011].
- Bluetooth busy longer than 10 s: "No se pudo parar" shows.

## 4a. Test interface
- `PararDelivery` / `BedController` (core): the STOP of [AC-127] goes through the same delivery as PARAR, with only the STOP frame and
  its own message. `BedController.stopPending` (new): PARAR or this STOP is insisting. `pararPending` keeps its meaning (PARAR only).
  `busy` is true while either insists.
- `BedRemote` (core), new optional parameter `onStopNotSent: (Boolean) -> Unit` (BLE thread, on change: show / hide "No se pudo
  parar"); new `stopPending: Boolean`. `mayMove(frame)` says no to anything but the STOP itself while it insists.
- `PararHooks.onStopNotSent: (Boolean) -> Unit` (new, default no-op).
- App: `UiState.stopNotSent`; `R.string.msg_stop_not_sent`; test tag `stop_not_sent` (inside the PARAR key).
- Sim: `Links.readyAt` (uptime when the link last became usable, 0 while not); faults as spec 019 (`busy_ms`, `drop_ms`).

## 5. Invariants and rules
- **INV-11**: for any sequence and timing of fingers (up to three), releases, the 60 s cap, refused writes, disconnects and reconnects:
  between the end of a hold and the first STOP accepted after it, zero motor, preset or massage frames; no STOP try more than 10 s
  after the first; "No se pudo parar" is shown exactly when the last such STOP expired without being accepted and nothing was
  accepted since.

**Rules touched:** none

## 5a. Hazards
| ID | Hazard | Mitigation | Test |
|---|---|---|---|
| H-12 | Problem: with Bluetooth busy, the STOP sent on release can be lost [measured: 18 of 21 trials, sim bed on the A06, hub test 0.1.112]. The sim bed stops because frames cease; the real bed stopped by itself ~1 s after a Bluetooth CUT [measured: n=1, real-bed session 2026-12-05, status-format.md]; unknown for a BUSY link. | 1. On release, the STOP keeps retrying for up to 10 s while Bluetooth is busy instead of being lost. Same for lifting one of two fingers, the third finger, the 60 s cap and leaving the app. 2. If after 10 s it still did not go out, the screen shows "No se pudo parar" in red, so he uses the physical remote. 3. While it retries, no key moves the bed; only a new touch after the STOP went out. | 4. Tested with the sim bed on the A06 with busy Bluetooth: STOP out within ≤100 ms after the link frees, no motor frame in between. 100 ms limit [source: ha-adjustable-bed smartbed.md, spec 011]. JVM: `ReleaseStopTest` "H-12 ..."; phone: `ReleaseStopSimTest` "H-12 ..." |

Signed by the owner: Santiago, 2026-12-13 · table e7bf081c

Source: `/mnt/shared/bed/hazards-release-stop-signed-2026-12-13.md` (in the bed-design chat, "Firmo" = the risk and the 4 points).
Not covered, as signed: that the real bed behaves like the sim; only his final real-bed test (from his Pixel) says that.

## 5b. Accounts and stored data
Accounts: no · Stored data: no

## 6. User-facing strings
| key | text |
|-----|------|
| `msg_stop_not_sent` | No se pudo parar |

## 7. Open questions
- none blocking.

## 7a. Assumptions
- ✏️ A-76: the real box with a busy (not cut) link stops a motor whose frames stop coming, like the sim. Shows: nothing; untested.

## 7b. Coverage matrix
| AC | Automated test | Hub test step |
|----|----------------|---------------|
| AC-127 | `ReleaseStopTest`; phone `ReleaseStopSimTest` | 8a.1, C1 |
| AC-128 | `ReleaseStopTest` | C1 |
| AC-129 | `ReleaseStopTest`, `StopNotSentNoticeTest`; phone `ReleaseStopSimTest` | 8a.1, C1 |
| AC-130 | `ReleaseStopTest`; phone `ReleaseStopSimTest` (Home) | C2 |
| AC-131 | phone `ReleaseStopSimTest` | 8a.1 |

## 8a. Hub test
1. `a06-sim-test.sh --class dev.santi.bed.sim.ReleaseStopSimTest`, then the full suite.
2. C1: hold a motor key, `busy_ms 2000` over adb, release; two fingers and lift one; three fingers; try other keys meanwhile.
3. C2: the same with Home right after the release, back within 10 s; and `busy_ms 13000` until "No se pudo parar".

## 8b. Owner test
1. Look at the message (screenshots in `proof/screenshots/s024-*`): place, size, colour, wording.
2. Real-bed smoke from the Pixel only (not the A06).

## 9. Result
- Hub test 0.1.148 (2026-12-14): ENTREGAR CON NOTAS, no blockers, no test debt. A06 full suite 77/77, `ReleaseStopSimTest` 7/7,
  0 physical touches [measured: hub, A06 + sim bed, `proof/hub-test-0.1.148.md`]. Published 0.1.148 on 2026-12-14.
- Open notes (not blocking): the capped key stays blue after the 60 s cap (cosmetic); the per-tap `topResumedActivity` check in the
  sim suite (open since spec 020); A-76 untested (only the owner's real-bed test from the Pixel can show it).
