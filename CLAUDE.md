# bed

Android app (Kotlin + Compose) that drives the owner's Okin CB2442 bed over BLE, replacing the OKIN app.
No server. Protocol + timing: `docs/okin-cb2442-codes.md` (verified).

## Where things are
- `core/` pure Kotlin/JVM, no Android: `BedCommand` (the one command table), `BedController` (hold/one-shot
  timing, STOP rules, pre-emption, 60 s cap; STOP at once on release), `HoldWatch` (screen off mid-hold → STOP),
  `TouchGuard` (raw touches: CANCEL / new DOWN / lift end a hold; 300 ms finger-down watchdog),
  `BedRemote` (press/stop order; after a stop only a fresh press moves: spec 017),
  `PararDelivery` (PARAR pending up to 10 s until Bluetooth accepts it all: spec 019),
  `WriteRetry`, `ScanPacer` (scan spacing). All safety logic, tested with a fake clock in
  `core/src/test`.
- `app/` Android: `ble/BleLink.kt` (scan, GATT, write-without-response; one thread), `BedViewModel.kt`
  , `MainActivity.kt` (every touch to `TouchGuard` before Compose; STOP on
  pause/focus/screen off, release link on stop),
  `ui/` (Compose; `HoldButton` sends STOP on lift or any cancel).
- UI text: only `app/src/main/res/values/strings.xml`, mirrored in `COPY.md`; `checks/copy-gen`
  rewrites COPY.md's table after a strings change.
- Massage: `StatusDecoder` (`docs/captures/status-format.md`), `MassageState` (shown state: on/off and
  timer predicted, mode/levels pending "…" until the bed answers; STALE after 5 s), `StatusPoller` (`00b0` every 2 s,
  150 ms after a massage key, never while busy). Logs: `BedNotify`, `BedUi`, `BedSim`. PARAR = `stopAll`.
- Flavors: `real` (BleLink) / `sim` (`app/src/sim`: SimLink + core `FakeBed`), chosen by `Links` per flavor. Sim link faults over adb: `SimFaults.kt`.
- `site/` download page; `checks/publish` copies the APK there and to `/mnt/shared/bed/` and (re)starts
  `preview-bed` on port 8740 → `http://pc:8740/`.
- Signing: `keystore/debug.keystore` (public, password `android`), committed so updates install over
  old ones. versionCode = git commit count.

## Run / check (tiers)
- **fast** `checks/fast` (<20 s, offline): spec coverage, control paths, file length, core tests, copy sync.
- **standard** `checks/standard` (~5 min): real & sim APKs, the sim on-device suite (built, not run),
  lint, Robolectric UI tests, permission allowlist, self-tests. `checks/mutation`: informative.
- **device-sim** (hub, A06, REQUIRED before owner hand-off): `device/a06-sim-test.sh` installs `bed-sim.apk`
  ("Cama SIMULADO", `dev.santi.bed.sim`, a `FakeBed` inside, never the real bed) + `bed-sim-test.apk` and runs
  `app/src/androidTestSim` on the phone (~12 min; `--class` for pieces), with video, a per-hold evidence table and
  `BedProof` MEASURE lines (worst end → STOP; limit 100 ms, spec 011; [assumption] limits only WARN).
  Touches: `SystemTouch`.
  Exit 3 = ABORTADA (known pop-up kept focus after BACK x3); any doubt is FAIL (spec 016).
  Explore: `device/a06-hold.sh HEAD_UP 15` prints the simulated bed's frame timeline.
- **real-bed smoke** (owner-approved): `device/a06-test.sh`, massage keys + light only, short.
- `checks/publish` also copies `bed-sim.apk`, `bed-sim-test.apk` and the scripts there; refuses unless page = APK version
  (versionName = commit count at build: commit, build, publish).
- Device fixtures (`device/test/fixtures/`): REAL captures only (spec 005).
- Toolchain in `~/.local/opt` (`checks/lib/ensure-*.sh`); JVM tools need the proxy as flags (`checks/lib/gradle.sh`).

## Gotchas
- Egress (`/etc/egress/allow.txt`) must allow Google Maven, Maven Central, the Gradle portal and GitHub.
- The box takes ONE BLE connection; we drop it in `onStop` so the OKIN app can connect.
- Android drops scans after 5 starts in 30 s: always go through `ScanPacer`.
- CI workflow is parked at `ci/github-ci.yml`: deploy keys cannot push `.github/workflows` (ADR 0010).
- UI tests: Robolectric → `proof/screenshots/*.png`.

## Verification (read VERIFY.md)
- Control paths (`proof/target.md`) need a physical spec signed by the owner.
- One spec `specs/NNN-slug.md` (lane spike | fast | formal | physical) on branch `iter/NNN-slug`.
- Order: spec + assumptions approved → `test-writer` agent (not for spikes) → implement until `checks/fast`
  is green → `checks/standard` → `verify-app` agent → owner test → adjustments → `checks/review` → `checks/merge`.
- After every change: `checks/fast`. The Stop hook blocks while it is red.
- Never edit `docs/RULES.md` or a ✏️ assumption without asking (NEEDS).
