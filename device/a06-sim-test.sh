#!/usr/bin/env bash
# Device-sim tier: runs the on-device test suite on the A06 against the SIMULATED bed (app "Cama SIMULADO",
# dev.santi.bed.sim). Never talks to the real bed. Required before any version reaches the owner.
#
#   device/a06-sim-test.sh [--class dev.santi.bed.sim.HoldTest] [sim.apk] [sim-test.apk]
#     defaults: /d/exchange/bed/bed-sim.apk  /d/exchange/bed/bed-sim-test.apk
#
# Records the screen (3-minute segments, adb screenrecord's limit) and pulls videos, logcat, the raw
# instrumentation output and a JUnit XML into /d/exchange/bed/device-proof/<version>-sim/.
# Env: ADB (default "/c/Program Files/platform-tools/adb.exe"), OUT_ROOT (default /d/exchange/bed/device-proof).
# Exit: 0 PASS, 1 FAIL, 2 refused (locked phone, no phone, missing APK).
set -uo pipefail
export MSYS_NO_PATHCONV=1

ADB="${ADB:-/c/Program Files/platform-tools/adb.exe}"
OUT_ROOT="${OUT_ROOT:-/d/exchange/bed/device-proof}"
CLASS=""
if [[ ${1:-} == --class ]]; then CLASS=$2; shift 2; fi
APK="${1:-/d/exchange/bed/bed-sim.apk}"
TEST_APK="${2:-/d/exchange/bed/bed-sim-test.apk}"
PKG=dev.santi.bed.sim
RUNNER="$PKG.test/androidx.test.runner.AndroidJUnitRunner"

adb() { "$ADB" "$@"; }
sh_() { adb shell "$@" | tr -d '\r'; }
winpath() { command -v cygpath >/dev/null && cygpath -w "$1" || printf '%s' "$1"; }  # adb.exe needs C:\ paths
here="$(cd "$(dirname "$0")" && pwd)"

[[ "$(adb get-state 2>/dev/null | tr -d '\r')" == device ]] || { echo "REFUSED: no phone on adb"; exit 2; }
for f in "$APK" "$TEST_APK"; do [[ -f $f ]] || { echo "REFUSED: missing $f"; exit 2; }; done
sh_ input keyevent KEYCODE_WAKEUP >/dev/null; sleep 1
if sh_ dumpsys window | grep -q 'isKeyguardShowing=true'; then
  echo "REFUSED: the phone is locked. Unlock the A06 (PIN) and run again; nothing was changed."; exit 2
fi

echo "== install sim app + tests"
adb install -r "$(winpath "$APK")" | tr -d '\r' | tail -1
adb install -r -t "$(winpath "$TEST_APK")" | tr -d '\r' | tail -1
VERSION=$(sh_ dumpsys package "$PKG" | sed -n 's/.*versionName=\([^ ]*\).*/\1/p' | head -1)
[[ -n $VERSION ]] || { echo "FAIL: sim app not installed"; exit 1; }
OUT="$OUT_ROOT/${VERSION%-sim}-sim"; mkdir -p "$OUT"
echo "== version $VERSION, proof in $OUT"
# Diagnostic for B1: a still finger sends no input events, so the screen may time out mid-hold.
echo "screen_off_timeout: $(sh_ settings get system screen_off_timeout) ms" | tee "$OUT/phone.txt"
sh_ getprop ro.product.model >> "$OUT/phone.txt"

adb logcat -c
adb logcat -v epoch -s BedSim:I BedUi:I BedNotify:I TestRunner:I > "$OUT/logcat.txt" 2>/dev/null &
LOGCAT_PID=$!
# Screen recording in 3-minute segments until the suite ends.
( n=0; while :; do n=$((n + 1)); sh_ screenrecord --time-limit 180 "/sdcard/bed-sim-$n.mp4" >/dev/null 2>&1 || break; done ) &
REC_PID=$!
cleanup() { kill "$LOGCAT_PID" "$REC_PID" 2>/dev/null; sh_ pkill -INT screenrecord >/dev/null 2>&1; }
trap cleanup EXIT

echo "== running the on-device suite (about 15 minutes for everything)"
ARGS=(-w -r)
[[ -n $CLASS ]] && ARGS+=(-e class "$CLASS")
adb shell am instrument "${ARGS[@]}" "$RUNNER" | tr -d '\r' | tee "$OUT/instrument-raw.txt" |
  awk '/^INSTRUMENTATION_STATUS: test=/ { t = substr($0, 30) }  # after "INSTRUMENTATION_STATUS: test="
       /^INSTRUMENTATION_STATUS_CODE: / { c = $2 + 0; if (c == 0) print "  ok   " t; else if (c < 0) print "  FAIL " t; fflush() }'
cleanup; trap - EXIT; sleep 3
for f in $(sh_ ls /sdcard/ | grep '^bed-sim-[0-9]*\.mp4$'); do adb pull "/sdcard/$f" "$(winpath "$OUT/$f")" >/dev/null 2>&1; sh_ rm "/sdcard/$f"; done

{ echo "version: $VERSION"; awk -v xml="$OUT/junit.xml" -f "$here/lib/instrument-report.awk" "$OUT/instrument-raw.txt"; } | tee "$OUT/summary.txt"
grep -q '^RESULT: PASS' "$OUT/summary.txt"
