#!/usr/bin/env bash
# Builds the debug APK of commit cd40602f (the code before the fixes of the device findings), with
# the debug source set of the current branch copied in, so the device hooks and the recogniser stub
# exist in both builds of the device checks.
#
# The build runs in a throwaway worktree; the main checkout is not touched. The worktree goes away
# also when the build fails.
#
# Usage: maestro/device-findings/build-before-apk.sh <out.apk>   (run from android-app/)
set -euo pipefail

BASE_COMMIT="${BASE_COMMIT:-cd40602f}"
out="${1:?usage: build-before-apk.sh <out.apk>}"
here="$(cd "$(dirname "$0")" && pwd)"
app_root="$(cd "$here/../.." && pwd)"
repo_root="$(git -C "$app_root" rev-parse --show-toplevel)"
# Short path: tools of the build fail on long Windows paths.
wt="${BEFORE_APK_WORKTREE:-C:/wdf-before}"

cleanup() { git -C "$repo_root" worktree remove --force "$wt" >/dev/null 2>&1 || true; }
trap cleanup EXIT

cleanup
git -C "$repo_root" worktree add --detach "$wt" "$BASE_COMMIT" >/dev/null
rm -rf "$wt/android-app/lynket/src/debug"
cp -R "$app_root/lynket/src/debug" "$wt/android-app/lynket/src/debug"
cp "$app_root/local.properties" "$wt/android-app/local.properties"
# A debug switch that the old code has no hook for is left out of the copied hooks.
hooks="$wt/android-app/lynket/src/main/java/arun/com/chromer/util/debug/DebugHooks.kt"
file_hooks="$wt/android-app/lynket/src/debug/java/arun/com/chromer/debug/FileDebugHooks.kt"
if [ -f "$hooks" ] && [ -f "$file_hooks" ] && ! grep -q "fun webProfilesOff" "$hooks"; then
  sed -i '/override fun webProfilesOff/,+1d' "$file_hooks"
fi

mkdir -p "$(dirname "$out")"
log="${out%.apk}-build.log"
if ! (cd "$wt/android-app" && ./gradlew.bat :lynket:assembleDebug) > "$log" 2>&1; then
  echo "the build of $BASE_COMMIT failed; see $log" >&2
  exit 1
fi
cp "$wt/android-app/lynket/build/outputs/apk/debug/lynket-debug.apk" "$out"
echo "before APK ($(git -C "$wt" rev-parse --short HEAD) with the debug source set of $(git -C "$repo_root" rev-parse --short HEAD)): $out"
