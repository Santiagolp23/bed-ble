# Spec 001: Android app that drives the Okin CB2442 bed over BLE

> Owner: Santi · Status: approved · Date: 2026-12-01
> Approved by the owner's request of 2026-12-01 (requirements copied below); items the worker added
> on its own are marked ✏️ and are not tested until confirmed.

## 1. Problem and user
- **Who**: the owner (and household), lying in the bed, phone in hand (Samsung A06 Android 16, Pixel).
- **Job**: move the bed (hold-to-move, presets, light, massage) without the OKIN app and its cloud account.
- **Why now**: commands and timing were captured and verified (`docs/okin-cb2442-codes.md`).

## 2. Scope
- **In**: one-screen Kotlin + Compose app, minSdk 31, targetSdk 36; scan for names starting with
  `Smartbed`, remember the chosen bed, auto-reconnect while in the foreground; hold buttons
  (head, foot, head+foot, head tilt; up/down), presets (Flat, Zero-G, Lounge, TV/PC, Anti-snore, Memory),
  light toggle, massage (on/off, timer, head +/-, foot +/-, mode next/prev), big always-visible STOP;
  connection chip with clear errors (Bluetooth off, bed busy / out of range); Spanish copy listed in `COPY.md`;
  BLE released when the app goes to background; debug-signed APK with a keystore kept in the repo.
- **Out**: server, Telegram, cloud, accounts, Play Store, automations/schedules, lumbar, multiple beds at once,
  reading bed state (positions, light on/off).

## 3. Risk lane
- [x] **Fast lane**: reversible, no money, no personal data, no auth.
  (Physical safety is handled by INV-1 and AC-3..AC-8 plus the box's own dead-man stop.)
  Mutation testing: not available for Kotlin in this kit yet (no PIT); noted in the report.

## 4. Acceptance criteria
All are observable at the `bed.core` API with a fake clock and a recording frame sink.

### AC-1: Command table matches the verified codes file
- **GIVEN** `docs/okin-cb2442-codes.md`
- **WHEN** its table is parsed (rows like `HEAD up / down` split into `HEAD up` and `HEAD down`)
- **THEN** the set of (codeName, hex) pairs equals `BedCommand.entries`' (codeName, hex), every hex is 14 hex
  chars (7 bytes), `frame` is the decoded bytes, motor buttons are `MOTOR`, STOP is `STOP`, the rest `ONESHOT`.

### AC-2: Holding a motor button repeats its frame every 300 ms [source: docs/okin-cb2442-codes.md, OKIN capture]
- **GIVEN** a connected controller at t=0
- **WHEN** `press(HEAD_UP)` and nothing else for 1000 ms
- **THEN** HEAD_UP frames were sent at t=0, 300, 600, 900 and nothing else.

### AC-3: Release sends STOP 200 ms later (superseded by spec 011 AC-41: STOP at once, owner 2026-12-02)
- **GIVEN** HEAD_UP held since t=0
- **WHEN** `release(HEAD_UP)` at t=1000
- **THEN** no motor frame after t=1000, exactly one STOP at t=1200, `active == null` afterwards.

### AC-4: Cancel (pointer cancel, app pause/background, STOP button) sends STOP at once
- **GIVEN** a motor held, or a one-shot pending, or nothing active
- **WHEN** `cancel()` (or `press(STOP)`)
- **THEN** STOP is sent immediately, all pending frames/STOPs are dropped, `active == null`.

### AC-5: 30 s hold cap
- **GIVEN** FOOT_DOWN pressed at t=0 and never released
- **THEN** its last frame is at t=29700, STOP at t=30000, a `CapReached` event is emitted, a later
  `release(FOOT_DOWN)` sends nothing.

### AC-6: One-shot buttons send one frame then STOP 105 ms later [source: docs/okin-cb2442-codes.md, OKIN capture]
- **WHEN** `press(FLAT)` (any ONESHOT) at t=0
- **THEN** FLAT at t=0, STOP at t=105, nothing else; `release(FLAT)` changes nothing.

### AC-7: Only one action at a time (pre-emption)
- **GIVEN** HEAD_UP held
- **WHEN** `press(FOOT_UP)`
- **THEN** STOP is sent first, then FOOT_UP, and only FOOT_UP repeats; a late `release(HEAD_UP)` is ignored.

### AC-8: A failed send stops everything
- **GIVEN** a motor held
- **WHEN** the sink throws on a send
- **THEN** no further frames are scheduled, one STOP is attempted (its own failure is swallowed),
  a `SendFailed` event is emitted, `active == null`.

### AC-9: Link lost
- **WHEN** `linkLost()` while a motor is held
- **THEN** nothing more is sent (the box's dead-man stops the motor), `active == null`.

## 4a. Test interface
Package `bed.core` (pure Kotlin/JVM module `core/`, tests in `core/src/test/kotlin/`, kotlin.test + JUnit 4):
- `enum class Kind { MOTOR, ONESHOT, STOP }`
- `enum class BedCommand(val codeName: String, val hex: String, val kind: Kind)` with `val frame: ByteArray`.
  Entries: STOP, HEAD_UP, HEAD_DOWN, FOOT_UP, FOOT_DOWN, BOTH_UP, BOTH_DOWN, TILT_UP, TILT_DOWN, FLAT, ZERO_G,
  LOUNGE, TV_PC, ANTI_SNORE, MEMORY, LIGHT, MASSAGE_TOGGLE, MASSAGE_TIMER, MASSAGE_HEAD_UP, MASSAGE_HEAD_DOWN,
  MASSAGE_FOOT_UP, MASSAGE_FOOT_DOWN, MASSAGE_MODE_NEXT, MASSAGE_MODE_PREV. `codeName` is the codes-file name.
- `fun interface FrameSink { fun send(frame: ByteArray) }` (throws on failure).
- `fun interface Cancellable { fun cancel() }`; `interface Scheduler { fun now(): Long; fun schedule(delayMs: Long, task: () -> Unit): Cancellable }`.
- `data class Timing(val repeatMs: Long = 300, val releaseStopMs: Long = 200, val oneshotStopMs: Long = 105, val maxHoldMs: Long = 30_000)`
- `sealed interface ControllerEvent { Started(cmd), Stopped, CapReached(cmd), SendFailed(error) }`
- `class BedController(sink, scheduler, timing = Timing(), listener: (ControllerEvent) -> Unit = {})` with
  `press(cmd)`, `release(cmd)`, `cancel()`, `linkLost()`, `val active: BedCommand?`. Single-threaded: callers
  and scheduled tasks run on one thread.
- Codes file location: walk up from the working directory to find `docs/okin-cb2442-codes.md`.

## 5. Invariants and rules
- **INV-1**: for any random sequence of press/release/cancel/linkLost/time steps (seeded, ≥300 runs):
  (a) motor frames of two different commands never interleave without a STOP between them;
  (b) no motor frame is sent ≥ 30 000 ms after its press; (c) after `release`/`cancel` of the active action and
  1 s of quiet, the last frame sent is STOP (unless the link was lost or nothing was ever sent).

**Rules touched:** none

## 6. User-facing strings
All in `app/src/main/res/values/strings.xml`, mirrored in `COPY.md` (a fast check keeps them in sync).

## 7. Open questions
- [ ] Q1 (not blocking): does STOP halt a running preset? The codes say re-sending the preset does. Phone test.

## 7a. Assumptions
- ✅ A-1: timing 300 / 200 / 105 ms (200 ms release removed by spec 011) and the cap come from the owner's request and the codes file (cap 30 s, changed to 60 s by the owner in spec 009).
- ✏️ A-2: the STOP button sends only the STOP frame (it does not re-send a running preset).
- ✏️ A-3: pre-emption sends STOP immediately, then the new frame.
- ✏️ A-4: busy vs out of range: if the saved bed isn't seen advertising within 6 s we show one combined message;
  if it is seen but refuses the connection we say another device is using it.
- ✏️ A-5: after connecting we enable notifications on 6e400003 like the official app (harmless, unread).
- ✏️ A-6: an unexpected disconnect retries every 3 s while the app is in the foreground.

## 8. Owner test
On the A06 (hub, ADB) and the Pixel (download page). ≤15 min.
1. **Already covered**: AC-1..AC-9 and INV-1 are green on the JVM; the BLE layer is not (no Bluetooth here).
2. **Value walk (5 min)**: install, grant Bluetooth permission, pick the bed, press Light twice, hold Head up 2 s,
   release; the head stops within ~0.3 s.
3. **Charters**:
   - C1 (4 min): try to make it keep moving: slide the finger off a hold button, press home mid-hold, turn
     Bluetooth off mid-hold, lock the screen mid-hold. It must stop every time.
   - C2 (3 min): open the OKIN app while this one is in the background (it must connect), then come back here
     with OKIN still open (clear "busy" message), close OKIN (this app reconnects).
   - C3 (2 min): start Flat, then press PARAR: does the preset stop? (answers Q1)
4. **Decide**: copy in `COPY.md`, layout, anything else: bug or preference.
