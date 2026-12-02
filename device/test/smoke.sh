#!/usr/bin/env bash
# Smoke-tests device/a06-test.sh against device/test/fake-adb, which replays a REAL A06 run (logcat + uiautomator
# dump in device/test/fixtures/). Part of checks/standard. New phone formats: add the real capture as a fixture.
set -uo pipefail
cd "$(dirname "$0")/../.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
touch "$T/app.apk"
run() { FAKE_DIR="$T/$1" ADB="$PWD/device/test/fake-adb" OUT_ROOT="$T/$1/out" STEP_WAIT_S=2 CONNECT_WAIT_S=3 \
        bash device/a06-test.sh "$T/app.apk" > "$T/$1.out" 2>&1; echo $?; }
FAILED=0
check() { if [[ $2 == "$3" ]]; then echo "  ok   $1"; else echo "  FAIL $1 (exit $2, want $3)"; tail -15 "$T/$4.out"; FAILED=1; fi; }
mkdir -p "$T/pass" "$T/locked" "$T/wrong" "$T/slow"
# AC-28: replaying the real A06 run (padded tags, CR line ends, real dump) must PASS; broken runs must fail.
check "a healthy run passes"                "$(run pass)" 0 pass
grep -q "RESULT: PASS" "$T/pass.out" || { echo "  FAIL no PASS line"; FAILED=1; }
[[ ! -e $T/pass/WRONG_KEY_TOUCHED ]] || { echo "  FAIL the test pressed a non-massage key: $(cat "$T/pass/WRONG_KEY_TOUCHED")"; FAILED=1; }
[[ ! -e $T/pass/OUT_OF_SCRIPT ]] || { echo "  FAIL taps differ from the recorded run: $(cat "$T/pass/OUT_OF_SCRIPT")"; FAILED=1; }
[[ $(python3 -c "import json;print(json.load(open('$T/pass/state.json'))['on'])") == 0 ]] || { echo "  FAIL massage left on"; FAILED=1; }
check "a locked phone is refused"           "$(FAKE_LOCKED=1 run locked)" 2 locked
grep -q "phone is locked" "$T/locked.out" || { echo "  FAIL no locked message"; FAILED=1; }
check "screen disagreeing with bed fails"   "$(FAKE_WRONG_UI=1 run wrong)" 1 wrong
check "slow screen (600 ms) fails the p50"  "$(FAKE_SLOW_MS=600 run slow)" 1 slow
exit $FAILED
