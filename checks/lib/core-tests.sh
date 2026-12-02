#!/usr/bin/env bash
# Runs the core/ JVM unit tests without Gradle or network (fast tier, <30s):
# kotlinc + JUnit 4 annotations + checks/lib/JUnitLite.kt runner, from ~/.local/opt (installed by checks/lib/ensure-jvm.sh).
set -euo pipefail
cd "$(dirname "$0")/../.."
"$(dirname "$0")/ensure-jvm.sh" >/dev/null
OPT="$HOME/.local/opt"
export JAVA_HOME="$OPT/jdk"; export PATH="$JAVA_HOME/bin:$OPT/kotlinc/bin:$PATH"
L="$OPT/kotlinc/lib"; CP="$L/kotlin-test.jar:$L/kotlin-test-junit.jar:$OPT/junit-4.12.jar"
OUT=.checks/core-classes; rm -rf "$OUT"; mkdir -p "$OUT"
kotlinc -nowarn -cp "$CP" -d "$OUT" core/src/main/kotlin core/src/test/kotlin checks/lib/JUnitLite.kt 2>&1 | grep -v '^warning' || true
[[ -n $(find "$OUT" -name '*.class' -print -quit) ]] || { echo "compile failed"; exit 1; }
mapfile -t CLASSES < <(cd "$OUT" && find . -name '*Test.class' | sed 's|^\./||; s|\.class$||; s|/|.|g' | sort)
((${#CLASSES[@]})) || { echo "no *Test classes"; exit 1; }
java -cp "$OUT:$CP:$L/kotlin-stdlib.jar" JUnitLiteKt "${CLASSES[@]}" > .checks/core-tests.log 2>&1 \
  && { tail -1 .checks/core-tests.log; exit 0; }
head -60 .checks/core-tests.log
exit 1
