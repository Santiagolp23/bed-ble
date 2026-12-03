# Spec 004: live massage status from the bed, instant buttons, device test tier

> Owner: Santi · Status: approved · Date: 2026-12-01
> From the owner's test of v0.1.22 and the hub's capture (`docs/captures/`).

## 0. Owner summary
- Massage now shows what the bed reports: on/off, minutes left (e.g. "quedan 18 min"), the 10/20/30 light,
  head and foot level, and mode. The "según la app" note is gone; "Sin respuesta de la cama" shows only after 5 s of silence.
- Buttons react on touch: the screen updates at once with the expected result, then the bed's reply confirms it.
- PARAR always sends the confirmed massage-off signal.
- New device test the hub runs on the A06 before any version reaches you (massage keys only, never motors).
- Taste items: wording of the new texts (`COPY.md`). Assumption: head/foot levels go up by one per tap (seen 1→3 once).

## 1. Problem and user
- Massage showed "¿?" and only changed after pressing off; no timer confirmation; no intensity/mode; keys felt slow.

## 2. Scope
- **In**: decoder of the 17-byte status reply; massage UI from it; optimistic update + confirmation; faster query;
  BedUi log; `device/a06-test.sh`.
- **Out**: motors/presets behaviour, reading bed position, light state (not in the reply).

## 3. Risk lane
- [x] **Fast lane**.

## 4. Acceptance criteria

### AC-19: Every captured reply decodes to the documented state
- Each `rx=` line of `docs/captures/capture-massage-2026-12-01.log` decodes (`StatusDecoder.decode`) to the summary
  listed for its hex in `docs/captures/expected-states.md`. Replies that are not 17 bytes with header `a50b0e00`
  decode to `MassageStatus.UNKNOWN`. `StatusDecoder.VERIFIED` is true.

### AC-20: Timer light and minutes left
- `timerBucket(sec)`: 0 → 0 (off), ≤ 600 → 10, ≤ 1200 → 20, else 30. `minutesLeft(sec)` = sec / 60 rounded up.

### AC-21: Predicted state right after a key (shown until the bed confirms)
- From a known status: MASSAGE_TOGGLE on → off (left 0, head 0, foot 0, mode kept); off → on with 599 s.
  MASSAGE_TIMER when on: 10 → 1199 s, 20 → 1799 s, 30 → off; when off: unchanged.
  HEAD_UP/FOOT_UP: level + 1 (from off: massage on, 599 s, that level 1); HEAD_DOWN/FOOT_DOWN: level − 1, min 0.
  MODE_NEXT: 1→2→3→1; MODE_PREV: reverse. ALL_MASSAGE_OFF: off, left 0, head 0, foot 0, mode kept.
  From UNKNOWN: unchanged (UNKNOWN).

### AC-22: Which state is shown
- `MassageState` shows the prediction right after a key; replies are ignored until a query has been sent after
  that key, and the first reply after such a query replaces it (no pairing by count: the bed may answer twice
  or lose a reply, B-3); a prediction older than 1500 ms [assumption] gives way to any reply.
  No reply for more than 5000 ms [assumption] → source STALE. Its `onChange` callback fires once per change of what is shown
  (the BedUi log line), not for identical replies.

### AC-23: Query 150 ms after a massage key
- `StatusPoller` default `afterCmdMs` is 150 [assumption]; periodic 2000 ms [assumption] unchanged; never while busy (as AC-12).

### AC-24: Massage UI for each state
- Off, on 10/20/30 (LED selected, "quedan N min"), at 30 the timer key says the next tap turns it off, head/foot
  level shown and lit when > 0, mode 1–3 shown, stale note only when STALE, "¿?" only while nothing was ever received.
  Massage keys fire on touch down.

### AC-25: PARAR always sends ALL_MASSAGE_OFF
- `PararPolicy.sendMassageOff` is true whatever the reports say (A-8 confirmed; a report may be up to 2 s old).
  Supersedes the "verified report of off can skip it" case of B-2.

### AC-26: BedNotify line carries the decoded state
- `NotifyLog.line(rxHex, lastTx, ms, decoded)` → `rx=<hex> after=<CMD> +<ms>ms decoded=<summary>`;
  `MassageStatus.summary()` = `on=1 left=599 timer=10 mode=1 head=0 foot=1` (unknown fields as `?`).

## 4a. Test interface
- `bed.core.MassageStatus(on, timerMin, head, foot, remainingSec: Int? = null, mode: Int? = null)`, `summary()`.
- `bed.core.StatusDecoder.decode(bytes)`, `timerBucket(sec: Int): Int`, `minutesLeft(sec: Int): Int`, `VERIFIED`.
- `bed.core.MassagePredict.after(status: MassageStatus, cmd: BedCommand): MassageStatus`, `MassagePredict.allOff(status)`.
- `bed.core.MassageState(clock: () -> Long, onChange: (MassageStatus, Source) -> Unit = { _, _ -> })` with
  `enum class Source { NONE, PREDICTED, BED, STALE }`; `onKey(cmd)`, `onAllOff()`, `onQuerySent()`,
  `onReply(status)`, `tick()` (re-evaluates staleness), `status`, `source`.
- `bed.core.PararPolicy.sendMassageOff(...)` (same signature).
- UI: `UiState.massage = MassageView(status, fromBed, stale: Boolean = false)`; tags as in spec 002 plus
  `massage_timer_left` (minutes-left text), `level_head`, `level_foot`, `level_mode`.
- Captures: `docs/captures/capture-massage-2026-12-01.log`, `docs/captures/expected-states.md` (walk up from cwd).

## 5. Invariants and rules
- **INV-3**: for any sequence of keys and replies, what `MassageState` shows is either the last accepted reply or a
  prediction made from it; a prediction never outlives 1500 ms without a reply replacing it.

**Rules touched:** none

## 7a. Assumptions
- ✅ A-14: reply format as in `docs/captures/status-format.md` (hub-decoded from the capture).
- ✏️ A-15: intensity goes up/down by one per key (prediction only; the bed's reply corrects it, e.g. 1→3 seen).
- ✏️ A-16: massage keys may fire on touch down (no scrolling any more); presets and motors keep their behaviour.

## 8. Owner test
1. **Already covered**: AC-19..AC-26, INV-3 green; the hub's device test `device/a06-test.sh` passed on the A06.
2. **Value walk**: Encender/apagar → lights and "quedan 10 min"; Temporizador ×3 → 20, 30, off; Cabeza + → on, level 1.
3. **Decide**: wording in `COPY.md`.
