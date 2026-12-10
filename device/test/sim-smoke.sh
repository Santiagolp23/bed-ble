#!/usr/bin/env bash
# Smoke-tests device/a06-sim-test.sh and device/a06-hold.sh against device/test/fake-adb-sim (no phone).
# Part of checks/standard.
set -uo pipefail
cd "$(dirname "$0")/../.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
touch "$T/sim.apk" "$T/sim-test.apk"
FAILED=0
check() { if [[ $2 == "$3" ]]; then echo "  ok   $1"; else echo "  FAIL $1 (exit $2, want $3)"; tail -12 "$T/$4.out"; FAILED=1; fi; }
sim() { mkdir -p "$T/$1"; FAKE_DIR="$T/$1" ADB="$PWD/device/test/fake-adb-sim" OUT_ROOT="$T/$1/out" \
        bash device/a06-sim-test.sh "$T/sim.apk" "$T/sim-test.apk" > "$T/$1.out" 2>&1; echo $?; }
hold() { mkdir -p "$T/$1/out"; FAKE_DIR="$T/$1" ADB="$PWD/device/test/fake-adb-sim" OUT="$T/$1/out" \
        bash device/a06-hold.sh HEAD_UP 5 > "$T/$1.out" 2>&1; echo $?; }

check "sim suite: all passing tests give PASS"    "$(FAKE_INSTRUMENT=pass sim pass)" 0 pass
grep -q 'tests: 8  passed: 8' "$T/pass.out" || { echo "  FAIL wrong counts"; FAILED=1; }
grep -q '<testcase classname="dev.santi.bed.sim.KeysTest" name="B3 AC-33 the lounge preset reads Lounge">' "$T"/pass/out/0.1.40-sim/*/junit.xml \
  || { echo "  FAIL junit.xml"; FAILED=1; }
ls "$T"/pass/out/0.1.40-sim/*/bed-sim-1.mp4 >/dev/null 2>&1 || { echo "  FAIL video not pulled"; FAILED=1; }
grep -q '  MEASURE release->STOP n=24 worst=9' "$T/pass.out" && echo "  ok   summary lists the MEASURE lines" \
  || { echo "  FAIL MEASURE lines missing from the summary"; FAILED=1; }
check "sim suite: a failing test gives FAIL"      "$(FAKE_INSTRUMENT=fail sim fail)" 1 fail
grep -q 'only 24 keys found' "$T/fail.out" && grep -q 'tests: 45  passed: 8  failed: 37' "$T/fail.out" || { echo "  FAIL failure message not shown"; FAILED=1; }
check "sim suite: a locked phone is refused"      "$(FAKE_LOCKED=1 sim locked)" 2 locked
check "hold: a full hold"                         "$(hold holdok)" 0 holdok
grep -q 'VERDICT: held all the way' "$T/holdok.out" || { echo "  FAIL hold verdict"; tail -5 "$T/holdok.out"; FAILED=1; }
check "hold: a broken hold runs"                  "$(FAKE_HOLD_BREAK_MS=2000 hold holdbad)" 0 holdbad
grep -q 'VERDICT: the hold broke' "$T/holdbad.out" || { echo "  FAIL broken hold not detected"; tail -5 "$T/holdbad.out"; FAILED=1; }
R=$(awk -f device/lib/hold-report.awk device/test/fixtures/a06-sim-v0.1.40-logcat.txt)
if [[ $(grep -c 'frames' <<<"$R") == 32 && $(grep -c '35s  frames 100  span  29.70 s' <<<"$R") == 8 ]]; then echo "  ok   hold report reads the real A06 logcat"
else echo "  FAIL hold report on the real A06 logcat:"; head -5 <<<"$R"; FAILED=1; fi
# Two runs must land in two folders (v0.1.45: the hold run overwrote the first run's summary).
mkdir -p "$T/two"; for c in dev.santi.bed.sim.KeysTest dev.santi.bed.sim.HoldTest; do
  FAKE_DIR="$T/two" ADB="$PWD/device/test/fake-adb-sim" OUT_ROOT="$T/two/out" bash device/a06-sim-test.sh --class "$c" "$T/sim.apk" "$T/sim-test.apk" >/dev/null 2>&1; done
if [[ $(ls -d "$T"/two/out/0.1.40-sim/*/ | wc -l) == 2 && -d $(ls -d "$T"/two/out/0.1.40-sim/*-KeysTest/ | head -1) ]]; then echo "  ok   each run gets its own folder"
else echo "  FAIL runs share a folder: $(ls "$T"/two/out/0.1.40-sim/)"; FAILED=1; fi
if grep -q 'window_animation_scale 0' "$T/pass/settings.log" && grep -q 'window_animation_scale 1.0' "$T/pass/settings.log"; then
  echo "  ok   animations off during the run, restored after"; else echo "  FAIL animation settings: $(cat "$T/pass/settings.log")"; FAILED=1; fi
[[ ! -e $T/pass/FOLLOWED_LOGCAT ]] && echo "  ok   no background adb logcat left running" || { echo "  FAIL a06-sim-test.sh started a follow-mode logcat"; FAILED=1; }
grep -q 'font_scale' "$T/pass/settings.log" && echo "  ok   font size restored at the end" || { echo "  FAIL font_scale not restored"; FAILED=1; }
# Spec 015 AC-68: the focus guard before the suite (device/lib/focus-guard.sh) and the abort report.
# Fake contract (device/test/fake-adb-sim): FAKE_FOCUS = the focus before BACK 0, 1, 2... (last sticks); BACKs and
# other keyevents in keys.log, `am start` in am.log, `am instrument` in instrument.log; FAKE_ABORT=1 = the device
# suite logged FOCUS-ABORT and the instrumentation crashed. Exit 3 = aborted by the tool.
backs() { cat "$T/$1/keys.log" 2>/dev/null | grep -c '^KEYCODE_BACK$'; }
yes_() { if eval "$2"; then echo "  ok   $1"; else echo "  FAIL $1"; tail -12 "$T/$3.out"; FAILED=1; fi; }
check "AC-68 focus on the app: the suite runs and passes" "$(FAKE_FOCUS=app sim fapp)" 0 fapp
yes_ "AC-68 focus on the app: no BACK sent" '[[ $(backs fapp) == 0 ]]' fapp
yes_ "AC-68 the script opens the sim app before the guard" 'grep -q "dev.santi.bed.sim" "$T/fapp/am.log" 2>/dev/null' fapp
yes_ "AC-68 focus on the app: no focus-guard dump" '[[ -z $(find "$T/fapp/out" -name "focus-guard-*.txt") ]]' fapp
check "AC-68 SearcleTip once: one BACK then the suite passes" "$(FAKE_FOCUS=searcle,app sim fonce)" 0 fonce
yes_ "AC-68 SearcleTip once: exactly one KEYCODE_BACK" '[[ $(backs fonce) == 1 ]]' fonce
yes_ "AC-68 SearcleTip once: focus-guard-1.txt in the run folder holds the dumpsys" \
  'grep -q "mCurrentFocus=Window{5d3a9c1 u0 SearcleTip}" "$T"/fonce/out/0.1.40-sim/*/focus-guard-1.txt 2>/dev/null' fonce
yes_ "AC-68 SearcleTip once: the suite ran" '[[ -s $T/fonce/instrument.log ]]' fonce
check "AC-68 SearcleTip sticks: aborted with exit 3" "$(FAKE_FOCUS=searcle sim fstuck)" 3 fstuck
yes_ "AC-68 SearcleTip sticks: prints ABORTADA foco robado por SearcleTip" \
  'grep -q "ABORTADA: foco robado por SearcleTip" "$T/fstuck.out"' fstuck
yes_ "AC-68 SearcleTip sticks: exactly 3 BACKs" '[[ $(backs fstuck) == 3 ]]' fstuck
yes_ "AC-68 SearcleTip sticks: no am instrument run" '[[ ! -e $T/fstuck/instrument.log ]]' fstuck
yes_ "AC-68 SearcleTip sticks: focus-guard-1..3.txt saved" \
  '(for n in 1 2 3; do grep -q SearcleTip "$T"/fstuck/out/0.1.40-sim/*/focus-guard-$n.txt 2>/dev/null || exit 1; done)' fstuck
check "AC-68 FOCUS-ABORT in the device logcat: exit 3" "$(FAKE_ABORT=1 sim fabort)" 3 fabort
yes_ "AC-68 FOCUS-ABORT: summary.txt ends with RESULT: ABORTADA foco robado por SearcleTip" \
  '[[ $(tail -1 "$T"/fabort/out/0.1.40-sim/*/summary.txt 2>/dev/null) == "RESULT: ABORTADA foco robado por SearcleTip" ]]' fabort
yes_ "AC-68 FOCUS-ABORT: summary.txt has no RESULT: PASS or FAIL" \
  '! grep -qE "^RESULT: (PASS|FAIL)" "$T"/fabort/out/0.1.40-sim/*/summary.txt 2>/dev/null' fabort
# Hub 0.1.77: the scrcpy mirror adds display 11 (focus null) BEFORE display 0. The fake serves the REAL two-display
# dump by default (all cases above); these pin the parser and the other layouts.
source device/lib/focus-guard.sh
FX=device/test/fixtures
yes_ "AC-68 focus_name on the real dump (scrcpy first) reads display 0: the sim app" \
  '[[ $(focus_name < $FX/a06-v0.1.77-dumpsys-window-app.txt) == dev.santi.bed.sim/dev.santi.bed.MainActivity ]]' fapp
yes_ "AC-68 focus_name on the real Circle to Search dump" \
  '[[ $(focus_name < $FX/a06-v0.1.77-dumpsys-window-circle.txt) == com.google.android.googlequicksearchbox/* ]]' fapp
yes_ "AC-68 focus_name: mTopFocusedDisplayId=11 reads display 11 (null)" \
  '[[ -z $(sed s/mTopFocusedDisplayId=0/mTopFocusedDisplayId=11/ $FX/a06-v0.1.77-dumpsys-window-app.txt | focus_name) ]]' fapp
check "AC-68 Circle to Search once: one BACK then the suite passes" "$(FAKE_FOCUS=circle,app sim fcircle)" 0 fcircle
yes_ "AC-68 Circle to Search once: exactly one KEYCODE_BACK" '[[ $(backs fcircle) == 1 ]]' fcircle
check "AC-68 single display, app focused: passes" "$(FAKE_DISPLAYS=single FAKE_FOCUS=app sim fsingle)" 0 fsingle
yes_ "AC-68 single display, app focused: no BACK" '[[ $(backs fsingle) == 0 ]]' fsingle
check "AC-68 single display, SearcleTip once: passes" "$(FAKE_DISPLAYS=single FAKE_FOCUS=searcle,app sim fsingle2)" 0 fsingle2
yes_ "AC-68 single display, SearcleTip once: one BACK" '[[ $(backs fsingle2) == 1 ]]' fsingle2
yes_ "AC-68 FOCUS-ABORT: summary.txt STARTS with the ABORTADA reason" \
  '[[ $(head -1 "$T"/fabort/out/0.1.40-sim/*/summary.txt 2>/dev/null) == "ABORTADA: foco robado por SearcleTip"* ]]' fabort
yes_ "AC-68 FOCUS-ABORT: the runner crash is labelled as the guard, not a crash" \
  'grep -q "ended by the focus guard on purpose" "$T"/fabort/out/0.1.40-sim/*/summary.txt && ! grep -q "crashed or was cut short" "$T"/fabort/out/0.1.40-sim/*/summary.txt' fabort
# Spec 023: physical touches (fake getevent in AOSP's layout, not a capture; fake failure at FAKE_TOUCHES=0).
sum_() { cat "$T"/$1/out/0.1.40-sim/*/summary.txt 2>/dev/null; }
check "AC-124 touches recorded: a passing run still passes" "$(FAKE_TOUCHES=1 sim tpass)" 0 tpass
yes_ "AC-124 getevent -lt runs through a terminal (adb shell -tt) into getevent.txt" \
  'grep -qx -- "-tt getevent -lt" "$T/tpass/getevent.log" && grep -q "add device" "$T"/tpass/out/0.1.40-sim/*/getevent.txt' tpass
yes_ "AC-124 getevent is stopped on the phone at the end" 'grep -q "pkill -INT getevent" "$T/tpass/pkill.log"' tpass
yes_ "AC-124 the monotonic TestRunner log is saved" '[[ -e $(ls "$T"/tpass/out/0.1.40-sim/*/testrunner-monotonic.txt) ]]' tpass
yes_ "AC-125 a run with no failure counts the run's touches" \
  'grep -q "^physical touches on the glass .*: 1 during the run$" <(sum_ tpass) && ! grep -q "near FAIL" <(sum_ tpass)' tpass
check "AC-125 touches near a failure: still FAIL" "$(FAKE_INSTRUMENT=fail FAKE_TOUCHES=-1.5,0.4,-30 sim tnear)" 1 tnear
yes_ "AC-125 the two touches within 2 s are listed with their time from the failure; the one 30 s before is not" \
  'grep -qF "near FAIL hold[B1 AC-34 hold FOOT_UP 15s](dev.santi.bed.sim.HoldTest): 2 physical touch(es), at (from the failure): -1.50 s +0.40 s" <(sum_ tnear)' tnear
yes_ "AC-125 the run's total counts all three" 'grep -q ": 3 during the run$" <(sum_ tnear)' tnear
yes_ "AC-125 touches 2.5 s after the end are outside the window" \
  '[[ $(FAKE_INSTRUMENT=fail FAKE_TOUCHES=2.5 sim tfar) == 1 ]] && grep -q "near FAIL .*: no physical touch from 2 s before it started to 2 s after it ended" <(sum_ tfar)' tfar
yes_ "AC-125 a touch 14 s before the failure (inside the 15 s test) is listed" \
  '[[ $(FAKE_INSTRUMENT=fail FAKE_TOUCHES=-14 sim tin) == 1 ]] && grep -qF "1 physical touch(es), at (from the failure): -14.00 s" <(sum_ tin)' tin
yes_ "AC-126 getevent printed nothing: NOT RECORDED, never 0 touches" \
  '[[ $(FAKE_INSTRUMENT=fail FAKE_GETEVENT=empty sim tnone) == 1 ]] && grep -q "^physical touches: NOT RECORDED" <(sum_ tnone) && ! grep -q "during the run" <(sum_ tnone)' tnone
yes_ "AC-126 failures missing from the monotonic log: cannot be placed" \
  '[[ $(FAKE_INSTRUMENT=fail FAKE_TESTRUNNER=none FAKE_TOUCHES=0 sim tlost) == 1 ]] && grep -q "touches cannot be placed" <(sum_ tlost) && ! grep -q "near FAIL" <(sum_ tlost)' tlost
yes_ "B-1: AC-126 failed tests missing from the monotonic log are counted, even when others are placed (37 failed, 1 logged)" \
  'grep -q "^  36 failed test(s) not in testrunner-monotonic.txt: their touches cannot be placed$" <(sum_ tnear)' tnear
yes_ "AC-126 the result line is unchanged by the touch report" '[[ $(sum_ tnear | grep -c "^RESULT: FAIL$") == 1 ]]' tnear
# Spec 016 AC-71..AC-73 (FAIL or ABORTADA) are in their own file.
bash device/test/guard-smoke.sh || FAILED=1
exit $FAILED
