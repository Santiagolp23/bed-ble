#!/usr/bin/env bash
# The simulator's link faults (spec 019 AC-96, app/src/sim SimFaults) must not exist in the real APK. The sim APK must have
# them: that proves this search can find them.
set -uo pipefail
cd "$(dirname "$0")/../.."
ROOT=${APK_ROOT:-app/build/outputs/apk}
has() { unzip -p "$1" 'classes*.dex' | grep -acE 'dev\.santi\.bed\.sim\.FAULT|SimFaults|busyFor|stallNextWrite'; }
for f in real sim; do [[ -f $ROOT/$f/debug/app-$f-debug.apk ]] || { echo "missing the $f APK"; exit 1; }; done
SIM=$(has "$ROOT/sim/debug/app-sim-debug.apk"); REAL=$(has "$ROOT/real/debug/app-real-debug.apk")
[[ $SIM =~ ^[1-9] ]] || { echo "the sim APK has no link faults: this check is blind"; exit 1; }
[[ $REAL == 0 ]] || { echo "the REAL APK contains the simulator's link faults"; exit 1; }
