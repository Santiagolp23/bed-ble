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
grep -q 'tests: 2  passed: 2' "$T/pass.out" || { echo "  FAIL wrong counts"; FAILED=1; }
grep -q '<testcase classname="dev.santi.bed.sim.HoldTest" name="hold\[B1 AC-34 hold HEAD_UP 5s\]">' "$T/pass/out/0.1.40-sim/junit.xml" \
  || { echo "  FAIL junit.xml"; FAILED=1; }
[[ -f $T/pass/out/0.1.40-sim/bed-sim-1.mp4 ]] || { echo "  FAIL video not pulled"; FAILED=1; }
check "sim suite: a failing test gives FAIL"      "$(FAKE_INSTRUMENT=fail sim fail)" 1 fail
grep -q 'STOP at +14980 ms' "$T/fail.out" || { echo "  FAIL failure message not shown"; FAILED=1; }
check "sim suite: a locked phone is refused"      "$(FAKE_LOCKED=1 sim locked)" 2 locked
check "hold: a full hold"                         "$(hold holdok)" 0 holdok
grep -q 'VERDICT: held all the way' "$T/holdok.out" || { echo "  FAIL hold verdict"; tail -5 "$T/holdok.out"; FAILED=1; }
check "hold: a broken hold runs"                  "$(FAKE_HOLD_BREAK_MS=2000 hold holdbad)" 0 holdbad
grep -q 'VERDICT: the hold broke' "$T/holdbad.out" || { echo "  FAIL broken hold not detected"; tail -5 "$T/holdbad.out"; FAILED=1; }
exit $FAILED
