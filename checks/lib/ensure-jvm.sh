#!/usr/bin/env bash
# Installs JDK 21 (Temurin), kotlinc and JUnit 4 into ~/.local/opt from GitHub releases
# (the sandbox egress allows github.com; Maven Central does not). Checksums verified. Idempotent.
set -euo pipefail
OPT="$HOME/.local/opt"; mkdir -p "$OPT/dl"; cd "$OPT"
JDK_URL=https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jdk_x64_linux_hotspot_21.0.13.1_2.tar.gz
KT_URL=https://github.com/JetBrains/kotlin/releases/download/v2.4.21/kotlin-compiler-2.4.21.zip
JUNIT_URL=https://github.com/junit-team/junit4/releases/download/r4.12/junit-4.12.jar
JUNIT_SHA=59721f0805e223d84b90677887d9ff567dc534d7c502ca903c0c2b17f05c116a
if [[ ! -x jdk/bin/java ]]; then
  curl -sSL "$JDK_URL" -o dl/jdk.tgz; echo "$(curl -sSL "$JDK_URL.sha256.txt" | cut -c1-64)  dl/jdk.tgz" | sha256sum -c --quiet
  rm -rf jdk && mkdir jdk && tar xzf dl/jdk.tgz -C jdk --strip-components=1
fi
if [[ ! -x kotlinc/bin/kotlinc ]]; then
  curl -sSL "$KT_URL" -o dl/kt.zip; echo "$(curl -sSL "$KT_URL.sha256" | cut -c1-64)  dl/kt.zip" | sha256sum -c --quiet
  rm -rf kotlinc && unzip -q dl/kt.zip
fi
if [[ ! -f junit-4.12.jar ]]; then
  curl -sSL "$JUNIT_URL" -o junit-4.12.jar; echo "$JUNIT_SHA  junit-4.12.jar" | sha256sum -c --quiet
fi
echo "$OPT/jdk"
