#!/usr/bin/env bash
# Hub v0.1.64: shell `input motionevent DOWN` + `input tap` + `input motionevent UP` all inject on device -1, so the
# tap's DOWN is a second ACTION_DOWN while pointer 0 is down; Android drops it before any window and the test blamed
# the app. Device tests must not mix shell `input motionevent` / `input tap` with a held finger: model extra fingers
# with SystemTouch (ACTION_POINTER_DOWN, one gesture) instead. `input swipe` alone is one coherent gesture: allowed.
set -uo pipefail
cd "$(dirname "$0")/../.."
BAD=$(grep -rnE '"input (motionevent|tap)\b' app/src/androidTestSim)
[[ -z $BAD ]] && { echo "device tests inject coherent touch streams"; exit 0; }
echo "device tests use shell 'input motionevent/tap' (impossible streams across injections; use SystemTouch):"
echo "$BAD"; exit 1
