#!/usr/bin/env bash
# Spec 016 AC-71..AC-73: device/lib/focus-guard.sh and device/a06-sim-test.sh's verdict (FAIL or ABORTADA) against
# device/test/fake-adb-sim (no phone). Run by sim-smoke.sh. Crash lines and dialog titles are the standard Android
# layout, not captures (A-42).
set -uo pipefail
cd "$(dirname "$0")/../.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
touch "$T/sim.apk" "$T/sim-test.apk"
FAILED=0
FX=device/test/fixtures
SEARCLE=SearcleTip
CIRCLE=com.google.android.googlequicksearchbox/com.google.android.apps.lens.ContextualSearchEntrypoint

ok() { echo "  ok   $1"; }
bad() { echo "  FAIL $1"; FAILED=1; }
is() { if [[ $2 == "$3" ]]; then ok "$1"; else bad "$1 (got '$2', want '$3')"; fi; }  # is <what> <got> <want>

# One run; FAKE_* come from the caller's environment. Sets EXIT, SUM (summary.txt), DIR (run folder).
run() {
  mkdir -p "$T/$1"
  FAKE_DIR="$T/$1" ADB="$PWD/device/test/fake-adb-sim" OUT_ROOT="$T/$1/out" \
    bash device/a06-sim-test.sh "$T/sim.apk" "$T/sim-test.apk" > "$T/$1.out" 2>&1
  EXIT=$?
  DIR=$(find "$T/$1/out" -mindepth 2 -maxdepth 2 -type d 2>/dev/null | head -1); SUM="$DIR/summary.txt"
}
backs() { cat "$T/$1/keys.log" 2>/dev/null | grep -c '^KEYCODE_BACK$'; }
ran() { if [[ -s $T/$1/instrument.log ]]; then echo yes; else echo no; fi; }
last() { tail -1 "$SUM" 2>/dev/null; }
result() { grep '^RESULT: ' "$SUM" 2>/dev/null | paste -sd'|'; }  # after a suite MEASURE lines may follow it; only one allowed
proof() { if [[ -s $DIR/focus-guard-$1.txt && $(head -c 4 "$DIR/focus-guard-$1.png" 2>/dev/null | tail -c 3) == PNG ]]; then echo saved; else echo missing; fi; }

# The guard says Fail before the suite: exit 1, RESULT: FAIL, no test run, proof saved, <backs> BACKs.
fails() {  # fails <name> <what> <backs>; FAKE_* from the environment
  run "$1"
  is "$2: exit 1" "$EXIT" 1
  is "$2: BACKs sent" "$(backs "$1")" "$3"
  is "$2: no test run" "$(ran "$1")" no
  is "$2: summary.txt ends" "$(last)" "RESULT: FAIL"
  if grep -qE '^FAIL: .+' "$T/$1.out"; then ok "$2: prints FAIL: <reason>"; else bad "$2: no 'FAIL: <reason>' line"; tail -3 "$T/$1.out"; fi
  if grep -q ABORTADA "$T/$1.out"; then bad "$2: a Fail reads as ABORTADA"; fi
  is "$2: dumpsys and screenshot" "$(proof 1)" saved
}
stolen() {  # stolen <name> <what> <window>
  run "$1"
  is "$2: exit 3" "$EXIT" 3
  is "$2: BACKs sent" "$(backs "$1")" 3
  is "$2: no test run" "$(ran "$1")" no
  is "$2: summary.txt ends" "$(last)" "RESULT: ABORTADA foco robado por $3"
  if grep -qF "ABORTADA: foco robado por $3" "$T/$1.out"; then ok "$2: prints ABORTADA"; else bad "$2: no ABORTADA line"; fi
  is "$2: proof 1" "$(proof 1)" saved; is "$2: proof 3" "$(proof 3)" saved
}
passes() {  # passes <name> <what> <backs>
  run "$1"
  is "$2: exit 0" "$EXIT" 0
  is "$2: BACKs sent" "$(backs "$1")" "$3"
  is "$2: the suite ran" "$(ran "$1")" yes
  is "$2: verdict" "$(result)" "RESULT: PASS"
}

# Each run takes 5-13 s, nearly all sleeps [measured: n=30 in a row, 4.5 min], so the cases run side by side.
PIDS=(); NAMES=()
bg() { ( FAILED=0; "$@"; exit $FAILED ) > "$T/$2.res" 2>&1 & PIDS+=($!); NAMES+=("$2"); }
collect() {
  local i
  for i in "${!PIDS[@]}"; do wait "${PIDS[i]}" || FAILED=1; cat "$T/${NAMES[i]}.res"; done
  PIDS=(); NAMES=()
}

echo "AC-71 AC-72 before the suite: Fail"
FAKE_FOCUS=launcher FAKE_DEAD=1 FAKE_CRASH=fatal bg fails crash "AC-71 crash on launch" 0
FAKE_FOCUS=error FAKE_CRASH=fatal bg fails dialog "AC-71 crash dialog" 0
FAKE_FOCUS=error bg fails dialog2 "AC-71 crash dialog, nothing in the log" 0
FAKE_FOCUS=anr bg fails anr "AC-71 not responding dialog" 0
FAKE_FOCUS=launcher bg fails launcher "AC-71 launcher" 0
FAKE_FOCUS=null bg fails null "AC-71 null focus" 0
FAKE_FOCUS=unknown bg fails unknown "AC-71 A-43 unknown window" 0
FAKE_FOCUS=real bg fails real "AC-71 the real app" 0
for kind in fatal anr native; do
  FAKE_FOCUS=searcle FAKE_CRASH=$kind bg fails "known-$kind" "AC-71 A-42 SearcleTip with a crash in the log ($kind)" 0
done
FAKE_FOCUS=searcle FAKE_CRASH=empty bg fails known-empty "AC-71 SearcleTip with an empty log" 0
FAKE_FOCUS=searcle FAKE_DEAD=1 bg fails known-dead "AC-71 SearcleTip with the app dead" 0
FAKE_FOCUS=searcle FAKE_CRASH=none,fatal bg fails later "AC-71 a crash after the first BACK" 1
FAKE_FOCUS=searcle FAKE_CRASH=none,none,none,fatal bg fails later3 "AC-71 a crash after the third BACK" 3

collect

echo "AC-71 AC-72 before the suite: Stolen"
FAKE_FOCUS=circle bg stolen circle "AC-71 Circle to Search stuck (real dump)" "$CIRCLE"
FAKE_FOCUS=searcle bg stolen searcle "AC-71 SearcleTip stuck" "$SEARCLE"

collect

echo "AC-71 AC-72 the suite runs"
passes_scrcpy() {
  passes "$1" "AC-71 scrcpy display first, app focused (real dump)" 0
  is "AC-71 app focused: no proof files" "$(find "$DIR" -name 'focus-guard-*')" ""
}
passes_once() {
  passes "$1" "AC-71 Circle to Search once" 1
  is "AC-71 Circle to Search once: proof" "$(proof 1)" saved
  local order; order=$(grep -xE 'dumpsys|screencap|KEYCODE_BACK' "$T/$1/order.log" | uniq | paste -sd' ')
  if [[ $order == *"dumpsys screencap KEYCODE_BACK"* ]]; then ok "AC-71 dumpsys, then screenshot, then BACK"
  else bad "AC-71 dumpsys, then screenshot, then BACK (got: $order)"; fi
}
# A crash from before the run. The fake keeps it until the events buffer is cleared (plain `logcat -c` does not).
passes_old() {
  mkdir -p "$T/$1"
  printf '12-05 09:00:00.123  1446  1446 I am_crash: [100,0,dev.santi.bed.sim,545832518,java.lang.Error,old,X.kt,1,0]\r\n' > "$T/$1/old-crash"
  passes "$1" "AC-72 a crash from before the run does not count" 1
  local b
  for b in crash system events; do
    if grep -E -- "-b (all|[a-z,]*\b$b\b)" "$T/$1/clears.log" >/dev/null 2>&1; then ok "AC-72 the $b buffer is cleared"
    else bad "AC-72 the $b buffer is not cleared: $(cat "$T/$1/clears.log" 2>/dev/null)"; fi
  done
}
bg passes_scrcpy scrcpy
FAKE_FOCUS=circle,app bg passes_once once
FAKE_FOCUS=searcle,app FAKE_CRASH=other bg passes other "AC-71 another package's crash is ignored" 1
FAKE_FOCUS=searcle,app bg passes_old old
FAKE_FOCUS=searcle,app bg passes tip "AC-71 SearcleTip once" 1
collect

echo "AC-73 the verdict after the suite"
aborted() {  # aborted <name> <what>
  run "$1"
  is "$2: exit" "$EXIT" 3
  is "$2: summary.txt ends" "$(last)" "RESULT: ABORTADA foco robado por SearcleTip"
  is "$2: one verdict" "$(result)" "$(last)"
}
FAKE_ABORT=1 bg aborted abort "AC-73 abort, nothing failed"
FAKE_ABORT=1 FAKE_CRASH=other bg aborted abort-other "AC-73 abort with another package's crash"
verdict_fail() {  # verdict_fail <name> <what>
  run "$1"
  is "$2: exit" "$EXIT" 1
  is "$2: the suite ran" "$(ran "$1")" yes
  is "$2: verdict" "$(result)" "RESULT: FAIL"
}
FAKE_ABORT=1 FAKE_INSTRUMENT=fail bg verdict_fail abort-fail "AC-73 abort after a failed test"
for kind in fatal anr native; do
  FAKE_ABORT=1 FAKE_CRASH=$kind bg verdict_fail "abort-$kind" "AC-73 abort with a crash in the log ($kind)"
done
FAKE_ABORT=1 FAKE_CRASH=empty bg verdict_fail abort-empty "AC-73 abort with an unreadable crash log"
FAKE_CUT=1 bg verdict_fail cut "AC-73 output cut short"
collect

echo "AC-71 the shell functions"
source device/lib/focus-guard.sh
is "AC-71 A-43 FOCUS_KNOWN" "$(printf '%s\n' ${FOCUS_KNOWN[@]+"${FOCUS_KNOWN[@]}"} | sort | paste -sd' ')" \
  "$(printf '%s\n' "$SEARCLE" "$CIRCLE" | sort | paste -sd' ')"
crash_lines() {  # standard Android layout, not captures (A-42)
  cat <<L
12-06 10:00:01.100 19970 19970 E AndroidRuntime: Process: $1, PID: 19970
12-06 10:00:01.200  1446  2210 I am_crash: [19970,0,$1,545832518,java.lang.IllegalStateException,boom,X.kt,1,0]
12-06 10:00:01.200  1446  2210 I am_anr  : [0,19970,$1,545832518,Input dispatching timed out]
12-06 10:00:01.300  1446  2210 E ActivityManager: ANR in $1 (dev.x/dev.x.MainActivity)
12-06 10:00:01.300  1446  2210 E ActivityManager: ANR in $1
12-06 10:00:01.400 20100 20100 F DEBUG   : pid: 19970, tid: 19970, name: ti.bed.sim  >>> $1 <<<
L
}
if declare -F focus_crash >/dev/null; then
  while IFS= read -r line; do
    is "AC-71 A-42 focus_crash: ${line:33:30}" "$(printf 'healthy line\n%s\nhealthy line\n' "$line" | focus_crash)" "$line"
  done < <(crash_lines dev.santi.bed.sim)
  is "AC-71 focus_crash: the first line only" "$(crash_lines dev.santi.bed.sim | focus_crash)" "$(crash_lines dev.santi.bed.sim | head -1)"
  for pkg in dev.santi.bed dev.santi.bed.sim2 dev.santi.bed.simulator x.dev.santi.bed.sim com.other; do
    is "AC-71 focus_crash ignores $pkg" "$(crash_lines "$pkg" | focus_crash)" ""
  done
else bad "AC-71 focus_crash does not exist in device/lib/focus-guard.sh"; fi
exit $FAILED
