# Spec 015 AC-68: the shell twin of the on-device FocusGuard (app/src/sharedTest/.../FocusGuard.kt). Sourced by
# a06-sim-test.sh; needs `sh_` (adb shell, CR stripped). A system window (SearcleTip after Home, hub 0.1.73) must
# not turn the whole suite red without one touch reaching the app.
#   focus_guard <out-dir>: waits up to 2 s for our app to take focus by itself (A-39: a BACK on the app would close
#   it), else saves the dumpsys as <out-dir>/focus-guard-<n>.txt and sends BACK (700 ms pause), at most 3 times.
#   Returns 0 when the app has focus; else prints the window that kept it and returns 1.

# The focused window's name from one `dumpsys window` (mCurrentFocus=Window{<hash> u0 <name>}); empty for null.
focus_name() {
  sed -n 's/^[[:space:]]*mCurrentFocus=//p' | head -1 | tr -d '\r' |
    sed -E 's/^Window\{[0-9a-f]+ u[0-9]+ (.*)\}[[:space:]]*$/\1/; s/^null$//'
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
