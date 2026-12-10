# bed: details (read on demand; CLAUDE.md points here)

## Signing
Spec 022 (owner, 2026-12-10). One key signs every build (real, sim, sim test), so updates install over old ones.
- **Where**: `~/.config/bed/signing.keystore` (PKCS12, alias `bed`) on the worker; passwords in
  `~/.gradle/gradle.properties` (`bedSigningStoreFile`, `bedSigningStorePassword`, `bedSigningKeyAlias`,
  `bedSigningKeyPassword`; or env `ORG_GRADLE_PROJECT_<name>`). Nothing of it is in git (`checks/lib/no-signing-secrets.sh`).
- **Backup**: `/mnt/shared/handoff/bed-signing/` (keystore + `gradle.properties.bed` + README); the hub copies it off the worker.
- **Missing**: building an APK fails with "bed signing key missing"; unit tests and lint still run.
  Restore: copy the keystore back and append `gradle.properties.bed` to `~/.gradle/gradle.properties`.
- **Lost for good**: make a new one, then every phone needs ONE uninstall + reinstall (Android refuses an update
  signed by another key). Lost on the phone: the remembered bed (it scans again) and the Bluetooth permission grant.
  ```
  PW=$(python3 -I -c 'import secrets;print(secrets.token_urlsafe(32))')
  BED_PW="$PW" keytool -genkeypair -storetype PKCS12 -keystore ~/.config/bed/signing.keystore -alias bed \
    -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=bed app, O=personal" -storepass:env BED_PW -keypass:env BED_PW
  ```
  then write the four `bedSigning*` lines (both passwords = `$PW`) and refresh the backup folder.
- **History**: until 2026-12-10 the repo held the public Android debug keystore (password: the Android default).
  Its two lines in old commits are in `.gitleaksignore`, retired.
- **Cert SHA-256** (check with `apksigner verify --print-certs`):
  `5f6144b3667b7ce2fb995391b9b941648fc44bc5e5fe18fb5eba2fce661d0f39`.
versionCode = git commit count.

## No real-bed run from the A06 while it has ghost touches
Owner rule, approved 2026-12-09 (relayed by the hub). Spec 020.

**Rule.** Nothing drives the REAL bed from the A06 while the A06 has ghost touches: not `device/a06-test.sh`,
not any other script, not a manual step.

**Why.** 12 physical touches in 20 min on the A06, all on one vertical line near x≈220 of 720 [measured: n=1,
`getevent -lt` on `/dev/input/event7` "gcore", hub 2026-12-08; `adb shell` cannot write `/dev/input`, so they are
physical]. They caused the Recents/Chrome accident in the v0.1.112 hub test. A stray touch on a motor key would
move the bed with someone in it.

**Allowed.**
- The sim flavor on the A06 ("Cama SIMULADO", `dev.santi.bed.sim`), with a check before every scripted tap that the
  app under test is the resumed activity (`topResumedActivity` in `dumpsys activity activities`); otherwise the
  run aborts.
- The real-bed smoke from the owner's Pixel.
- The real-bed smoke from the A06 again only after a re-listen shows 0 touches: clean screen, USB unplugged,
  `getevent -lt` for at least 20 min, result recorded in `proof/` (file name, date, duration, touch count).

**Guard.** `device/a06-test.sh` reads `ro.product.model` and refuses (exit 2, nothing installed or tapped) on an
A06 (`SM-A065*`) or when the model cannot be read. Override, only after a clean re-listen is recorded in `proof/`:
`BED_A06_RELISTEN_OK=1 device/a06-test.sh`. Tested by `device/test/smoke.sh` (checks/standard).
