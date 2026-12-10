#!/usr/bin/env bash
# Smoke-tests device/a06-test.sh against device/test/fake-adb, which replays a REAL A06 run (logcat + uiautomator
# dump in device/test/fixtures/). Part of checks/standard. New phone formats: add the real capture as a fixture.
set -uo pipefail
cd "$(dirname "$0")/../.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
touch "$T/app.apk"
# Every adb call is logged per run, so a refusal can be checked to come before any install, grant or tap.
printf '#!/usr/bin/env bash\necho "$*" >> "$FAKE_DIR/adb-calls"\nexec "%s" "$@"\n' "$PWD/device/test/fake-adb" > "$T/adb"
chmod +x "$T/adb"
run() { BED_A06_RELISTEN_OK=${OK-1} FAKE_DIR="$T/$1" ADB="$T/adb" OUT_ROOT="$T/$1/out" STEP_WAIT_S=4 CONNECT_WAIT_S=3 \
        bash device/a06-test.sh "$T/app.apk" > "$T/$1.out" 2>&1; echo $?; }
FAILED=0
check() { if [[ $2 == "$3" ]]; then echo "  ok   $1"; else echo "  FAIL $1 (exit $2, want $3)"; tail -15 "$T/$4.out"; FAILED=1; fi; }
mkdir -p "$T/pass" "$T/locked" "$T/wrong" "$T/slow" "$T/a06" "$T/nomodel" "$T/pixel"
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
# Spec 020 AC-110/AC-111, spec 021 hazard H-5 (a ghost touch on the A06 presses a motor key during a real-bed run):
# the A06 (or a model it cannot read) is refused before anything is installed or tapped.
# untouched: the only adb calls before the refusal are get-state and getprop.
untouched() {
  [[ ! -e $T/$1/state.json ]] || { echo "  FAIL $1: the script went on after refusing"; FAILED=1; }
  local extra; extra=$(grep -v -E '^(get-state|shell getprop .*)$' "$T/$1/adb-calls" 2>/dev/null)
  grep -q '^shell getprop ro.product.model$' "$T/$1/adb-calls" 2>/dev/null || { echo "  FAIL $1: adb log empty, check is blind"; FAILED=1; }
  [[ -z $extra ]] || { echo "  FAIL $1: adb calls before refusing: $(tr '\n' ';' <<<"$extra")"; FAILED=1; }
}
check "AC-110 H-5 the A06 is refused"           "$(OK= run a06)" 2 a06
grep -q "ghost touches" "$T/a06.out" || { echo "  FAIL AC-110 no ghost-touch message"; FAILED=1; }
grep -q "DETAILS.md" "$T/a06.out" || { echo "  FAIL AC-110 no pointer to the rule"; FAILED=1; }
untouched a06
check "AC-110 H-5 an unreadable model is refused" "$(OK= FAKE_MODEL= run nomodel)" 2 nomodel
untouched nomodel
# The model string only has to differ from SM-A065*; "Pixel 8" is [assumption], not a capture.
check "AC-111 another phone runs"           "$(OK= FAKE_MODEL='Pixel 8' run pixel)" 0 pixel
exit $FAILED
