# Target: bed
<!-- Short. Never copy the profile: only what differs for this project. VERIFY.md "Profiles and target.md". -->

profile: device-mobile

## Real target
The owner's Okin CB2442 bed (control box over BLE) and anything it moves: head, foot and tilt motors, presets,
massage, light. Agents never drive it without a step the owner signed (today only `device/a06-test.sh`: massage
keys and light, short). Hub tests use the sim flavor ("Cama SIMULADO", `dev.santi.bed.sim`) on the A06.

## Hazards (signed by the owner, physical/formal lanes)
- H-1: a motor keeps moving after the user lets go or the app loses the screen (release, slide-off, Home, power
  button / screen off, focus lost, pause, disconnect) → mitigation: STOP ≤ 100 ms after the end and no motor frame
  after it [source: https://github.com/kristofferR/ha-adjustable-bed/blob/main/docs/beds/smartbed.md , profile
  table column "Release" = 100 ms for every profile; "Cleanup sends STOP after the profile's release delay";
  "Disconnects invalidate every callback and pending write"]; measured on the A06 sim by `StopLatencyTest`,
  `CancelTest`, `HoldTest`, `KeysTest` (spec 011) · signed 2026-12-02 (owner decision, option 1)
- H-2: a hold that never ends (stuck finger, lost UP) → mitigation: 60 s cap (owner decision, spec 009) · not yet signed as a hazard
- H-3: a preset keeps travelling after STOP (the box ignores a plain STOP for presets, OKIN capture) → mitigation:
  PARAR also sends the all-massage-off key press, which stops a preset (spec 009 AC-38) · not yet signed
- H-4: massage left running → mitigation: PARAR sends the absolute all-off frame, never the toggle (spec 002) · not yet signed

## Overrides of the profile (only with [measured: n, how, where])
- none yet
