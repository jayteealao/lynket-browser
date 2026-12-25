#!/usr/bin/env bash
# Makes the two extra AVDs of the device findings checks from system images that are already
# installed (nothing is downloaded): lynket_api30 (Android 11) and lynket_api34 (Android 14).
# An AVD that exists is left as it is.
#
# Usage: maestro/device-findings/create-avds.sh   (run from android-app/)
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
app_root="$(cd "$here/../.." && pwd)"
sdk="$(sed -n 's/^sdk.dir=//p' "$app_root/local.properties" | sed 's/\\:/:/; s/\\\\/\//g')"
[ -n "$sdk" ] || sdk="${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}"
emulator="$sdk/emulator/emulator"
avdmanager="$sdk/cmdline-tools/latest/bin/avdmanager"
[ -x "$avdmanager" ] || avdmanager="$avdmanager.bat"

existing="$("$emulator" -list-avds | tr -d '\r')"
for spec in "lynket_api30 system-images;android-30;google_apis;x86_64" \
            "lynket_api34 system-images;android-34;google_apis;x86_64"; do
  name="${spec%% *}"
  image="${spec#* }"
  if printf '%s\n' "$existing" | rg -qx "$name"; then
    echo "$name exists"
    continue
  fi
  echo no | "$avdmanager" create avd -n "$name" -k "$image" -d pixel_6
  echo "$name created from $image"
done
