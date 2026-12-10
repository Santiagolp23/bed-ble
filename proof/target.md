# Target: bed
<!-- Short. Never copy the profile: only what differs for this project. VERIFY.md "Profiles and target.md". -->

profile: device-mobile

## Real target
The owner's Okin CB2442 bed (control box over BLE) and anything it moves: head, foot and tilt motors, presets,
massage, light. Agents never drive it without a step the owner signed (today only `device/a06-test.sh`: massage
keys and light, short; never from the A06 while it has ghost touches, see below). Hub tests use the sim flavor ("Cama SIMULADO", `dev.santi.bed.sim`) on the A06.

## Where to test (owner rule 2026-12-09, spec 020; detail in `DETAILS.md`)
- NO real-bed run from the A06 while it has ghost touches: not `device/a06-test.sh`, not any other script, not a
  manual step. Why: 12 physical touches in 20 min, all on one vertical line near x≈220 of 720 [measured: n=1,
  `getevent -lt` on `/dev/input/event7` "gcore", hub 2026-12-08; `adb shell` cannot write `/dev/input`, so they are
  physical]; they caused the Recents/Chrome accident in the v0.1.112 hub test.
- Allowed: the sim flavor on the A06, checking before every scripted tap that the app under test is the
  `topResumedActivity` and aborting otherwise; the real-bed smoke from the owner's Pixel; the A06 again only after a
  re-listen (clean screen, USB unplugged, `getevent` ≥ 20 min) shows 0 touches, recorded in `proof/`.
- `device/a06-test.sh` refuses on the A06 (`SM-A065*`) or an unreadable model; override `BED_A06_RELISTEN_OK=1`.

## Hazards (signed by the owner, physical/formal lanes)
- H-1: a motor keeps moving after the user lets go or the app loses the screen (release, slide-off, Home, power
  button / screen off, focus lost, pause, disconnect) → mitigation: STOP ≤ 100 ms after the end and no motor frame
  after it [source: https://github.com/kristofferR/ha-adjustable-bed/blob/main/docs/beds/smartbed.md , profile
  table column "Release" = 100 ms for every profile; "Cleanup sends STOP after the profile's release delay";
  "Disconnects invalidate every callback and pending write"]; measured on the A06 sim by `StopLatencyTest`,
  `CancelTest`, `HoldTest`, `KeysTest`, `CutGestureTest` (spec 011); a gesture cut short (CANCEL, new DOWN,
  second finger) ends the hold from the raw window stream (`TouchGuard`), plus a 300 ms "finger still down"
  watchdog (spec 011 round 2, hub v0.1.59 c1b: 58 s with no finger) · signed 2026-12-02 (owner decision, option 1)
- H-2: a hold that never ends (stuck finger, lost UP) → mitigation: 60 s cap (owner decision, spec 009) · not yet signed as a hazard
- H-3: a preset keeps travelling after STOP (the box ignores a plain STOP for presets, OKIN capture) → mitigation:
  PARAR also sends the all-massage-off key press, which stops a preset (spec 009 AC-38) · not yet signed
- H-4: massage left running → mitigation: PARAR sends the absolute all-off frame, never the toggle (spec 002) · not yet signed

## Overrides of the profile (only with [measured: n, how, where])
- none yet

## Control paths
<!-- Read by checks/lib/control-lane.py (a step of checks/fast; spec 018). Changing code under one of these, or this file, needs a spec in the
physical lane with its hazards signed by the owner. Tests and texts (*.md, Android res/) under them do not count. One "- `path`" per line;
a folder ends in "/". Whole folders, so a new file is covered from its first day. -->
- `core/src/` : motors, STOP, presets, massage, write retries, when a hold ends
- `app/src/` : the Bluetooth connection, touches, which key sends what, STOP on leaving the app; both flavors
- `core/src/main/kotlin/bed/core/FakeBed.kt` : the simulated bed the tests trust
- `app/src/sim/` : the simulated app
- `core/build.gradle.kts` : what gets built, and with which libraries
- `app/build.gradle.kts` : the same, for the app and its flavors
- `build.gradle.kts` : the same, for both
- `settings.gradle.kts` : which modules there are and where libraries come from
- `gradle/libs.versions.toml` : library versions
- `proof/target.md` : the hazards and this list
