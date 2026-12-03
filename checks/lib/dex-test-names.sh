#!/usr/bin/env bash
# On-device test names become dex method names: D8 rejected commas (CutGestureTest) and an apostrophe
# (StopLatencyTest) only in the standard tier. Allow only letters, digits, spaces, '-' and '_' in backtick names.
set -uo pipefail
cd "$(dirname "$0")/../.."
BAD=$(grep -rnoE 'fun `[^`]*`' app/src/androidTestSim | grep -E 'fun `[^`]*[^A-Za-z0-9 _`-][^`]*`')
[[ -z $BAD ]] && { echo "device test names are dex-safe"; exit 0; }
echo "device test names with characters dex rejects (use letters, digits, spaces, - and _):"; echo "$BAD"; exit 1
