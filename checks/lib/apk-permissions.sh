#!/usr/bin/env bash
# The built APK must request only Bluetooth scan/connect (plus the signature-only receiver
# permission androidx adds). Catches a library silently adding INTERNET, location, etc.
set -uo pipefail
cd "$(dirname "$0")/../.."
APK=app/build/outputs/apk/debug/app-debug.apk
AAPT2=$(ls "${ANDROID_HOME:-$HOME/.local/opt/android-sdk}"/build-tools/*/aapt2 2>/dev/null | tail -1)
[[ -f $APK && -x $AAPT2 ]] || { echo "missing APK or aapt2"; exit 1; }
ALLOWED='^(android\.permission\.BLUETOOTH_SCAN|android\.permission\.BLUETOOTH_CONNECT|dev\.santi\.bed\.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION)$'
PERMS=$("$AAPT2" dump permissions "$APK" | sed -n "s/^uses-permission: name='\([^']*\)'.*/\1/p")
echo "$PERMS" | sed 's/^/  /'
BAD=$(echo "$PERMS" | grep -vE "$ALLOWED")
[[ -z $BAD ]] || { echo "unexpected permissions: $BAD"; exit 1; }
"$AAPT2" dump permissions "$APK" | grep -q "BLUETOOTH_SCAN.*neverForLocation\|usesPermissionFlags" || \
  "$AAPT2" dump xmltree "$APK" --file AndroidManifest.xml | grep -q 'usesPermissionFlags' || { echo "BLUETOOTH_SCAN lost neverForLocation"; exit 1; }
