# bed

Android app (Kotlin + Compose) that drives the owner's Okin CB2442 bed over BLE, replacing the OKIN app.
No server. Protocol + timing: `docs/okin-cb2442-codes.md` (verified). Background: `docs/DESIGN.md`.

## Where things are
- `core/` pure Kotlin/JVM, no Android: `BedCommand` (the one command table), `BedController` (hold/one-shot
  timing, STOP rules, pre-emption, 30 s cap), `ScanPacer` (scan spacing). All safety logic lives here, tested
  with a fake clock in `core/src/test`.
- `app/` Android: `ble/BleLink.kt` (scan, GATT, write-without-response; one thread), `BedViewModel.kt`
  (posts every call to that thread), `MainActivity.kt` (STOP on pause/focus loss, release link on stop),
  `ui/` (Compose; `HoldButton` sends STOP on lift or any cancel).
- UI text: only `app/src/main/res/values/strings.xml`, mirrored in `COPY.md` (owner owns it); `checks/copy-gen`
  rewrites COPY.md's table after a strings change.
- Massage: `MassageModel` (what we sent), `StatusPoller` (`00b0` every 2 s, never while busy), `StatusDecoder`
  (claims nothing until `VERIFIED`; the hub decodes replies from `adb logcat -s BedNotify`). PARAR = `stopAll`.
- `site/` download page; `checks/publish` copies the APK there and to `/mnt/shared/bed/` and (re)starts
  `preview-bed` on port 8740 → `http://pc:8740/`.
- Signing: `keystore/debug.keystore` (public debug key, password `android`), committed on purpose so updates
  install over old versions. versionCode = git commit count.

## Run / check
- `checks/fast` (<10 s, offline): spec coverage, file length, core tests via kotlinc + `checks/lib/JUnitLite.kt`,
  COPY.md sync, no hard-coded UI text.
- `checks/standard`: fast + `./gradlew assembleDebug lintDebug :core:test testDebugUnitTest` + APK permission
  allowlist. Needs Google Maven / Maven Central / Gradle plugin portal reachable (see below).
- Then `checks/publish` for the APK + download page.
- Toolchain lives in `~/.local/opt` (`checks/lib/ensure-jvm.sh`, `ensure-android.sh`). Gradle needs the
  proxy as JVM flags; `checks/lib/gradle.sh` passes them.

## Gotchas
- Sandbox egress (`/etc/egress/allow.txt`) must allow dl.google.com, maven.google.com, repo.maven.apache.org,
  repo1.maven.org, plugins.gradle.org for any Gradle/Android build. GitHub is allowed (JDK, kotlinc, Gradle).
- The box takes ONE BLE connection; we drop it in `onStop` so the OKIN app can connect.
- Android drops scans after 5 starts in 30 s: always go through `ScanPacer`.
- No phone or Bluetooth here; the hub tests on the A06 via ADB.
- CI workflow is parked at `ci/github-ci.yml`: deploy keys cannot push `.github/workflows` (ADR 0010).
- UI tests: Robolectric (`app/src/test`), write `proof/screenshots/*.png`; no emulator (no KVM).

## Verification (read VERIFY.md)
- One iteration = one spec `specs/NNN-slug.md` (lane spike | fast | formal) on branch `iter/NNN-slug`.
- Order: spec + assumptions approved → `test-writer` agent (not for spikes) → implement until `checks/fast`
  is green → `checks/standard` → `verify-app` agent → owner test → adjustments → `checks/review` → `checks/merge`.
- After every change: `checks/fast` (<30s). The Stop hook blocks finishing while it is red.
- The owner doesn't review code; a bounded automatic reviewer does. Merge only with checks green and review clean.
- Never edit `docs/RULES.md` or a ✏️ assumption without asking (NEEDS).
- All user-facing text lives in the copy file (`src/copy.*`) so the owner can approve it.
