#!/usr/bin/env bash
# Runs ./gradlew <tasks> with the local JDK and Android SDK (installing them if needed).
set -uo pipefail
cd "$(dirname "$0")/../.."
"$(dirname "$0")/ensure-android.sh" >/dev/null || exit $?
export JAVA_HOME="$HOME/.local/opt/jdk" ANDROID_HOME="${ANDROID_HOME:-$HOME/.local/opt/android-sdk}"
# The JVM ignores https_proxy; pass the sandbox's egress proxy explicitly.
if [[ ${https_proxy:-} =~ ^https?://([^:/]+):([0-9]+) ]]; then
  export GRADLE_OPTS="-Dhttps.proxyHost=${BASH_REMATCH[1]} -Dhttps.proxyPort=${BASH_REMATCH[2]} -Dhttp.proxyHost=${BASH_REMATCH[1]} -Dhttp.proxyPort=${BASH_REMATCH[2]} -Dhttp.nonProxyHosts=localhost|127.0.0.1"
fi
./gradlew --console=plain -q "$@"
