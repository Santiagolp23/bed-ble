#!/usr/bin/env bash
# Device-sim tier: runs the on-device test suite on the A06 against the SIMULATED bed (app "Cama SIMULADO",
# dev.santi.bed.sim). Never talks to the real bed. Required before any version reaches the owner.
#
#   device/a06-sim-test.sh [--class CLASSES] [sim.apk] [sim-test.apk]
#     defaults: /d/exchange/bed/bed-sim.apk  /d/exchange/bed/bed-sim-test.apk
#   Run in pieces with --class (comma-separated; Class#method for one test). Classes, about:
#     dev.santi.bed.sim.KeysTest     1.5 min  every key, PARAR in every state, Lounge
#     dev.santi.bed.sim.MassageTest  1 min    mode wrap, levels, timer cycle (B2)
#     dev.santi.bed.sim.CancelTest   20 s     slide-off, app leaves the screen mid-hold
#     dev.santi.bed.sim.ScreenTest   15 s     fit on the A06, no split words
#     dev.santi.bed.sim.PositionTest 15 s     head position rises on screen during a 5 s hold
#     dev.santi.bed.sim.HoldTest     5.5 min  1/5/15 s holds on every motor key + one 65 s hold (60 s cap)
#     dev.santi.bed.sim.StopLatencyTest 1.5 min release->STOP over 24 random holds, power button mid-hold x6
#                                    (turns the screen off and back on; the A06's Extend Unlock skips the PIN)
#     dev.santi.bed.sim.CutGestureTest  1 min  hub c1b as a real second finger (hold Subir cabeza, pointer 1 on PARAR), CANCEL and a second
#                                    finger mid-hold, 3 each: STOP <= 100 ms after the cut + a cancel= line
#     dev.santi.bed.sim.SystemBarsTest  10 s   light status bar icons in both phone themes (changes the theme, restores it)
#     dev.santi.bed.sim.TextFitSelfTest 5 s   the "cut label" check catches a label cut on purpose
#     dev.santi.bed.sim.MultiHoldTest  ~4 min  two motor keys at once (spec 013): all 28 pairs, release one, PARAR/preset/3rd finger, 60 s cap
#     dev.santi.bed.sim.PararWinsTest  ~40 s  PARAR against a key/preset queued behind a stalled write, and a link drop mid-hold (spec 017)
#     dev.santi.bed.sim.PararArrivesSimTest ~1.5 min  PARAR with no link, busy link, expiry, massage, third finger (spec 019)
#   Everything: about 19 minutes. summary.txt lists the MEASURE lines (worst cases) and [assumption] WARN lines. Animations are turned off during the run and restored after.
#
# Records the screen (3-minute segments, adb screenrecord's limit) and pulls videos, logcat, the raw
# instrumentation output, a JUnit XML and the phone's real touches (getevent.txt, spec 023) into /d/exchange/bed/device-proof/<version>-sim/<date-time>[-<classes>]/.
# Env: ADB (default "/c/Program Files/platform-tools/adb.exe"), OUT_ROOT (default /d/exchange/bed/device-proof).
# Exit: 0 PASS, 1 FAIL, 2 refused (locked phone, no phone, missing APK), 3 ABORTADA: a known system pop-up kept the
# focus after BACK x3 with the app alive and no crash (specs 015, 016), so the run says nothing about the app. Any doubt
# (launcher, null, crash dialog, unknown window) is FAIL.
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
source "$here/lib/focus-guard.sh"

[[ "$(adb get-state 2>/dev/null | tr -d '\r')" == device ]] || { echo "REFUSED: no phone on adb"; exit 2; }
for f in "$APK" "$TEST_APK"; do [[ -f $f ]] || { echo "REFUSED: missing $f"; exit 2; }; done
sh_ input keyevent KEYCODE_WAKEUP >/dev/null; sleep 1
if sh_ dumpsys window | grep 'isKeyguardShowing=true' >/dev/null; then
  echo "REFUSED: the phone is locked. Unlock the A06 (PIN) and run again; nothing was changed."; exit 2
fi

echo "== install sim app + tests"
adb install -r "$(winpath "$APK")" | tr -d '\r' | tail -1
adb install -r -t "$(winpath "$TEST_APK")" | tr -d '\r' | tail -1
VERSION=$(sh_ dumpsys package "$PKG" | sed -n 's/.*versionName=\([^ ]*\).*/\1/p' | head -1)
[[ -n $VERSION ]] || { echo "FAIL: sim app not installed"; exit 1; }
# One folder per run (a second run must not overwrite the first): <version>-sim/<date-time>[-<classes>]
RUN="$(date +%Y%m%d-%H%M%S)"
[[ -n $CLASS ]] && RUN+="-$(sed 's/dev\.santi\.bed\.sim\.//g; s/[^A-Za-z0-9,]//g; s/,/+/g' <<<"$CLASS")"
OUT="$OUT_ROOT/${VERSION%-sim}-sim/$RUN"; mkdir -p "$OUT"
echo "== version $VERSION, proof in $OUT"
# Diagnostic for B1: a still finger sends no input events, so the screen may time out mid-hold.
echo "screen_off_timeout: $(sh_ settings get system screen_off_timeout) ms" | tee "$OUT/phone.txt"
sh_ getprop ro.product.model >> "$OUT/phone.txt"

# Animations off for the run (standard for device tests): in v0.1.47 taps injected while a window was still
# animating in were lost. The phone's own values are restored at the end.
ANIM_KEYS=(window_animation_scale transition_animation_scale animator_duration_scale)
declare -A ANIM_WAS
for k in "${ANIM_KEYS[@]}"; do ANIM_WAS[$k]=$(sh_ settings get global "$k"); sh_ settings put global "$k" 0; done
restore_anim() { for k in "${ANIM_KEYS[@]}"; do v=${ANIM_WAS[$k]}; [[ $v == null || -z $v ]] && v=1; sh_ settings put global "$k" "$v"; done; }

# No background `adb logcat`: in Git Bash `kill` does not stop adb.exe, so logs leaked into the next run and
# adb processes piled up (hub v0.1.52, 14 left). Clear and enlarge the buffer now, dump it once at the end.
adb logcat -G 16M >/dev/null 2>&1
adb logcat -c
adb logcat -b crash,system,events -c  # plain -c leaves the events buffer: an old crash would count as today's
FONT_WAS=$(sh_ settings get system font_scale)
NIGHT_WAS=$(sh_ cmd uimode night | sed -n 's/^Night mode: \([a-z_]*\).*/\1/p')
# Screen recording in 3-minute segments until the suite ends.
( n=0; while :; do n=$((n + 1)); sh_ screenrecord --time-limit 180 "/sdcard/bed-sim-$n.mp4" >/dev/null 2>&1 || break; done ) &
REC_PID=$!
cleanup() {
  kill "$REC_PID" 2>/dev/null; sh_ pkill -INT screenrecord >/dev/null 2>&1; restore_anim
  [[ -n ${GE_PID:-} ]] && { sh_ pkill -INT getevent >/dev/null 2>&1; sleep 1; kill "$GE_PID" 2>/dev/null; GE_PID=""; }
  [[ -n $FONT_WAS && $FONT_WAS != null ]] && sh_ settings put system font_scale "$FONT_WAS"  # ScreenTest changes it
  [[ -n $NIGHT_WAS ]] && sh_ cmd uimode night "$NIGHT_WAS" >/dev/null  # SystemBarsTest changes it
}
trap cleanup EXIT

# Spec 015 AC-68: open the app and clear any system window that holds the focus before the suite starts.
FG_DIR="/sdcard/Android/data/$PKG/files/focus-guard"  # the on-device guard's dumps (SimTestSupport.guardFocus)
sh_ rm -rf "$FG_DIR" >/dev/null
sh_ am start -W -n "$PKG/dev.santi.bed.MainActivity" >/dev/null
WHY=$(focus_guard "$OUT"); RC=$?
case $RC in
  0) sh_ am force-stop "$PKG" >/dev/null ;;
  3) { echo "ABORTADA: foco robado por $WHY (BACK x3; dumpsys and screenshots in $OUT/focus-guard-*). No test was run."
       echo "RESULT: ABORTADA foco robado por $WHY"; } | tee "$OUT/summary.txt"; exit 3 ;;
  *) sh_ logcat -d -b crash,system,events > "$OUT/crash-log.txt"
     { echo "FAIL: $WHY (dumpsys, screenshot and crash-log.txt in $OUT). No test was run."
       echo "RESULT: FAIL"; } | tee "$OUT/summary.txt"; exit 1 ;;
esac

echo "== running the on-device suite (${CLASS:-all classes, about 8 minutes})"
# Spec 023 AC-124: real finger touches during the run (the kernel's events; injected test touches never show, A-74).
# -tt: a terminal, so getevent writes each line at once and the pkill in cleanup loses none (A-75).
adb shell -tt getevent -lt > "$OUT/getevent.txt" 2> "$OUT/getevent.err" &
GE_PID=$!
ARGS=(-w -r)
[[ -n $CLASS ]] && ARGS+=(-e class "$CLASS")
adb shell am instrument "${ARGS[@]}" "$RUNNER" | tr -d '\r' | tee "$OUT/instrument-raw.txt" |
  awk '/^INSTRUMENTATION_STATUS: test=/ { t = substr($0, 30) }  # after "INSTRUMENTATION_STATUS: test="
       /^INSTRUMENTATION_STATUS_CODE: / { c = $2 + 0; if (c == 0) print "  ok   " t; else if (c < 0) print "  FAIL " t; fflush() }'
cleanup; trap - EXIT; sleep 3
adb logcat -d -v epoch -s BedSim:I BedUi:I BedNotify:I BedProof:I TestRunner:I > "$OUT/logcat.txt" 2>/dev/null
adb logcat -d -v monotonic -s TestRunner:I > "$OUT/testrunner-monotonic.txt" 2>/dev/null  # getevent's clock (A-71, A-73)
sh_ logcat -d -b crash,system,events > "$OUT/crash-log.txt"
adb pull "$FG_DIR" "$(winpath "$OUT")" >/dev/null 2>&1; sh_ rm -rf "$FG_DIR" >/dev/null
for f in $(sh_ ls /sdcard/ | grep '^bed-sim-[0-9]*\.mp4$'); do adb pull "/sdcard/$f" "$(winpath "$OUT/$f")" >/dev/null 2>&1; sh_ rm "/sdcard/$f"; done

{
  echo "version: $VERSION"
  awk -v xml="$OUT/junit.xml" -f "$here/lib/instrument-report.awk" "$OUT/instrument-raw.txt"
  if grep -q 'started: hold\[' "$OUT/logcat.txt"; then
    echo "holds as the simulated bed saw them (span should match the hold; 65 s stops at 59.7 s):"
    awk -f "$here/lib/hold-report.awk" "$OUT/logcat.txt"
  fi
  # Spec 011 (AC-44): worst cases measured on the phone, and [assumption] limits that were missed (warn only).
  if grep -qE 'BedProof *: (MEASURE|WARN)' "$OUT/logcat.txt"; then
    echo "measured (limit 100 ms = owner threshold; WARN = [assumption], does not fail):"
    grep -E 'BedProof *: (MEASURE|WARN)' "$OUT/logcat.txt" | sed -E 's/^.*BedProof *: /  /'
  fi
} > "$OUT/summary.txt"
# Spec 023 AC-125, AC-126: physical touches near each failed test (informs; never changes the result).
NF=$(sed -n 's/^tests: .* failed: \([0-9]*\) .*/\1/p' "$OUT/summary.txt")
awk -v win=2 -v failed="${NF:-0}" -f "$here/lib/touch-report.awk" "$OUT/testrunner-monotonic.txt" "$OUT/getevent.txt" >> "$OUT/summary.txt"
# The app's own crash or ANR during the run, if any.
CRASH=$(focus_crash < "$OUT/crash-log.txt")
[[ -n $CRASH ]] && { sed '/^RESULT: /d' "$OUT/summary.txt"; echo "crash in the app's log: $CRASH"; grep '^RESULT: ' "$OUT/summary.txt"; } > "$OUT/summary.tmp" &&
  mv "$OUT/summary.tmp" "$OUT/summary.txt"
# Spec 015 AC-68: the on-device guard ended the run; the counts above are not an app result. Spec 016 AC-73: unless a
# test had already failed or the app crashed, which stays a FAIL (the runner's cut already made it one).
ABORT=$(sed -n 's/.*BedProof *: FOCUS-ABORT \(foco robado por .*\)$/\1/p' "$OUT/logcat.txt" | tr -d '\r' | head -1)
NFAILED=$(sed -n 's/^tests: .* failed: \([0-9]*\) .*/\1/p' "$OUT/summary.txt")
[[ -n $ABORT && -z $CRASH ]] && ! grep -q '[^[:space:]]' "$OUT/crash-log.txt" && CRASH="crash log unreadable"
if [[ -n $ABORT && ( -n $CRASH || $NFAILED != 0 ) ]]; then
  { echo "FAIL: the app failed, or may have, before the focus guard ended the run ($ABORT).${CRASH:+ $CRASH}"
    sed '/^RESULT: /d' "$OUT/summary.txt"; echo "RESULT: FAIL"; } > "$OUT/summary.tmp" && mv "$OUT/summary.tmp" "$OUT/summary.txt"
  ABORT=""
fi
# The reason goes FIRST; the runner's "Process crashed" is the guard ending the process on purpose (hub 0.1.77).
if [[ -n $ABORT ]]; then
  { echo "ABORTADA: $ABORT (on-phone focus guard, BACK x3; dumpsys and screenshots in $OUT/focus-guard/). Not an app failure."
    sed -e '/^RESULT: /d' \
        -e 's/^instrumentation crashed or was cut short:$/instrumentation ended by the focus guard on purpose (the runner calls it "Process crashed"):/' \
        "$OUT/summary.txt"
    echo "RESULT: ABORTADA $ABORT"; } > "$OUT/summary.tmp" && mv "$OUT/summary.tmp" "$OUT/summary.txt"
fi
cat "$OUT/summary.txt"
[[ -n $ABORT ]] && exit 3
grep -q '^RESULT: PASS' "$OUT/summary.txt"
