#!/usr/bin/env bash
# Spec 022 hazards H-10, H-11: the signing change moves nothing else, and a missing key never builds a differently
# signed APK. ~30 s (one Gradle run with a bogus key path); in checks/standard.
set -uo pipefail
cd "$(dirname "$0")/.."
FAIL=0; ok() { if eval "$2"; then echo "ok   $1"; else echo "FAIL $1"; FAIL=1; fi; }
# H-10 is about the iteration that changed the signing (022) only: on main and on later iterations, which may
# change sources, it does not apply (it ran on every branch once 022 was merged and failed spec 019).
if [[ $(git branch --show-current) == iter/022-* ]]; then
  BASE=$(git merge-base HEAD main)
  # H-10: this iteration changes no app or core source and, in app/build.gradle.kts, only signing lines
  CHANGED=$(git diff --name-only "$BASE" -- core/src app/src)
  ok "H-10 no change in core/src or app/src" '[[ -z $CHANGED ]]'
  # Both versions with the signing parts cut out (signingConfigs block, the signing helper, comments) must be equal.
  strip() { python3 -I -c '
import re, sys
t = sys.stdin.read()
t = re.sub(r"^// Signing values.*?(?=^android \{)", "", t, flags=re.S | re.M)
t = re.sub(r"^    signingConfigs \{.*?^    \}\n", "", t, flags=re.S | re.M)
t = re.sub(r"signingConfigs\.getByName\(\"\w+\"\)", "SIGNING", t)
print("\n".join(l for l in t.splitlines() if l.strip() and not l.strip().startswith("//")))'; }
  OTHER=$(diff <(git show "$BASE:app/build.gradle.kts" | strip) <(strip < app/build.gradle.kts))
  ok "H-10 app/build.gradle.kts: only signing parts changed" '[[ -z $OTHER ]] || { echo "$OTHER"; false; }'
else
  echo "skip H-10 (only on iter/022-*; now on $(git branch --show-current || echo detached))"
fi
# H-11: no key -> packaging fails with our message (never AGP's debug key, never a silent other key)
OUT=$(checks/lib/gradle.sh -q :app:packageRealDebug --rerun-tasks -PbedSigningStoreFile=/nonexistent/bed.keystore 2>&1); rc=$?
ok "H-11 no signing key: APK build fails with 'bed signing key missing'" '((rc != 0)) && grep "bed signing key missing" <<<"$OUT" >/dev/null'
exit $FAIL
