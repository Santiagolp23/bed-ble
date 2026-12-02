#!/usr/bin/env bash
# Installs the Gradle wrapper (Gradle from GitHub) and the Android SDK (cmdline-tools, platform 36,
# build-tools 36) into ~/.local/opt. Free; needs dl.google.com, and the build itself needs
# dl.google.com (Google Maven), repo.maven.apache.org and plugins.gradle.org in the egress allowlist.
set -euo pipefail
cd "$(dirname "$0")/../.."
OPT="$HOME/.local/opt"; SDK="${ANDROID_HOME:-$OPT/android-sdk}"  # CI runners ship one
"$(dirname "$0")/ensure-jvm.sh" >/dev/null
export JAVA_HOME="$OPT/jdk" PATH="$OPT/jdk/bin:$PATH"
GRADLE_VER=8.14.3
GRADLE_URL="https://github.com/gradle/gradle-distributions/releases/download/v$GRADLE_VER/gradle-$GRADLE_VER-bin.zip"
if [[ ! -x gradlew ]]; then
  [[ -x $OPT/gradle-$GRADLE_VER/bin/gradle ]] || { curl -sSL "$GRADLE_URL" -o "$OPT/dl/gradle.zip"; unzip -qo "$OPT/dl/gradle.zip" -d "$OPT"; }
  T=$(mktemp -d); (cd "$T" && touch settings.gradle.kts && "$OPT/gradle-$GRADLE_VER/bin/gradle" -q wrapper --gradle-version $GRADLE_VER --gradle-distribution-url "$GRADLE_URL" --no-validate-url)
  mkdir -p gradle; cp -r "$T/gradle/wrapper" gradle/; cp "$T/gradlew" "$T/gradlew.bat" .
  rm -rf "$T"
fi
CMDLINE_URL=https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip
if [[ ! -x $SDK/cmdline-tools/latest/bin/sdkmanager ]]; then
  if ! curl -sSfL "$CMDLINE_URL" -o "$OPT/dl/cmdline.zip"; then
    echo "BLOCKED: cannot download the Android SDK (dl.google.com is not in /etc/egress/allow.txt)." >&2
    echo "Needed in the allowlist: dl.google.com, maven.google.com, repo.maven.apache.org, repo1.maven.org, plugins.gradle.org" >&2
    exit 3
  fi
  rm -rf "$SDK/cmdline-tools"; mkdir -p "$SDK/cmdline-tools"; unzip -qo "$OPT/dl/cmdline.zip" -d "$SDK/cmdline-tools"
  mv "$SDK/cmdline-tools/cmdline-tools" "$SDK/cmdline-tools/latest"
fi
if [[ ! -d $SDK/platforms/android-36 || ! -d $SDK/build-tools/36.0.0 ]]; then
  PROXY=()  # sdkmanager (a JVM) ignores https_proxy
  [[ ${https_proxy:-} =~ ^https?://([^:/]+):([0-9]+) ]] && PROXY=(--proxy=http "--proxy_host=${BASH_REMATCH[1]}" "--proxy_port=${BASH_REMATCH[2]}")
  SDKM=("$SDK/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$SDK" "${PROXY[@]}")
  (set +o pipefail; yes | "${SDKM[@]}" --licenses >/dev/null)
  "${SDKM[@]}" "platforms;android-36" "build-tools;36.0.0" | grep -vE '^\[|^Loading' || true
  [[ -d $SDK/platforms/android-36 && -d $SDK/build-tools/36.0.0 ]] || { echo "sdkmanager failed" >&2; exit 1; }
fi
echo "sdk.dir=$SDK" > local.properties
echo "$SDK"
