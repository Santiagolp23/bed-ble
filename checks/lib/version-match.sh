#!/usr/bin/env bash
# Spec 016 AC-70: the download page's version must be the versionName inside every APK (a "-sim" suffix is ignored).
# Usage: checks/lib/version-match.sh <page.html> <apk>...   Env: AAPT2. Exit 0 match, 1 otherwise.
# Why: versionName is the commit count when Gradle ran; a commit made after the build moved the page's number only
# (0.1.69 vs 0.1.70, 0.1.78 vs 0.1.79).
set -uo pipefail
PAGE=$1; shift
AAPT2=${AAPT2:-$(ls "${ANDROID_HOME:-$HOME/.local/opt/android-sdk}"/build-tools/*/aapt2 2>/dev/null | tail -1)}
[[ -x $AAPT2 ]] || { echo "version: no aapt2" >&2; exit 1; }
WANT=$(sed -n 's/.*Versión: \([^ ]*\) (.*/\1/p' "$PAGE")
[[ -n $WANT ]] || { echo "version: none on the page $PAGE" >&2; exit 1; }
(($#)) || { echo "version: no APK given" >&2; exit 1; }
BAD=0
for apk in "$@"; do
  # " versionName=": with the space, or platformBuildVersionName on the same line would match too.
  v=$("$AAPT2" dump badging "$apk" 2>/dev/null | sed -n "s/^package:.* versionName='\([^']*\)'.*/\1/p")
  [[ ${v%-sim} == "$WANT" ]] || { echo "version: the page says $WANT but $apk is '${v:-unreadable}'" >&2; BAD=1; }
done
((BAD)) && echo "Rebuild after the last commit (checks/standard), then publish." >&2
exit $BAD
