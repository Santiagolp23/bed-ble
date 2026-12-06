# Spec 015 AC-68: the shell twin of the on-device FocusGuard (app/src/sharedTest/.../FocusGuard.kt). Sourced by
# a06-sim-test.sh; needs `sh_` (adb shell, CR stripped). A system window (SearcleTip after Home, hub 0.1.73) must
# not turn the whole suite red without one touch reaching the app.
#   focus_guard <out-dir>: waits up to 2 s for our app to take focus by itself (A-39: a BACK on the app would close
#   it), else saves the dumpsys as <out-dir>/focus-guard-<n>.txt and sends BACK (700 ms pause), at most 3 times.
#   Returns 0 when the app has focus; else prints the window that kept it and returns 1.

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

focus_guard() {
  local out=$1 backs=0 dump name polls
  while :; do
    for ((polls = 0; ; polls++)); do  # settle: 5 reads, 0.5 s apart (2 s)
      dump=$(sh_ dumpsys window); name=$(focus_name <<<"$dump")
      [[ $name == dev.santi.bed* ]] && return 0
      ((polls >= 4)) && break
      sleep 0.5
    done
    printf '%s\n' "$dump" > "$out/focus-guard-$((backs + 1)).txt"
    if ((backs == 3)); then printf '%s\n' "${name:-null}"; return 1; fi
    echo "  focus guard: try=$((backs + 1)) focus=${name:-null}, sending BACK" >&2
    sh_ input keyevent KEYCODE_BACK >/dev/null
    backs=$((backs + 1)); sleep 0.7
  done
}
