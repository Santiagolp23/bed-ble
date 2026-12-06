# Specs 015 AC-68 + 016 AC-71: the shell twin of the on-device FocusGuard (app/src/sharedTest/.../FocusGuard.kt).
# Sourced by a06-sim-test.sh; needs `adb` and `sh_` (adb shell, CR stripped). A system pop-up (SearcleTip after Home, hub
# 0.1.73) must not turn the whole suite red, and an app crash must never be reported as a pop-up (kit ADR 0036).
#   focus_guard <out-dir>: waits up to 2 s for the sim app to take focus by itself (A-39: a BACK on the app would close
#   it). Still not: saves <out-dir>/focus-guard-<n>.txt (dumpsys) and .png, then BACK (700 ms pause, at most 3) only on a
#   known pop-up, with the app alive and no crash in the log.
#   Returns 0: the app has focus. 3: a known pop-up stayed (prints its name). 1: anything else, i.e. an app failure or
#   a doubt (prints the reason).
FOCUS_PKG=dev.santi.bed.sim
# The only windows we press BACK on, by exact name. Keep equal to FocusGuard.KNOWN (FocusGuardCrashTest checks).
FOCUS_KNOWN=(
  SearcleTip
  com.google.android.googlequicksearchbox/com.google.android.apps.lens.ContextualSearchEntrypoint
)

# The focused window's name from one `dumpsys window` (mCurrentFocus=Window{<hash> u0 <name>}); empty for null.
# Each display has its own mCurrentFocus; the scrcpy mirror adds a virtual display (id 11 on the A06, focus null)
# listed BEFORE display 0 (hub 0.1.77). Read the display named by mTopFocusedDisplayId, else display 0, else (no
# "Display:" headers) the first mCurrentFocus line. Same rule as FocusGuard.focus.
focus_name() {
  tr -d '\r' | awk '
    { sub(/^[ \t]+/, "") }
    /^Display: mDisplayId=[0-9]+/ { d = $2; sub(/^mDisplayId=/, "", d); disp = d + 0; seen = 1 }
    /^mTopFocusedDisplayId=-?[0-9]+/ { t = $0; sub(/^mTopFocusedDisplayId=/, "", t); top = t + 0; hastop = 1 }
    /^mCurrentFocus=/ {
      v = $0; sub(/^mCurrentFocus=/, "", v); sub(/[ \t]+$/, "", v)
      if (!hasfirst) { first = v; hasfirst = 1 }
      if (seen && !((disp) in f)) f[disp] = v
    }
    END {
      if (hastop && (top in f)) v = f[top]; else if (0 in f) v = f[0]; else if (hasfirst) v = first; else v = ""
      print v
    }' | sed -E 's/^Window\{[0-9a-f]+ u[0-9]+ (.*)\}$/\1/; s/^null$//'
}

# The first line of a `logcat -b crash,system,events` (stdin) that says the sim app, exactly, crashed or hung.
focus_crash() {
  local p=${FOCUS_PKG//./\\.}
  tr -d '\r' | sed -nE "/AndroidRuntime *: Process: $p,|am_(crash|anr) *: \[[0-9]+,[0-9]+,$p,|ANR in $p( |\$)|>>> $p <<</{p;q}"
}

# Why a BACK is not allowed with <window> focused (empty = it is allowed).
focus_doubt() {
  local log hit w
  [[ -n $(sh_ pidof "$FOCUS_PKG") ]] || { echo "the app is not running (focus: ${1:-null})"; return; }
  log=$(sh_ logcat -d -b crash,system,events) && [[ $log == *[![:space:]]* ]] || { echo "cannot read the crash log (focus: ${1:-null})"; return; }
  hit=$(focus_crash <<<"$log")
  [[ -z $hit ]] || { echo "the app crashed or hung (focus: ${1:-null}): $hit"; return; }
  for w in "${FOCUS_KNOWN[@]}"; do [[ $1 == "$w" ]] && return; done
  echo "the app lost the screen to ${1:-null}"
}

focus_guard() {
  local out=$1 backs=0 dump name polls doubt
  while :; do
    for ((polls = 0; ; polls++)); do  # settle: 5 reads, 0.5 s apart (2 s)
      dump=$(sh_ dumpsys window); name=$(focus_name <<<"$dump")
      [[ $name == "$FOCUS_PKG"/* ]] && return 0
      ((polls >= 4)) && break
      sleep 0.5
    done
    printf '%s\n' "$dump" > "$out/focus-guard-$((backs + 1)).txt"
    adb exec-out screencap -p > "$out/focus-guard-$((backs + 1)).png"
    doubt=$(focus_doubt "$name")
    if [[ -n $doubt ]]; then printf '%s\n' "$doubt"; return 1; fi
    if ((backs == 3)); then printf '%s\n' "$name"; return 3; fi
    echo "  focus guard: try=$((backs + 1)) focus=$name, sending BACK" >&2
    sh_ input keyevent KEYCODE_BACK >/dev/null
    backs=$((backs + 1)); sleep 0.7
  done
}
