#!/usr/bin/env bash
# Self-test of the controls of spec 018, on throwaway copies of this project (nothing here is touched):
#   AC-87: checks/fast and the control of the bed · AC-86: checks/review and existing tests · AC-88: mutation never silent
# The copies run the real checks/fast without its slow steps (compiling, device scripts): see lighten().
# CONTROLS_FULL=1 keeps them (about 20 s more per case).
set -uo pipefail
SRC="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck disable=SC2046
unset $(git rev-parse --local-env-vars) REVIEW REVIEW_RETRY SPEC CHECK_BASE
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
export GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL="$T/gitconfig"
git config --global user.email t@t; git config --global user.name t; git config --global init.defaultBranch main
N=0 FAIL=0
R="$T/repo"; MOTOR=core/src/main/kotlin/bed/core/BedController.kt; LIST=proof/target.md

lighten() { # steps that have nothing to do with the rule; checks/merge runs checks/fast instead of checks/full
  printf '#!/bin/sh\nexec checks/fast\n' > checks/full
  [[ ${CONTROLS_FULL:-0} == 1 ]] && return
  for f in checks/lib/core-tests.sh device/test/publish-version.sh; do printf '#!/bin/sh\nexit 0\n' > "$f"; done
}
ci() { git add -A && git add -f proof/target.md 2>/dev/null; git commit -qm "$1"; }
(cd "$SRC" && git ls-files -co --exclude-standard | while read -r f; do [[ -f $f ]] && echo "$f"; done | tar cf "$T/src.tar" -T -)
mkdir "$R" && tar xf "$T/src.tar" -C "$R" && cd "$R" && git init -q && lighten && ci base
BASE=$(git rev-parse HEAD)

fresh() { # back to main = this project, then a new iteration branch (default 900)
  git checkout -qf main && git reset -q --hard "$BASE" && git clean -fdq
  git for-each-ref --format='%(refname:short)' refs/heads/iter | xargs -r git branch -qD
  git checkout -qb "iter/${1:-900}-x"
}
spec() { # number, lane (Fast|Physical), hazard text, signature, status
  cat > "specs/$1-x.md" <<MD
# Spec $1: self-test
> Owner: x · Status: ${5:-approved} · Date: 2026-12-07
## 3. Risk lane
- [x] **$2 lane**
## 5a. Hazards
| ID | Hazard | Mitigation | Test |
|----|--------|------------|------|
| H-1 | ${3:-the motor keeps going} | STOP | PararWinsTest |

Signed by the owner: ${4:-pending}
MD
}
code() { python3 -I checks/lib/control-lane.py --table; }
sign() { sed -i "s/^Signed by the owner:.*/Signed by the owner: TEST, 2026-12-07 · table $(code)/" "specs/$1-x.md"; }
motor() { echo "// changed $RANDOM" >> "$MOTOR"; }
check() { checks/fast > "$T/out" 2>&1; RC=$?; }
result() { N=$((N + 1)); if [[ $2 == ok ]]; then echo "ok   $1"; else echo "FAIL $1"; FAIL=1; sed 's/^/     | /' "$T/out"; fi; }
# red must come from the rule and say why; nothing else of checks/fast may be red
red() { check; local r=bad
  ((RC != 0)) && grep -qF -- "$2" "$T/out" && grep -q '✗ control of the bed' "$T/out" && r=ok; result "AC-87 red: $1" $r; }
green() { check; local r=bad; ((RC == 0)) && r=ok; result "AC-87 green: $1" $r; }

# B-1 (review): an edit that breaks or changes nothing leaves its case testing nothing, so it fails the run
sed() { # only -i edits: the last argument is the file
  [[ $1 == -i ]] || { command sed "$@"; return; }
  local f=${*: -1} was; was=$(cksum < "$f")
  if command sed "$@" && [[ $(cksum < "$f") != "$was" ]]; then return; fi
  echo "FAIL B-1: the edit changed nothing: sed $*"; N=$((N + 1)) FAIL=1
}

# --- the five cases of the order -------------------------------------------------------------------------------------
fresh; spec 900 Fast; motor; ci x;                          red   "motor change, fast spec" "in the fast lane"
fresh; spec 900 Physical; sign 900; motor; ci x;            green "motor change, physical spec, signed"
fresh; spec 900 Physical; motor; ci x;                      red   "motor change, physical spec, not signed" "has not signed"
fresh; spec 900 Fast; echo text >> docs/DESIGN.md
sed -i 's|</resources>|    <!-- text -->\n</resources>|' app/src/main/res/values/strings.xml; ci x
                                                            green "text only"
fresh; spec 900 Fast; sed -i '/^- `app\/src\/sim\/`/d' $LIST; ci x; red "a path taken off the list" "$LIST"

# --- ways around it ---------------------------------------------------------------------------------------------------
fresh; spec 900 Fast; echo '// t' >> core/src/test/kotlin/bed/core/PararWinsTest.kt
echo '// t' >> app/src/androidTestSim/java/dev/santi/bed/sim/HoldTest.kt; ci x; green "tests only"
fresh; spec 900 Fast; ci x; motor;                          red   "motor change not committed" "in the fast lane"
fresh; spec 900 Fast; mkdir -p app/src/debug/java; echo 'class X' > app/src/debug/java/X.kt; red "new file, not even added to git" "app/src/debug/java/X.kt"
fresh; spec 900 Fast; git mv $MOTOR docs/BedController.kt; ci x; red "motor file moved out" "$MOTOR"
fresh; spec 900 Fast; echo '// x' >> core/src/main/kotlin/bed/core/FakeBed.kt; ci x; red "simulated bed" "FakeBed.kt"
fresh; spec 900 Fast; echo '// x' >> app/src/sim/java/dev/santi/bed/ble/Links.kt; ci x; red "simulated app" "app/src/sim/"
for f in build.gradle.kts settings.gradle.kts core/build.gradle.kts app/build.gradle.kts; do
  fresh; spec 900 Fast; echo '// x' >> $f; ci x;            red   "build file $f" "  $f"; done
fresh; spec 900 Fast; echo '# x' >> gradle/libs.versions.toml; ci x; red "library versions" "  gradle/libs.versions.toml"
fresh; spec 900 Fast; sed -i '/^- `core/d;/^- `app/d' $LIST; motor; ci x; red "path taken off the list and its code changed" "$MOTOR"
fresh; spec 900 Fast; sed -i '/^## Control paths/,$d' $LIST; motor; ci x; red "the whole list deleted" "no '## Control paths' list"
fresh; spec 900 Physical "" "" draft; sign 900; motor; ci x; red  "physical spec still a draft" "is not approved"
fresh; spec 900 Physical "" "" draft; sed -i 's/^## 3/It says "Status: approved" here.\n> Owner: x · Status: approved\n&/' specs/900-x.md; sign 900; motor; ci x
                                                            red   "a draft that quotes 'Status: approved' further down" "is not approved"
fresh; motor; ci x;                                         red   "no spec" "needs exactly one spec"
fresh; spec 901 Physical; spec 900 Fast; sed -i "s/^Signed.*/Signed by the owner: TEST · table 0/" specs/901-x.md; motor; ci x
export SPEC=specs/901-x.md;                                 red   "SPEC= points at another, physical spec" "900-x.md is in the fast lane"; unset SPEC
fresh; spec 900 Physical; sign 900; sed -i 's/^- \[x\].*/&\n- [x] **Spike lane**/' specs/900-x.md; motor; ci x; red "also ticked as a spike" "in the spike lane"
fresh; spec 900 Fast; git checkout -q main; motor; ci x;    red   "committed straight on main" "not iter/NNN"
git checkout -qb spike/x; motor;                            red   "a branch that is not iter/NNN" "not iter/NNN"

# --- the signature belongs to a hazard table --------------------------------------------------------------------------
fresh; spec 900 Physical; sign 900; motor; ci x; sed -i 's/keeps going/runs wild/' specs/900-x.md; ci x
                                                            red   "hazard table changed after the signature" "signs it again"
sign 900; ci x;                                             green "signed again"
git checkout -qb iter/901-x; spec 901 Physical "the motor runs wild" "$(sed -n 's/^Signed by the owner: //p' specs/900-x.md)"; motor; ci x
                                                            green "next spec, same table: the same signature is enough"
sed -i 's/^## Hazards.*/&\n- H-9: new/' $LIST; ci x;        red   "the project's hazards changed: the old signature is not enough" "signs it again"

# --- only the current spec's work -------------------------------------------------------------------------------------
fresh; spec 900 Physical; sign 900; motor; ci x; git checkout -qb iter/901-x; spec 901 Fast; echo t >> docs/DESIGN.md; ci x
                                                            green "fast spec on top of a physical one, not merged yet"
motor; ci x;                                                red   "... until it changes the motor itself" "901-x.md is in the fast lane"
fresh; spec 900 Physical; sign 900; motor; ci x; git checkout -q main; git merge -q --no-ff iter/900-x -m "merge iter/900-x"
                                                            green "main, right after that merge"
git checkout -qb iter/901-x; spec 901 Fast; ci x;           green "fast spec after that merge"
fresh 901; spec 901 Fast; motor; ci x; git branch iter/900-x; red "an earlier iteration moved onto this work hides nothing" "in the fast lane"

# --- checks/merge and a stacked iteration (the copy has no GitHub: a merge done ends in exit 3) ---------------------------
merge() { M0=$(git rev-parse main); checks/merge > "$T/out" 2>&1; RC=$?; }
refused() { merge; local r=bad; ((RC == 1)) && grep -qF -- "$2" "$T/out" && [[ $(git rev-parse main) == "$M0" ]] && r=ok; result "AC-87 merge refused: $1" $r; }
merged() { merge; local r=bad; ((RC == 3)) && [[ $(git rev-parse main) != "$M0" ]] && r=ok; result "AC-87 merge done: $1" $r; }
stack() { fresh; spec 900 Fast; "$@"; ci x; git checkout -qb iter/901-x; spec 901 Fast; ci x; }
stack motor;                                                refused "901 carries the red 900, not in main" "merge iter/900-x first"
stack true;                                                 refused "also when 900 is green" "merge iter/900-x first"
stack motor; git branch -qD iter/900-x;                     refused "also when the branch 900 was deleted" "merge iter/900 first"
stack true; git checkout -q iter/900-x;                     merged  "900 itself, with 901 waiting on top"
git checkout -q iter/901-x;                                 merged  "901, once 900 is in main"
stack motor; git update-ref refs/heads/iter/800-bad HEAD; echo 1111111111111111111111111111111111111111 > .git/refs/heads/iter/800-bad
                                                            refused "git cannot read an earlier iteration" "cannot tell"
rm -f .git/refs/heads/iter/800-bad

# --- bootstrap: the iteration that creates the list, and never again ----------------------------------------------------
before() { # main as it was before spec 018
  fresh; git checkout -q main; sed -i '/^## Control paths/,$d' $LIST; git rm -qf specs/018-*.md; ci "before 018"
  git checkout -qb "iter/$1-x"; git checkout -q "$BASE" -- $LIST; spec "$1" Fast; ci x; }
before 018;                                                 green "bootstrap: 018 adds the list"
sed -i 's/^- H-2:/- H-2 (accepted):/' $LIST; ci x;          red   "bootstrap: 018 also edits a hazard" "in the fast lane"
before 018; motor; ci x;                                    red   "bootstrap: 018 also changes the motor" "$MOTOR"
before 899;                                                 red   "bootstrap: another iteration adds the list" "in the fast lane"
before 018; B=$(git rev-parse HEAD); git checkout -q main; git checkout -q "$BASE" -- $LIST; ci "list in main"
git checkout -qf "iter/018-x"; git reset -q --hard "$B";    red   "bootstrap: not once main has the list" "in the fast lane"

# --- AC-86: checks/review --gate on this project's own files (no reviewer is called) ------------------------------------
gate() { checks/review --gate > "$T/out" 2>&1; RC=$?; }
needs() { gate; local r=bad; ((RC == 1)) && grep -qF "existing tests changed" "$T/out" && grep -qF -- "$2" "$T/out" && r=ok; result "AC-86 review required: $1" $r; }
free() { gate; local r=bad; ((RC == 0)) && grep -q "not needed" "$T/out" && r=ok; result "AC-86 review not required: $1" $r; }
CORE=core/src/test/kotlin/bed/core/PararWinsTest.kt; PHONE=app/src/androidTestSim/java/dev/santi/bed/sim/HoldTest.kt
fresh; spec 900 Fast; sed -i '0,/assert/{/assert/d}' $CORE; ci x;   needs "a core test weakened" "$CORE (test modified)"
fresh; spec 900 Fast; git rm -q $PHONE; ci x;                       needs "a phone test deleted" "$PHONE (test deleted)"
fresh; spec 900 Fast; echo '// x' >> app/src/testSim/kotlin/dev/santi/bed/PararWinsAppTest.kt; ci x; needs "an app test changed" "PararWinsAppTest.kt"
fresh; spec 900 Fast; echo '// x' >> core/src/main/kotlin/bed/core/FakeBed.kt; ci x; needs "the simulated bed changed" "FakeBed.kt (simulator modified)"
fresh; spec 900 Fast; echo '// x' >> app/src/sim/java/dev/santi/bed/ble/Links.kt; ci x; needs "the simulated app changed" "Links.kt (simulator modified)"
fresh; spec 900 Fast; : > .simulators; ci x;                        needs "the simulator list emptied" ".simulators"
fresh; spec 900 Fast; echo 'tasks.withType<Test> { enabled = false }' >> core/build.gradle.kts; ci x; needs "tests switched off in Gradle" "core/build.gradle.kts"
fresh; spec 900 Fast; cp $CORE core/src/test/kotlin/bed/core/NewTest.kt; echo d >> docs/DESIGN.md; ci x; free "a new test and docs"
fresh; spec 900 Physical; motor; ci x; gate; r=bad; ((RC == 1)) && grep -q "physical lane" "$T/out" && r=ok; result "AC-86 review required: physical lane, always" $r

# --- AC-88 ---------------------------------------------------------------------------------------------------------------
fresh; spec 900 Fast; ci x
PREVIEW_PORT=1 PROOF_SKIP_CHECKS=1 checks/proof > "$T/out" 2>/dev/null
r=bad; grep '^\*\*No probé' "$T/out" | grep -F 'mutation score: NO DISPONIBLE (information only: checks/mutation)' >/dev/null && r=ok
result "AC-88 checks/proof lists mutation under No probé" $r
grep -n 'mutation' checks/standard > "$T/out"
r=bad; grep -qF 'echo "mutation score: NO DISPONIBLE (information only: checks/mutation)"' checks/standard && r=ok
result "AC-88 checks/standard says mutation is not available" $r

echo "controls: $N checks, $( ((FAIL)) && echo FAILED || echo all ok)"
exit $FAIL
