#!/usr/bin/env bash
# Spec 022: the signing key and its passwords live outside the repo (DETAILS.md "Signing").
# Fails if a keystore is tracked or a Gradle file sets a signing password to a literal string (Kotlin DSL, Groovy,
# or a tracked gradle.properties with bedSigning*/android.injected.signing.* passwords).
set -uo pipefail
cd "$(dirname "$0")/../.."
ERR=0
KS=$(git ls-files -- '*.keystore' '*.jks' '*.p12' '*.pfx' '*.bks')
[[ -n $KS ]] && { echo "tracked keystore (move it out of the repo, DETAILS.md \"Signing\"):"; echo "$KS"; ERR=1; }
LIT=$(git ls-files -- '*.gradle' '*.gradle.kts' '*gradle.properties' | xargs -r grep -nE "(store|key)Password[[:space:]]*(=|\\(|[[:space:]])[[:space:]]*[\"']|^[[:space:]]*(bedSigning[A-Za-z]*|android\\.injected\\.signing\\.[a-z.]*)[Pp]assword[[:space:]]*=")
[[ -n $LIT ]] && { echo "literal signing password in a tracked Gradle file (read it from ~/.gradle/gradle.properties):"; echo "$LIT"; ERR=1; }
exit $ERR
