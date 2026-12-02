# bed: design proposal (2026-12-01)

> **Decision 2026-12-01 (user):** no Telegram/hub path. Build a standalone Android app as the prototype of a new
> project: the phone talks BLE straight to the bed, with real press-and-hold buttons (option C's UX, as a native
> app). Stack default: Kotlin + Jetpack Compose, built in the Ubuntu worker (`~/dev/bed`). The sections below are
> kept for reference (protocol, safety and check ideas still apply).

Goal: move the Okin CB2442 bed from Telegram and from the hub chat, without the official app or its cloud
account. Protocol and timing: `okin-cb2442-codes.md` (same folder). Nothing here is built yet.

## Hard constraints that shape the design
1. **Who can speak BLE?** Only the A06 (Android 16, in range). The PC has no Bluetooth. Termux/Python **cannot**
   do BLE on unrooted Android (Termux:API has no BLE calls), so guardian alone can't drive the bed.
2. **One connection at a time.** Whoever holds the link blocks the official app, so we connect on demand and let go.
3. **Motors are dead-man controlled by the box**: they move only while frames keep arriving every ~300 ms. If our
   side crashes or the link drops, the motor stops within ~0.3 s. Presets are different: one frame starts a full
   travel that runs to the end unless stopped.
4. **Telegram is not a hold button.** A round trip takes 0.5–2 s, so remote motor moves must be *timed*
   ("cabeza arriba 3" = 3 s), not press-and-hold.
5. Phone is PIN-locked; we never type the PIN. BLE works fine with the screen locked; what matters is that our
   code is a process Samsung won't kill.

## Options

### A. Tiny bridge app on the A06 + guardian commands (recommended)
A ~300-line Kotlin app ("bedbridge"): one foreground service (type `connectedDevice`) that holds the BLE logic and
listens on `127.0.0.1:8765` (phone-local HTTP, token-protected). Guardian (already running, already owns the
Telegram bot) gets a `bed.py` module that turns chat commands into calls to that port. The hub reaches the same
port through `adb forward`.

- Pros: free, all hardware already here; reuses the bot, chat-id allowlist, autostart and update path you already
  tested; connect by MAC so no scan/location permission is needed.
- Cons: a second app to keep alive on a Samsung (same mitigations as Termux: unrestricted battery, Doze
  whitelist); needs the Android SDK in the worker (free, ~3 GB on E:); sideload via `adb install` (worked for
  GitHub Termux, Play Protect may nag once); bed control dies if the phone leaves home as a burner.

### B. ESP32 bridge on WiFi (~5–10 USD, needs your OK)
ESP32 near the bed runs firmware with BLE client + small HTTP API on the LAN; guardian and hub call it over WiFi.

- Pros: no Android lifecycle fights, starts at power-on (no unlock), survives the A06 travelling; the same board
  could later be the PC hard-reset relay you were missing after the 11-29 power-cut hang.
- Cons: costs money, shipping wait, one more powered device; flashing needs usbipd (works, seen with the Uno).

### C. Web Bluetooth page on your Pixel (complement, not a replacement)
A static web page (free HTTPS host) that talks BLE straight from Chrome on your phone. Real press-and-hold buttons
with no lag, since it sends frames locally.

- Pros: zero hardware, best feel when you're in bed.
- Cons: only works within ~10 m of the bed, Chrome asks you to pick the device each session, no Telegram, no
  automations, and it competes for the single connection like the official app.

Rejected: Python BLE in Termux (impossible without root), nRF Connect/Tasker macros (no clean trigger API; Tasker
is paid), Home Assistant + ha-adjustable-bed (needs a BLE host anyway, heavy for one bed), PC USB BT dongle (costs
the same as an ESP32 and the PC may be out of range).

**Recommendation: A now. Keep the protocol + safety layer transport-agnostic so moving to B later only swaps the
BLE host. Add C later only if timed moves feel clumsy.**

## Design of option A

```
Telegram ──> guardian (Termux, Python) ──HTTP 127.0.0.1:8765──> bedbridge (Kotlin FGS) ──BLE──> CB2442
hub chat ──> D:\tools\bed.ps1 ──adb forward tcp:8765──────────────┘
```

### Single source of truth
`protocol/commands.json`: name → frame hex, kind (`motor` | `oneshot`), Spanish aliases. Generated tests check it
against the table in `okin-cb2442-codes.md`, and both the Kotlin app and guardian read the same file, so a code
can't drift between them.

### bedbridge (Android)
- Connects by MAC `00:11:22:33:44:55` (only `BLUETOOTH_CONNECT`, granted via `adb shell pm grant`).
- **Lazy connect, idle release:** connect on first command (~1–2 s), keep the link 60 s after the last command, then
  disconnect so the official app works again. `POST /release` frees it immediately.
- **Motor job:** send frame every 300 ms for N seconds (default 3, hard cap 20), then STOP twice. STOP is sent in a
  `finally` path on any error. A new command pre-empts the running one (STOP first).
- **Oneshot job:** frame, STOP 105 ms later (as the app does).
- `POST /stop` always wins: cancels the job and sends STOP if connected.
- API: `POST /cmd {name, seconds?}`, `POST /stop`, `POST /release`, `GET /status` (connected, busy, last error,
  last command). Token in a header; set once at install via `adb shell am start ... --es token`, also written to
  guardian's config.
- Errors are explicit: "box busy (official app connected?)", "bed out of range", "bluetooth off".
- `directBootAware` + boot receiver: the bridge is up even before the first unlock after a reboot (useful for the
  hub path; Telegram still waits for guardian, which needs the unlock).
- Signed with one keystore kept in the worker, so updates install over the old version (lesson from the Termux
  signer mismatch).

### guardian (Telegram)
- `/cama` shows inline buttons: Cabeza ↑/↓, Pies ↑/↓, Plana, Gravedad 0, TV, Antirronquido, Lounge, Memoria,
  Luz, Masaje, **PARAR** (big, always on top).
- Text commands, accent/case-insensitive: `cabeza arriba [s]`, `cabeza abajo [s]`, `pies arriba/abajo [s]`,
  `ambos arriba/abajo [s]`, `inclinar arriba/abajo [s]`, `plana`, `cero`/`gravedad cero`, `tv`, `ronquido`,
  `lounge`, `memoria`, `luz`, `masaje`, `masaje tiempo`, `para`/`stop`.
- Reply after the action finishes: "Cabeza arriba 3 s ✓" or the bridge's error. Same chat-id allowlist as today.
- If the bridge doesn't answer, guardian says so (and guardian's health line in `/estado` includes the bridge).

### Hub (this chat)
`D:\tools\bed.ps1 <command> [seconds]`: `adb forward`, one HTTP call, prints the result. "Pon la cama plana" in
chat → hub runs it. Works only while the PC is on and the A06 is on ADB.

### Safety
- Box-side dead-man covers crashes during motor moves (worst case ~0.3 s extra motion).
- Our side: 20 s cap per move, STOP on every exit path, one job at a time, PARAR button first in the keyboard.
- Phase 0 must confirm whether STOP halts a preset mid-travel (the doc only says re-sending the preset does); if
  not, `para` re-sends the running preset.
- No scheduled/automatic moves in v1 (someone may be in the bed). Add later only on request.

## Checks
- **Fast (<30 s):** commands.json ↔ codes table; Spanish parser; motor scheduler with a fake clock (frame count,
  300 ms spacing, STOP after, cap, pre-emption, STOP on exception); guardian bed module with a fake bridge.
- **Standard (<5 min):** APK build + JVM tests of the service state machine with a fake BLE layer.
- **Hardware smoke (hub runs it via ADB, ~20 s):** `bed-smoke`: light on/off (visible, harmless), head up 1 s,
  STOP, `GET /status`, check the app log for STOP sent. Run after every deploy.

## Rollout
0. **Spike (~1 h):** minimal APK triggered by `adb am broadcast`: light toggle + head up 2 s. Verify with the phone
   locked and screen off for 30 min, measure connect latency, test STOP on a preset, test the "official app holds
   the link" error. Exit: decide A stays or switch to B.
1. bedbridge service + API + checks.
2. guardian v3 with `/cama` (deployed with the existing `update-from-adb.sh` path, no token retype).
3. `bed.ps1` for the hub + hub CLAUDE.md line.
4. Optional later: C (Pixel hold-to-move page) or B (ESP32) if the phone proves flaky or travels.

Repo: worker `~/dev/bed` (android app, protocol, smoke script); guardian changes stay in `~/dev/guardian`.

## Decisions for you
1. **A (A06 app, free), B (ESP32, ~5–10 USD), or A now + B later?** Recommendation: A now.
2. Default motor duration for "cabeza arriba" with no number: I'd use **3 s** (cap 20 s).
3. Leave the official OKIN app installed on the A06? It can steal the connection if it opens; I'd uninstall it
   from the A06 (keep it on your Pixel as a fallback).
