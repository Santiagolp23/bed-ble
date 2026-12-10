# bed: details (read on demand; CLAUDE.md points here)

## Signing
`keystore/debug.keystore` (public, password `android`) is committed so updates install over old ones.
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
