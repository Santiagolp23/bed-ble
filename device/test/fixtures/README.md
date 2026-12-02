# Device fixtures

- `a06-v0.1.29-logcat.txt`, `a06-v0.1.29-ui.xml`: REAL captures from the A06 (hub, 2026-12-01). The fake adbs
  replay them or copy their exact line format.
- `instrument-fail.txt`: REAL `am instrument -r` output of the first A06 sim run (v0.1.40, 45 tests, 37 failed).
- `instrument-pass.txt`: the passing blocks of that same real output, verbatim, with the runner's OK tail.
- `a06-sim-v0.1.40-logcat.txt`: REAL logcat of that run (BedSim/BedUi/BedNotify/TestRunner); `lib/hold-report.awk`
  must read it (32 holds, 35 s ones at 29.7 s).
