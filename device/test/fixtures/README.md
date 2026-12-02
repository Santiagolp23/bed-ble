# Device fixtures

- `a06-v0.1.29-logcat.txt`, `a06-v0.1.29-ui.xml`: REAL captures from the A06 (hub, 2026-12-01). The fake adbs
  replay them or copy their exact line format.
- `instrument-pass.txt`, `instrument-fail.txt`: written to AndroidJUnitRunner's documented `am instrument -r`
  format, NOT yet captured from the A06. Replace them with `instrument-raw.txt` from the first hub run of
  `device/a06-sim-test.sh` (the device-proof folder) — hand-written fixtures hid a parser bug before (spec 005).
