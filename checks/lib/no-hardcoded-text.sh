#!/usr/bin/env bash
# UI text must come from strings.xml (so COPY.md covers it). Flags Text("..."), contentDescription = "...",
# label = "..." and Toast text literals in app Kotlin sources.
set -uo pipefail
cd "$(dirname "$0")/../.."
HITS=$(grep -rnE --include='*.kt' '(Text\(\s*"|contentDescription\s*=\s*"|label\s*=\s*"[^"]|makeText\([^,]*,\s*")' app/src/main 2>/dev/null)
[[ -z $HITS ]] && exit 0
echo "$HITS"; echo "Move these strings to app/src/main/res/values/strings.xml (and COPY.md)."; exit 1
