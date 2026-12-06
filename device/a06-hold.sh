#!/usr/bin/env bash
# Exploratory helper (SIMULATED bed only): long-presses one key of "Cama SIMULADO" on the A06 for N seconds
# with `input swipe x y x y ms` and prints the frame timeline the simulated bed received (logcat tag BedSim).
#
#   device/a06-hold.sh <KEY> <seconds>      e.g. device/a06-hold.sh HEAD_UP 15
#   KEY: HEAD_UP HEAD_DOWN TILT_UP TILT_DOWN FOOT_UP FOOT_DOWN BOTH_UP BOTH_DOWN (any key of the screen works)
#
# Prints every frame with its time from the touch and the gap to the previous frame of the same key, then
# a verdict: frames every ~300 ms for the whole hold (max gap), and when STOP came relative to the release.
set -uo pipefail
export MSYS_NO_PATHCONV=1
ADB="${ADB:-/c/Program Files/platform-tools/adb.exe}"
KEY="${1:?usage: a06-hold.sh <KEY> <seconds>}"
SECS="${2:?usage: a06-hold.sh <KEY> <seconds>}"
PKG=dev.santi.bed.sim
OUT="${OUT:-$(mktemp -d)}"

# content-desc of each key in the app (strings.xml; checks/lib/device-desc.sh keeps them in sync)
declare -A DESC=(
  [HEAD_UP]="Subir cabeza" [HEAD_DOWN]="Bajar cabeza"
  [TILT_UP]="Subir inclinación de cabeza" [TILT_DOWN]="Bajar inclinación de cabeza"
  [FOOT_UP]="Subir pies" [FOOT_DOWN]="Bajar pies"
  [BOTH_UP]="Subir cabeza y pies" [BOTH_DOWN]="Bajar cabeza y pies"
)
adb() { "$ADB" "$@"; }
sh_() { adb shell "$@" | tr -d '\r'; }
desc="${DESC[$KEY]:-}"
[[ -n $desc ]] || { echo "unknown key $KEY (use: ${!DESC[*]})"; exit 2; }
[[ "$(adb get-state 2>/dev/null | tr -d '\r')" == device ]] || { echo "REFUSED: no phone on adb"; exit 2; }
if sh_ dumpsys window | grep 'isKeyguardShowing=true' >/dev/null; then echo "REFUSED: the phone is locked"; exit 2; fi
sh_ pm path "$PKG" | grep package: >/dev/null || { echo "REFUSED: $PKG (Cama SIMULADO) is not installed"; exit 2; }

sh_ am start -n "$PKG/dev.santi.bed.MainActivity" >/dev/null
sleep 2
sh_ uiautomator dump /sdcard/bed-ui.xml >/dev/null 2>&1
adb exec-out cat /sdcard/bed-ui.xml > "$OUT/ui.xml"
grep -q 'text="SIMULADO"' "$OUT/ui.xml" || { echo "REFUSED: the screen is not the SIMULADO app"; exit 2; }
xy=$(tr '>' '\n' < "$OUT/ui.xml" | grep -F "content-desc=\"$desc\"" | head -1 |
  sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p' |
  awk '{ printf "%d %d", ($1 + $3) / 2, ($2 + $4) / 2 }')
[[ -n $xy ]] || { echo "key '$desc' not on screen"; exit 1; }

# Clear now and dump once after the hold (a background `adb logcat` is not stopped by `kill` in Git Bash).
adb logcat -c
echo "== holding $KEY ($desc) for ${SECS}s at $xy"
sh_ input swipe $xy $xy $((SECS * 1000))
sleep 1.5
adb logcat -d -v epoch -s BedSim:I BedUi:I > "$OUT/logcat.txt" 2>/dev/null

# Timeline. logcat pads short tags ("I BedSim  : "), so match the tag, optional spaces, then the colon.
tr -d '\r' < "$OUT/logcat.txt" | sed -E 's/ I (Bed[A-Za-z]+) *: / I \1: /' |
  awk -v key="$KEY" -v hold_ms="$((SECS * 1000))" '
    / I BedUi: tap=/ && !t0 { t0 = $1 * 1000; next }
    / I BedSim: rx / {
      if (!t0) t0 = $1 * 1000
      t = $1 * 1000 - t0; name = $7
      gap = (name in last) ? sprintf("+%d", t - last[name]) : ""
      last[name] = t
      printf "%7d ms  %-16s %6s\n", t, name, gap
      if (name == key) { n++; if (n > 1 && t - prev > maxgap) maxgap = t - prev; prev = t; lastkey = t }
      if (name == "STOP" && !stop && t > 50) stop = t
    }
    END {
      printf "\n%s frames: %d, max gap %d ms, last at %d ms; hold was %d ms\n", key, n, maxgap, lastkey, hold_ms
      if (stop) printf "first STOP at %d ms (%+d ms vs release)\n", stop, stop - hold_ms
      ok = (n > 0 && maxgap < 450 && lastkey > hold_ms - 450 && (!stop || stop > hold_ms - 100 || hold_ms > 60000))
      print (ok ? "VERDICT: held all the way" : "VERDICT: the hold broke (see the gap / early STOP above)")
    }'
echo "(raw log: $OUT/logcat.txt)"
