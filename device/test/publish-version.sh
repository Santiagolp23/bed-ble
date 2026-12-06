#!/usr/bin/env bash
# Spec 016 AC-70: the download page's version must be the one inside each published APK. Runs checks/publish and
# checks/lib/version-match.sh in temp dirs with a fake aapt2; never writes to /mnt/shared or starts the page.
# The fake APKs are text files holding the first line of `aapt2 dump badging`, in the layout of the real ones.
set -uo pipefail
cd "$(dirname "$0")/../.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
FAILED=0
ok() { echo "  ok   $1"; }
bad() { echo "  FAIL $1"; FAILED=1; [[ -s $T/out ]] && tail -5 "$T/out"; }
V="0.1.$(git rev-list --count HEAD)"
WRONG=0.1.1

cat > "$T/aapt2" <<'A'
#!/usr/bin/env bash
# Fake aapt2: `aapt2 dump badging <apk>`. FAKE_BAD_DIR: any APK under that dir reads as version 0.1.1.
[[ $1 == dump && $2 == badging && -f $3 ]] || { echo "fake aapt2: bad call: $*" >&2; exit 1; }
grep '^UNREADABLE' "$3" >/dev/null && { echo "error: failed opening zip" >&2; exit 1; }
if [[ -n ${FAKE_BAD_DIR:-} && $(realpath "$3") == "$FAKE_BAD_DIR"/* ]]; then sed "s/ versionName='[^']*'/ versionName='0.1.1'/" "$3"; else cat "$3"; fi
echo "sdkVersion:'31'"
A
chmod +x "$T/aapt2"
export AAPT2="$T/aapt2"
apk() {  # apk <file> <versionName | none | empty | unreadable>
  local v=" versionName='$2'"
  mkdir -p "$(dirname "$1")"
  case $2 in none) v="" ;; empty) v=" versionName=''" ;; unreadable) echo UNREADABLE > "$1"; return ;; esac
  echo "package: name='dev.santi.bed' versionCode='5'$v platformBuildVersionName='16' platformBuildVersionCode='36'" > "$1"
}

echo "AC-70 checks/lib/version-match.sh"
match() { bash checks/lib/version-match.sh "$@" > "$T/out" 2>&1; }
if [[ -f checks/lib/version-match.sh ]]; then
  echo "<p>Versión: 0.1.50 (versionCode 50, 2026-12-06)</p>" > "$T/page.html"
  echo "<p>nothing here</p>" > "$T/nopage.html"
  apk "$T/m/bed-debug.apk" 0.1.50; apk "$T/m/bed-sim.apk" 0.1.50-sim; apk "$T/m/bed-sim-test.apk" 0.1.50
  ALL=("$T/m/bed-debug.apk" "$T/m/bed-sim.apk" "$T/m/bed-sim-test.apk")
  if match "$T/page.html" "${ALL[@]}"; then ok "AC-70 all equal: exit 0"; else bad "AC-70 all equal: want exit 0"; fi
  if match "$T/nopage.html" "${ALL[@]}"; then bad "AC-70 page without a version: want exit 1"; else ok "AC-70 page without a version: exit 1"; fi
  for v in 0.1.49 0.1.5 0.1.500 0x1.50 none empty unreadable; do
    apk "$T/m/bed-debug.apk" "$v"; match "$T/page.html" "${ALL[@]}"; is=$?
    if [[ $is == 1 ]]; then ok "AC-70 versionName $v: exit 1"; else bad "AC-70 versionName $v: exit $is, want 1"; fi
  done
  apk "$T/m/bed-debug.apk" 0.1.49; match "$T/page.html" "${ALL[@]}"
  if grep -qF 0.1.50 "$T/out" && grep -qF 0.1.49 "$T/out"; then ok "AC-70 prints both numbers"; else bad "AC-70 does not print both numbers"; fi
else bad "AC-70 checks/lib/version-match.sh does not exist"; fi

echo "AC-70 checks/publish"
# Safety first: a publish that ignores these variables would really publish. Never run it then.
CODE=$(grep -vE '^[[:space:]]*#' checks/publish)
for var in APK_ROOT EXCHANGE_DIR SITE_DIR PUBLISH_PREVIEW; do
  if [[ $CODE != *"$var"* ]]; then bad "AC-70 checks/publish does not read $var; not run (it would really publish)"; exit 1; fi
done
REST=${CODE//'${EXCHANGE_DIR:-/mnt/shared/bed}'/}
if [[ $REST == */mnt/shared* ]]; then bad "AC-70 checks/publish still names /mnt/shared outside EXCHANGE_DIR's default; not run"; exit 1; fi

REAL=real/debug/app-real-debug.apk SIM=sim/debug/app-sim-debug.apk TEST=androidTest/sim/debug/app-sim-debug-androidTest.apk
tree() { (cd "$T/w" && find exchange site -type f -exec sha256sum {} + | sort -k2); }
setup() {  # fresh dirs, three right APKs, an older version already published
  rm -rf "$T/w"; mkdir -p "$T/w/exchange" "$T/w/site"
  apk "$T/w/apk/$REAL" "$V"; apk "$T/w/apk/$SIM" "$V-sim"; apk "$T/w/apk/$TEST" "$V"
  echo old | tee "$T/w/exchange/bed-debug.apk" "$T/w/site/bed-debug.apk" > "$T/w/site/index.html"
  BEFORE=$(tree)
}
publish() { APK_ROOT="$T/w/apk" EXCHANGE_DIR="$T/w/exchange" SITE_DIR="$T/w/site" PUBLISH_PREVIEW=off bash checks/publish > "$T/out" 2>&1; }

setup
if publish; then ok "AC-70 all equal: published"; else bad "AC-70 all equal: want exit 0"; fi
if grep -qF "Versión: $V (" "$T/w/site/index.html"; then ok "AC-70 the page says $V"; else bad "AC-70 the page does not say $V"; fi
for pair in "$REAL exchange/bed-debug.apk" "$REAL site/bed-debug.apk" "$SIM exchange/bed-sim.apk" "$SIM site/bed-sim.apk" "$TEST exchange/bed-sim-test.apk"; do
  read -r from to <<<"$pair"
  if cmp -s "$T/w/apk/$from" "$T/w/$to"; then ok "AC-70 $to copied"; else bad "AC-70 $to not copied"; fi
done

refused() {  # refused <what>: non-zero, nothing copied
  if publish; then bad "AC-70 $1: published"; else ok "AC-70 $1: exit non-zero"; fi
  if [[ $(tree) == "$BEFORE" ]]; then ok "AC-70 $1: nothing copied"; else bad "AC-70 $1: files changed"; fi
}
for f in "$REAL" "$SIM" "$TEST"; do
  n=$(basename "$f"); suffix=""; [[ $f == "$SIM" ]] && suffix=-sim
  setup; apk "$T/w/apk/$f" "$WRONG$suffix"; refused "$n wrong version"
  if grep -qF "$WRONG" "$T/out" && grep -qF "$V" "$T/out"; then ok "AC-70 $n: prints both numbers"; else bad "AC-70 $n: does not print both numbers"; fi
  for v in none empty unreadable; do setup; apk "$T/w/apk/$f" "$v"; refused "$n versionName $v"; done
done

# After copying it checks the copies again: here the sources are right and the copies read wrong.
for d in exchange site; do
  setup
  if FAKE_BAD_DIR=$(realpath "$T/w/$d") publish; then bad "AC-70 wrong copy in $d: want non-zero"; else ok "AC-70 wrong copy in $d: exit non-zero"; fi
done
exit $FAILED
