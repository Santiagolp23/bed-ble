# Spec 023: physical touches (kernel, `getevent -lt`) near each failed test (`logcat -v monotonic` TestRunner lines).
# Both clocks are CLOCK_MONOTONIC (A-71, A-73). Informs only: it never changes the run's result.
#   awk -v win=2 -v failed=N -f touch-report.awk testrunner-monotonic.txt getevent.txt
# failed = the run's failed-test count (from summary.txt), to tell "no failure" from "failures not found".
function secs(line) { return substr(line, RSTART + 1, RLENGTH - 2) + 0 }
FNR == NR {
  sub(/\r$/, "")
  if (match($0, /TestRunner *: (started|failed|finished): /)) {
    t = $1 + 0
    head = substr($0, RSTART, RLENGTH); name = substr($0, RSTART + RLENGTH)
    if (head ~ /started/) start[name] = t
    else if (head ~ /finished/) fin[name] = t
    else { nf++; fname[nf] = name; ftime[nf] = t; fstart[nf] = (name in start) ? start[name] : t }
  }
  next
}
{
  sub(/\r$/, "")
  if ($0 ~ /^add device /) devices++
  if (!match($0, /^\[ *[0-9]+\.[0-9]+\]/)) next
  # A new finger = a new tracking id (ffffffff = a finger lifted). BTN_TOUCH DOWN only if no tracking ids at all.
  if ($0 ~ /ABS_MT_TRACKING_ID/ && $NF !~ /^f+$/) touch[++nt] = secs($0)
  else if ($0 ~ /BTN_TOUCH/ && $NF == "DOWN") btn[++nb] = secs($0)
}
END {
  win = (win == "" ? 2 : win)
  if (!devices) {
    print "physical touches: NOT RECORDED (getevent.txt lists no input device; see getevent.err)"
    exit
  }
  if (!nt) for (i = 1; i <= nb; i++) touch[++nt] = btn[i]
  printf "physical touches on the glass (getevent; injected test touches do not show [assumption A-74]): %d during the run\n", nt
  for (f = 1; f <= nf; f++) {
    end = (fname[f] in fin) ? fin[fname[f]] : ftime[f]
    lo = fstart[f] - win; hi = end + win; list = ""; k = 0
    for (i = 1; i <= nt; i++) if (touch[i] >= lo && touch[i] <= hi) { k++; list = list sprintf(" %+.2f s", touch[i] - ftime[f]) }
    if (k) printf "  near FAIL %s: %d physical touch(es), at (from the failure):%s\n", fname[f], k, list
    else printf "  near FAIL %s: no physical touch from %d s before it started to %d s after it ended\n", fname[f], win, win
  }
  # Some failures can be missing (logcat buffer rotated, runner cut short): say so, never drop them silently.
  if (failed + 0 > nf) printf "  %d failed test(s) not in testrunner-monotonic.txt: their touches cannot be placed\n", failed - nf
}
