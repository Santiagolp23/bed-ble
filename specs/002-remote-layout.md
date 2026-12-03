# Spec 002: PARAR stops massage, massage status, remote-style one-screen layout

> Owner: Santi · Status: approved · Date: 2026-12-01
> From the owner's test of v0.1.11 (via hub): BUG 1, BUG 2, ISSUE 3. Items the worker added on its own are ✏️.

## 0. Owner summary
- PARAR now also turns massage off with an "all massage off" signal that can't turn it on (never the on/off toggle).
- The app asks the bed for massage status every 2 s and logs the replies (tag BedNotify) so the hub can decode them;
  until then the massage state shown is only "según la app".
- New one-screen layout in the remote's order; the bed is remembered and "Cambiar cama" asks first.
- Assumptions to confirm on the bed: the massage-off signal works on this box (A-8); the reply format (A-9).

## 1. Problem and user
- **Who**: the owner in bed, who already knows the physical RF42 remote (`/mnt/shared/bed/remote-rf42.jpg`).
- **Job**: stop everything (including massage) with one button; see massage state; find buttons where the remote has them.
- **Why now**: v0.1.11 works on the bed, but PARAR leaves massage running and the screen is a long gray list.

## 2. Scope
- **In**: PARAR also turns massage off; status query `00b0` + notification logging (tag `BedNotify`) for the hub
  to decode; app-side massage model labelled as such; one-screen layout mirroring the remote; remembered bed.
- **Out**: decoding the status format (needs captures), lock/PAIR keys, the remote's unlabelled wave-icon key,
  massage intensity absolute setters, alarms.

## 3. Risk lane
- [x] **Fast lane**: reversible, no money, no personal data, no auth.

## 4. Acceptance criteria

### AC-10: PARAR stops motors and turns massage off without ever toggling it on
- **GIVEN** any state
- **WHEN** `stopAll(massageOff = true)`
- **THEN** STOP is sent at once, then `ALL_MASSAGE_OFF` (`05020200000000`) at once, then STOP 105 ms later [source: docs/okin-cb2442-codes.md, OKIN capture];
  `MASSAGE_TOGGLE` is never sent; with `massageOff = false` it behaves exactly like `cancel()`.

### AC-11: App-side massage model (what we sent)
- **GIVEN** a new connection: massage `on == null` (unknown)
- **THEN** after ALL_MASSAGE_OFF → `on == false`; MASSAGE_TOGGLE flips a known value and leaves unknown unknown;
  any other massage key (timer, head ±, foot ±, mode ±) → unknown; `knownOff` is true only when `on == false`;
  `reset()` (new connection) → unknown.

### AC-12: Status queries
- **WHEN** polling is on: `00b0` every 2000 ms [assumption], and once 300 ms [assumption] after each massage command
- **THEN** a query is never sent while the controller is busy (motor held, one-shot or release STOP pending);
  a skipped query waits for the next tick; `stop()` ends polling and drops pending queries.

### AC-13: BedNotify log line
- `NotifyLog.line(rxHex, lastTx, msSinceTx, candidate)` gives one line: `rx=<hex> after=<CMD> +<ms>ms` plus
  ` candidate=<text>` when a candidate decode exists; `after=none` when nothing was sent yet.

### AC-14: Decoder stays behind one function and claims nothing until verified
- `StatusDecoder.decode(bytes)` returns `MassageStatus.UNKNOWN` for every input while
  `StatusDecoder.VERIFIED == false`.

### AC-15: Everything on one screen
- At 360×728 dp (A06 minus system bars) and 411×840 dp (Pixel), connected: every control and PARAR are fully
  on screen, nothing scrolls.

### AC-16: Same grouping and order as the remote
- Posiciones: M left of Luz; below, hold columns head, tilt, foot (up above down) left to right; below, ZG, Plana,
  anti-snore in one row. Masaje: timer LEDs 10/20/30 above CABEZA, TIEMPO, PIES; below, ON/OFF and MODO.

### AC-17: The chosen bed is remembered; forgetting needs a confirmation
- A saved address survives a new `BedPrefs` instance (app restart). "Cambiar cama" asks for confirmation before
  forgetting. When no bed is saved and exactly one `Smartbed…` is found, it is chosen automatically.

### AC-18: Massage state shown honestly
- With the decoder unverified, the ON/OFF key shows the app model only, with the note "según la app";
  timer LEDs stay off unless the decoder reports a timer.

## 4a. Test interface
- `bed.core.Frames`: `ALL_MASSAGE_OFF = "05020200000000"`, `STATUS_QUERY = "00b0"` (hex strings).
- `BedController.stopAll(massageOff: Boolean)`; `BedController.busy: Boolean` (active != null or a STOP is owed).
- `bed.core.MassageModel`: `on: Boolean?`, `knownOff`, `onSent(cmd: BedCommand)`, `onMassageOff()`, `reset()`.
- `bed.core.StatusPoller(scheduler, busy: () -> Boolean, sendQuery: () -> Unit, periodMs = 2000, afterCmdMs = 300)`:
  `start()`, `stop()`, `afterMassageCommand()`.
- `bed.core.NotifyLog.line(rxHex: String, lastTx: String?, msSinceTx: Long?, candidate: String?): String`.
- `bed.core.StatusDecoder`: `VERIFIED: Boolean`, `decode(bytes: ByteArray): MassageStatus`,
  `candidate(bytes: ByteArray): String?`; `MassageStatus(on: Boolean?, timerMin: Int?, head: Int?, foot: Int?)`
  with `MassageStatus.UNKNOWN` all null.
- UI (Robolectric, `app/src/test`): `BedScreen(ui, actions)`; test tags `key_<CMD>` on each command key
  (e.g. `key_HEAD_UP`, `key_ZERO_G`), `key_STOP_ALL`, `led_10`, `led_20`, `led_30`, `massage_source_note`.
- `BedPrefs(context).address` persists across instances.

## 5. Invariants and rules
- **INV-2**: for any random sequence of stopAll/press/release/cancel/time with massage keys mixed in, no
  `MASSAGE_TOGGLE` frame is ever sent except as the direct result of `press(MASSAGE_TOGGLE)`.

**Rules touched:** none

## 6. User-facing strings
In `strings.xml`, mirrored in `COPY.md`.

## 7. Open questions
- [ ] Q2 (not blocking): status reply format of the CB2442 (hub captures with `adb logcat -s BedNotify`).

## 7a. Assumptions
- ✅ A-7: STOP `05020000000000` does not stop massage; massage is a toggle `05020000010000` (owner's finding).
- ✅ A-8 (confirmed on the bed by the hub, 2026-12-01): `05020200000000` turns all massage off and never on (ha-adjustable-bed CB24 "all massage off", confirmed
  by Lucid L600/Amada owners, not yet on this box). Hub verifies first.
- ✏️ A-9 (replaced by the real format in spec 004, never tested): the status reply follows ha-adjustable-bed's legacy CB layout (10/16/23 bytes); used only for the
  logged "candidate" text, never for the UI.
- ✏️ A-10: status queries are skipped while a motor or one-shot is active, so they cannot disturb a hold.
- ✏️ A-11: the remote's HEAD/FOOT/MODE keys map to the app's +/− and next/prev codes (split keys in the UI).
- ✏️ A-12: lounge, TV/PC and head+foot stay (they fit); the wave-icon remote key and lock/PAIR are left out.
- ✏️ A-13: the notification subscription is written before the link is reported as connected.

## 8. Owner test
1. **Already covered**: AC-10..AC-18, INV-2 green; screenshots in `proof/screenshots/`.
2. **Value walk (5 min)**: open the app (it connects to the saved bed by itself), start massage with ON/OFF,
   press PARAR: massage stops. Press PARAR again: massage stays off.
3. **Charters**: C1 start massage with the physical remote, then PARAR in the app. C2 move the head with the
   hold keys while massage runs. C3 compare the remote LEDs with the app (expect "según la app" for now).
4. **Decide**: copy in `COPY.md`, icons, anything else.
