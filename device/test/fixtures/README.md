# Device fixtures

- `a06-v0.1.29-logcat.txt`, `a06-v0.1.29-ui.xml`: REAL captures from the A06 (hub, 2026-12-01). The fake adbs
  replay them or copy their exact line format.
- `instrument-fail.txt`: REAL `am instrument -r` output of the first A06 sim run (v0.1.40, 45 tests, 37 failed).
- `instrument-pass.txt`: the passing blocks of that same real output, verbatim, with the runner's OK tail.
- `a06-sim-v0.1.40-logcat.txt`: REAL logcat of that run (BedSim/BedUi/BedNotify/TestRunner); `lib/hold-report.awk`
  must read it (32 holds, 35 s ones at 29.7 s).
- `a06-v0.1.73-focus-logcat.txt`: REAL WindowManager `Changing focus` lines from the A06 (hub charters 0.1.73 and an
  earlier run). The fake adb builds `mCurrentFocus=<token>` from these exact tokens (spec 015 A-40). The SearcleTip
  token has the same layout with the name the hub recorded (`SearcleTip`); a full real `dumpsys window` is still to
  be captured.
- `a06-v0.1.77-dumpsys-window-app.txt`, `a06-v0.1.77-dumpsys-window-circle.txt`: REAL full `dumpsys window` from
  the A06 (hub 0.1.77), with the scrcpy mirror open: display 11 (focus null) is listed BEFORE display 0, then
  `mTopFocusedDisplayId=0`. App focused / Google Circle to Search focused (Home long-press). Both focus guards and
  the fake adb's default reply use them.
