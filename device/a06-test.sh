#!/usr/bin/env bash
# REAL-BED SMOKE (optional, owner-approved, short): drives the real bed's massage keys and the light from the
# A06 and checks that what the app shows equals what the bed reports. Exploring and the full automatic suite
# run against the SIMULATED bed instead (device/a06-sim-test.sh); use this only as a final check.
#
#   device/a06-test.sh [path/to/bed-debug.apk]        default /d/exchange/bed/bed-debug.apk
#
# Never touches motor or preset keys (someone may be in the bed). Ends with massage off.
# Env: ADB (default "/c/Program Files/platform-tools/adb.exe"), OUT_ROOT (default /d/exchange/bed/device-proof),
#      P50_MAX_MS (default 400), STEP_WAIT_S (default 5), CONNECT_WAIT_S (default 45).
# Exit: 0 PASS, 1 FAIL, 2 refused (phone locked / not connected / app never connected to the bed / the A06 (spec 020)).
# Env BED_A06_RELISTEN_OK=1: allow the A06, only after a clean re-listen is recorded in proof/ (DETAILS.md).
set -uo pipefail
export MSYS_NO_PATHCONV=1

ADB="${ADB:-/c/Program Files/platform-tools/adb.exe}"
APK="${1:-/d/exchange/bed/bed-debug.apk}"
PKG=dev.santi.bed
OUT_ROOT="${OUT_ROOT:-/d/exchange/bed/device-proof}"
P50_MAX_MS="${P50_MAX_MS:-400}"
STEP_WAIT_S="${STEP_WAIT_S:-5}"
CONNECT_WAIT_S="${CONNECT_WAIT_S:-45}"

# Content descriptions of the keys this test may press (strings.xml; checks/lib/device-desc.sh keeps them in sync).
DESC_TOGGLE="Encender o apagar el masaje"
DESC_TIMER="Tiempo de masaje: 10, 20 o 30 minutos"
DESC_HEAD_UP="Masaje de cabeza más fuerte"
DESC_FOOT_UP="Masaje de pies más fuerte"
DESC_MODE_NEXT="Modo de masaje siguiente"
DESC_STOP="Parar todo"
DESC_LIGHT="Luz"
TEXT_CONNECTED="Conectada"

adb() { "$ADB" "$@"; }
sh_() { adb shell "$@" | tr -d '\r'; }
winpath() { command -v cygpath >/dev/null && cygpath -w "$1" || printf '%s' "$1"; }  # adb.exe needs C:\ paths
now_ms() { date +%s%3N; }
FAILS=()
fail() { FAILS+=("$1"); echo "  ✗ $1"; }
ok() { echo "  ✓ $1"; }

# ---------------------------------------------------------------- preconditions
[[ -x "$ADB" || -n "$(command -v "$ADB" 2>/dev/null)" ]] || { echo "REFUSED: adb not found at $ADB"; exit 2; }
[[ "$(adb get-state 2>/dev/null | tr -d '\r')" == device ]] || { echo "REFUSED: no phone on adb (adb get-state != device)"; exit 2; }
[[ -f "$APK" ]] || { echo "REFUSED: APK not found: $APK"; exit 2; }
# Spec 020 AC-110: never the real bed from the A06 while it has ghost touches (DETAILS.md). Model from 35 real hub runs:
# SM-A065M [measured: n=35, device-proof/*/phone.txt, hub]. An unreadable model is a doubt: refused too.
MODEL=$(sh_ getprop ro.product.model)
if [[ ${BED_A06_RELISTEN_OK:-} != 1 && ( -z $MODEL || $MODEL == SM-A065* ) ]]; then
  echo "REFUSED: phone '${MODEL:-unknown}' may be the A06, which has ghost touches: no real-bed run from it."
  echo "  Use the owner's Pixel. Rule and override (only after a clean 20-min re-listen recorded in proof/): DETAILS.md"
  exit 2
fi
sh_ input keyevent KEYCODE_WAKEUP >/dev/null
sleep 1
if sh_ dumpsys window | grep 'isKeyguardShowing=true' >/dev/null; then
  echo "REFUSED: the phone is locked. Unlock the A06 (PIN) and run again; nothing was changed."
  exit 2
fi

# ---------------------------------------------------------------- install + launch
echo "== install $APK"
adb install -r "$(winpath "$APK")" | tr -d '\r' | tail -1
VERSION=$(sh_ dumpsys package "$PKG" | sed -n 's/.*versionName=\([^ ]*\).*/\1/p' | head -1)
[[ -n "$VERSION" ]] || { echo "FAIL: app not installed"; exit 1; }
OUT="$OUT_ROOT/$VERSION"; mkdir -p "$OUT"
LOG="$OUT/logcat.txt"; : > "$LOG"
echo "== version $VERSION, proof in $OUT"
sh_ pm grant "$PKG" android.permission.BLUETOOTH_SCAN >/dev/null 2>&1
sh_ pm grant "$PKG" android.permission.BLUETOOTH_CONNECT >/dev/null 2>&1
sh_ am force-stop "$PKG"
adb logcat -c
adb logcat -v epoch -s BedNotify:I BedUi:I > "$LOG" 2>/dev/null &
LOGCAT_PID=$!
# In Git Bash `kill` does not stop the Windows adb.exe behind $!; kill it by its Windows PID too (hub v0.1.52).
cleanup() {
  if [[ -r /proc/$LOGCAT_PID/winpid ]] && command -v taskkill >/dev/null; then
    taskkill /F /PID "$(cat /proc/$LOGCAT_PID/winpid)" >/dev/null 2>&1
  fi
  kill "$LOGCAT_PID" 2>/dev/null
}
trap cleanup EXIT
sh_ am start -n "$PKG/.MainActivity" >/dev/null

DUMP="$OUT/.ui.xml"
dump_ui() { sh_ uiautomator dump /sdcard/bed-ui.xml >/dev/null 2>&1; adb exec-out cat /sdcard/bed-ui.xml > "$DUMP" 2>/dev/null; }
# Center of the first node whose content-desc (or text) equals $1, as "x y".
center_of() {
  local attr="${2:-content-desc}"
  tr '>' '\n' < "$DUMP" | grep -F "$attr=\"$1\"" | head -1 |
    sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p' |
    awk '{ printf "%d %d", ($1 + $3) / 2, ($2 + $4) / 2 }'
}
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }

echo "== waiting for $TEXT_CONNECTED (max ${CONNECT_WAIT_S}s)"
deadline=$((SECONDS + CONNECT_WAIT_S))
until dump_ui && grep -q "text=\"$TEXT_CONNECTED\"" "$DUMP"; do
  if ((SECONDS > deadline)); then
    shot 00-not-connected
    echo "REFUSED: the app did not connect to the bed in ${CONNECT_WAIT_S}s (bed off, out of range or OKIN app open?)"
    exit 2
  fi
  sleep 1
done
ok "connected"

# ---------------------------------------------------------------- log helpers
# Log lines (-v epoch): "<spaces><epoch.sss> <pid> <tid> I <Tag><padding>: <msg>\r". logcat pads short tags
# ("I BedUi   : tap=..."), so every reader goes through lines_after, which drops the CR and the padding.
lines_after() { tail -n +"$(($1 + 1))" "$LOG" | tr -d '\r' | sed -E 's/ I (Bed[A-Za-z]+) *: / I \1: /'; }
# Last state line shown by the app with source BED, after line $1: "on=.. min=.. timer=.. mode=.. head=.. foot=.."
last_bed_state() { lines_after "$1" | grep 'BedUi: state ' | grep 'src=BED' | tail -1 | sed 's/.*BedUi: state \(.*\) src=BED.*/\1/'; }
# Last decoded reply after line $1, converted to the same fields as BedUi (minutes rounded up).
last_decoded() {
  lines_after "$1" | grep 'BedNotify: rx=' | grep 'decoded=' | tail -1 | sed 's/.*decoded=//' |
    awk '{ for (i = 1; i <= NF; i++) { split($i, kv, "="); v[kv[1]] = kv[2] }
           m = (v["left"] == "?") ? "?" : int((v["left"] + 59) / 60)
           printf "on=%s min=%s timer=%s mode=%s head=%s foot=%s", v["on"], m, v["timer"], v["mode"], v["head"], v["foot"] }'
}
field() { sed -n "s/.*\b$2=\([^ ]*\).*/\1/p" <<<"$1"; }
ts_of() { awk '{ printf "%d", $1 * 1000 }' <<<"$1"; }

TAP_TX=(); TAP_UI=(); TAP_BED=()
# latency <from-line>: tap->tx, tap->first BedUi state, tap->first BedUi state from the bed (ms)
latency() {
  local tail tap tx ui bed
  tail=$(lines_after "$1")
  tap=$(grep -m1 'BedUi: tap=' <<<"$tail")
  [[ -n $tap ]] || { fail "$2: the app logged no tap (BedUi tap=)"; return; }
  local cmd=${tap##*tap=}
  local after_tap; after_tap=$(sed -n "/BedUi: tap=$cmd/,\$p" <<<"$tail")
  tx=$(grep -m1 "BedNotify: tx=$cmd" <<<"$after_tap")
  ui=$(grep -m1 'BedUi: state ' <<<"$after_tap")
  bed=$(grep 'BedUi: state ' <<<"$after_tap" | grep -m1 'src=BED')
  local t0; t0=$(ts_of "$tap")
  [[ -n $tx ]] && TAP_TX+=($(($(ts_of "$tx") - t0)))
  [[ -n $ui ]] && TAP_UI+=($(($(ts_of "$ui") - t0)))
  [[ -n $bed ]] && TAP_BED+=($(($(ts_of "$bed") - t0)))
  echo "    latency: tap->tx $([[ -n $tx ]] && echo $(($(ts_of "$tx") - t0)) || echo '-') ms," \
       "tap->screen $([[ -n $ui ]] && echo $(($(ts_of "$ui") - t0)) || echo '-') ms," \
       "tap->bed-confirmed $([[ -n $bed ]] && echo $(($(ts_of "$bed") - t0)) || echo '-') ms"
}
p50() { (($# == 0)) && { echo "-"; return; }; printf '%s\n' "$@" | sort -n | awk '{ a[NR] = $1 } END { print a[int((NR + 1) / 2)] }'; }

# ---------------------------------------------------------------- one step
# step <name> <content-desc> <check>: tap, wait until the app shows a bed-confirmed state that equals the last
# decoded reply and passes <check> (a bash expression over $on $min $timer $mode $head $foot), check the screen.
STEP_N=0
step() {
  local name=$1 desc=$2 check=$3
  STEP_N=$((STEP_N + 1))
  echo "== $STEP_N. $name"
  dump_ui
  local xy; xy=$(center_of "$desc")
  [[ -n $xy ]] || { fail "$name: key '$desc' not on screen"; shot "$(printf '%02d' $STEP_N)-$name-missing"; return; }
  local mark; mark=$(wc -l < "$LOG")
  sh_ input tap $xy
  local deadline=$((SECONDS + STEP_WAIT_S)) shown="" decoded="" good=""
  while ((SECONDS <= deadline)); do
    sleep 0.3
    shown=$(last_bed_state "$mark"); decoded=$(last_decoded "$mark")
    if [[ -n $shown && $shown == "$decoded" ]]; then
      local on min timer mode head foot
      on=$(field "$shown" on); min=$(field "$shown" min); timer=$(field "$shown" timer)
      mode=$(field "$shown" mode); head=$(field "$shown" head); foot=$(field "$shown" foot)
      if eval "$check"; then good=1; break; fi
    fi
  done
  if [[ -n $good ]]; then ok "$name: bed and screen agree: $shown"; else
    fail "$name: expected ($check); screen=[$shown] bed=[$decoded]"; fi
  # What the screen shows (uiautomator) must match the bed too.
  dump_ui
  local on_txt; on_txt=$([[ $(field "$decoded" on) == 1 ]] && echo encendido || echo apagado)
  grep -q "$on_txt" "$DUMP" || fail "$name: screen does not say '$on_txt'"
  if [[ $(field "$decoded" on) == 1 ]]; then
    local m; m=$(field "$decoded" min)
    grep -qE "quedan ($m|$((m - 1))) min" "$DUMP" || fail "$name: screen does not say 'quedan $m min'"
  elif grep -q 'quedan [0-9]* min' "$DUMP"; then fail "$name: screen shows minutes left while massage is off"; fi
  shot "$(printf '%02d' $STEP_N)-$name"
  latency "$mark" "$name"
  LAST_MODE=$(field "$decoded" mode)
}

# ---------------------------------------------------------------- sequence (massage keys + PARAR only)
LAST_MODE=1
dump_ui
mark0=$(wc -l < "$LOG"); sleep 3
if [[ $(field "$(last_decoded "$mark0")" on) == 1 ]]; then
  echo "== massage was on: PARAR first"
  xy=$(center_of "$DESC_STOP"); [[ -n $xy ]] && sh_ input tap $xy; sleep 2
fi

step on        "$DESC_TOGGLE"    '[[ $on == 1 && $timer == 10 ]]'
step timer-20  "$DESC_TIMER"     '[[ $on == 1 && $timer == 20 ]]'
step timer-30  "$DESC_TIMER"     '[[ $on == 1 && $timer == 30 ]]'
step timer-off "$DESC_TIMER"     '[[ $on == 0 ]]'
step head-up   "$DESC_HEAD_UP"   '[[ $on == 1 && $head -ge 1 ]]'
step foot-up   "$DESC_FOOT_UP"   '[[ $on == 1 && $foot -ge 1 ]]'
# The bed's mode range is not known (it went 3 -> 4 on 2026-12-01): only require that it changed.
step mode-next "$DESC_MODE_NEXT" '[[ $on == 1 && $mode != '"$LAST_MODE"' ]]'
step parar-1   "$DESC_STOP"      '[[ $on == 0 ]]'
step parar-2   "$DESC_STOP"      '[[ $on == 0 ]]'

# ---------------------------------------------------------------- light: toggled twice (back as it was)
# The status reply has no light state, so this is reported, not asserted: look at the bed light.
echo "== light x2"
mark=$(wc -l < "$LOG")
for _ in 1 2; do dump_ui; xy=$(center_of "$DESC_LIGHT"); [[ -n $xy ]] && sh_ input tap $xy; sleep 1.5; done
echo "  info: LIGHT frames sent: $(lines_after "$mark" | grep -c 'BedNotify: tx=LIGHT') (expected 2; the light should be as it was)"

# ---------------------------------------------------------------- end: massage must be off
sleep 2
final=$(last_decoded 0)
if [[ $(field "$final" on) != 0 ]]; then
  fail "massage still on at the end: pressing PARAR again"
  dump_ui; xy=$(center_of "$DESC_STOP"); [[ -n $xy ]] && sh_ input tap $xy
fi

P50_TX=$(p50 "${TAP_TX[@]}"); P50_UI=$(p50 "${TAP_UI[@]}"); P50_BED=$(p50 "${TAP_BED[@]}")
if [[ $P50_UI == - ]]; then fail "no tap->screen latency measured"
elif ((P50_UI > P50_MAX_MS)); then fail "p50 tap->screen ${P50_UI} ms > ${P50_MAX_MS} ms"; fi

{
  echo "version: $VERSION"
  echo "p50 tap->tx: ${P50_TX} ms | p50 tap->screen: ${P50_UI} ms (max ${P50_MAX_MS}) | p50 tap->bed-confirmed: ${P50_BED} ms"
  if ((${#FAILS[@]} == 0)); then echo "RESULT: PASS ($STEP_N steps)"; else
    echo "RESULT: FAIL (${#FAILS[@]})"; printf ' - %s\n' "${FAILS[@]}"; fi
} | tee "$OUT/summary.txt"
((${#FAILS[@]} == 0))
