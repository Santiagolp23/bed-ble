# Spec 019: PARAR arrives

> Owner: Santi · Status: approved · Date: 2026-12-08 · Type: mobile
> Behaviour ordered by the hub; hazards H-5 to H-9 signed by the owner (5a). Base: `main` (0537874). The real bed is not touched.

## 0. Owner summary
- If PARAR cannot reach the bed, the screen says "PARAR no llegó". The app remembers it for 10 s and sends it as soon as it reconnects.
- With Bluetooth busy, PARAR keeps trying for up to 10 s before telling you it did not arrive.
- After PARAR, nothing touched before it can turn massage on, and a third finger never moves the bed.
- "Apagado" only shows if the order to turn massage off went out.
- Taste, yours at the test: where the message goes and how it looks.

## Clarifications
- Unchanged since spec 001. 2026-12-08, owner: "PARAR no llegó" is the wording; the hub's change to H-5 (another touch does not cancel the
  remembered PARAR) accepted. Risks: moves something physical → lane physical.

## 1. Problem and user
- **Who**: the owner, in bed, with a preset travelling. **Job**: PARAR stops it, or says that it could not.
- **Why now**: `docs/mutation-2026-12-07.md` section C and spec 018 section 5b reproduced five ways PARAR is lost or undone.

## 2. Scope
- **In**: PARAR with no connection, PARAR with Bluetooth busy, third finger with Bluetooth busy, massage after PARAR, the message, simulator faults.
- **Out** (owner has not decided): leaving the app does not stop a preset; frozen screen thread; connecting to another bed; second touch on PARAR.
  Also out: the STOP of a plain release, slide-off, pause... still gives up after its 6 tries (not in the signed list; section 7).
- **Changes spec 017**: "Nothing is stored to be sent on reconnect" (now: PARAR, 10 s); a massage key waiting or being retried no longer survives PARAR (AC-76).

## 3. Risk lane
- [x] **Physical lane**: moves hardware, people or energy (motors, heat, locks...).

## 4. Acceptance criteria
**PARAR sequence** = STOP, all-massage-off, and STOP 105 ms later. **Arrived** = Bluetooth accepted all three. **Pending** = touched, not arrived, less than
10 s since the touch. 10 s [assumption, owner-approved default, signed in H-5 and H-9].

### AC-89: PARAR with no connection is remembered (key)
- **GIVEN** no connection (lost, or the app just opened and not connected yet) **WHEN** PARAR is touched
- **THEN** the screen says "PARAR no llegó" at once, and if the link comes back within 10 s of the touch the PARAR sequence is the first thing sent.
- If the link drops before the whole sequence was accepted: the same, and the sequence starts again from its first STOP.

### AC-90: While PARAR is pending, other touches neither cancel it nor do anything
- Any key touched while it is pending is dropped, also later (a finger still down, a preset that fires on lift). PARAR again: 10 s from the new touch.
- Exception, as in spec 017 AC-77: PARAR still in its first try with the link up. A key touched then works if that try succeeds.
- Once STOP and all-massage-off are accepted, a fresh key works: the closing STOP goes out at once, then the key.

### AC-91: PARAR expires
- **GIVEN** 10 s since the touch and PARAR not arrived **THEN** nothing of it is sent any more, not even a try already under way; "PARAR no llegó" is shown.
  STOP and all-massage-off accepted just before the 10 s: the closing STOP goes out early, inside them.
- The clock is monotonic and counts phone sleep. Nothing is kept if Android kills the app.
- **Background or screen off**: PARAR stays pending and its 10 s keep counting. In the background the app lets go of the bed, so nothing is sent there; coming
  back within the 10 s reconnects and sends it. Why: the signed mitigation has no exception, dropping it would leave the preset travelling, and it only stops.

### AC-92: The message goes away only when it stopped being true
- It stays until a PARAR arrives or another key is sent while connected. It shows inside the PARAR key, on every screen, whole at fonts 0.9 to 1.3, and no key
  moves or changes size (there is no free room on the A06). Touching it is PARAR again. It hides "No se pudo enviar la orden. Se detuvo todo." (the opposite).

### AC-93: PARAR insists with Bluetooth busy (key)
- **GIVEN** connected and Bluetooth refusing writes **WHEN** PARAR is touched **THEN** it is tried until the whole sequence is accepted, at most 10 s, and
  nothing else is written meanwhile (no key, no status query). A refused frame is retried; those accepted before it are not repeated.
- STOP accepted and all-massage-off refused is NOT arrived (a preset needs the second, H-3).
- With a free link nothing changes: STOP and all-massage-off at once, STOP 105 ms later.

### AC-94: A third finger stops everything, Bluetooth busy or not (key)
- **GIVEN** two fingers down, anywhere **WHEN** a third goes down **THEN** none of the three moves the bed, nor anything they left waiting, not even after
  lifting some of them. Only a fresh press does.

### AC-95: Massage after PARAR (key)
- PARAR drops every massage key touched before it, waiting or being retried. The other stops do not. The light is unchanged.
- The screen predicts a massage change (PARAR or a massage key) only if that order was accepted by Bluetooth.

### AC-96: Faults on the phone, simulated bed only
- The sim app can drop its link or make it refuse writes for N ms, from its tests and over adb. None of that exists in the real APK.

## 4a. Test interface
- `BedRemote` (core), new optional parameters: `elapsed: () -> Long` (the 10 s clock, any thread; default the scheduler's), `onNotArrived: (Boolean) -> Unit` (BLE
  thread, on change: show / hide the message); new `pararPending: Boolean`. `busy` is true while pending. `stopAll()` is the touch on PARAR.
  `mayMove(frame)`, asked before every write try, also says no to: any frame but PARAR's own while PARAR is pending and being sent; a massage frame dropped by
  PARAR; PARAR's own once expired.
- `Timing`: `pararKeepMs = 10_000`, `pararRetryMs = 15` (pause between rounds of tries; each round is one `sink.send`).
- App: `UiState.pararNotArrived`; `R.string.msg_parar_not_arrived`; test tag `parar_not_arrived`.
- Sim: `Links.dropLink(ms)`, `Links.busyFor(ms)`; adb: `am broadcast -a dev.santi.bed.sim.FAULT -p dev.santi.bed.sim --el drop_ms N` (or `busy_ms N`).

## 5. Invariants and rules
- **INV-10**: for any sequence and timing of fingers (up to three), PARAR, massage keys, disconnect, reconnect and refused writes: after PARAR zero motor, preset
  or massage frames until a fresh press; while it is pending on a live link nothing but STOP and all-massage-off; after it expires nothing of it is sent.

**Rules touched:** none

## 5a. Hazards
| ID | Hazard | Mitigation | Test |
|---|---|---|---|
| H-5 | Tocas PARAR sin conexión: se pierde y el preset sigue hasta el final | Muestra "PARAR no llegó", lo recuerda 10 s (supuesto) y lo manda al reconectar | `PararArrivesTest` "H-5 ..." |
| H-6 | Con el Bluetooth ocupado, PARAR se rinde y el preset sigue | Insiste hasta que salga, también 10 s máximo; si no sale, te avisa | `PararBusyTest` "H-6 ..." |
| H-7 | Con el Bluetooth ocupado, un tercer dedo puede mover un motor | Para todo; solo un toque nuevo mueve la cama | `ThirdFingerBusyTest` "H-7 ..." |
| H-8 | El masaje se enciende después de PARAR, o dice "apagado" sin estarlo | PARAR descarta los toques de masaje en espera; "apagado" solo sale si la orden se envió | `PararMassageTest` "H-8 ..." |
| H-9 | Nuevo, por el arreglo 1: el PARAR recordado podría detener algo que pusiste con el control | Caduca a los 10 s; solo detiene, nunca mueve | `PararExpiresTest` "H-9 ..." |

Signed by the owner: Santiago, 2026-12-08, in the bed-design chat, "Firmo" (= the 5 hazards, with the hub's change) · table eb365922

Source: `/mnt/shared/bed/hazards-019-signed-2026-12-08.md`. Accepted with it: if it does not reconnect within 10 s the app cannot stop the preset (use the
physical remote).

## 5b. Accounts and stored data
Accounts: no · Stored data: no

## 6. User-facing strings
| key | text |
|-----|------|
| `msg_parar_not_arrived` | PARAR no llegó |

## 7. Open questions
- [ ] Q1 (not blocking): the STOP of a plain release, slide-off or leaving the app also gives up after 6 refused tries, about 90 ms (`BedController.stopNow`).
  Less serious than PARAR: no more motor frames go out after it, and the box stops a motor whose frames stop coming. Not in the signed list, so not changed.

## 7a. Assumptions
- ✏️ A-45: the real box keeps a preset travelling with the phone disconnected (the simulated bed does). Shows: nothing, not visible.

## 7b. Coverage matrix
| AC | Automated test | Hub test step |
|----|----------------|---------------|
| AC-89 | `PararArrivesTest`; phone `PararArrivesSimTest` | 8a.1, C1 |
| AC-90 | `PararArrivesTest` | C1 |
| AC-91 | `PararExpiresTest`, `PararArrivesAppTest` | C1 |
| AC-92 | `PararArrivesTest`, `PararNoticeTest` | C1 |
| AC-93 | `PararBusyTest`; phone `PararArrivesSimTest` | 8a.1, C2 |
| AC-94 | `ThirdFingerBusyTest` | C2 |
| AC-95 | `PararMassageTest` | C2 |
| AC-96 | phone `PararArrivesSimTest`; `checks/lib/sim-only.sh` | 8a.1 |

## 8a. Hub test
1. `a06-sim-test.sh --class dev.santi.bed.sim.PararArrivesSimTest`, then the full suite.
2. C1: explore PARAR with the link dropped over adb (4 s and 15 s), other keys, Home and the power button in between.
3. C2: explore PARAR with Bluetooth busy over adb (2 s and 15 s), three fingers, massage keys just before it.

## 8b. Owner test
1. Look at the message (`/mnt/shared/bed/screens-019/`): place, size, colour.
