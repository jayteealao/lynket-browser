#!/usr/bin/env bash
# Builds the debug APK of the audit base (cd40602f, or BASE=<commit>) in a scratch git worktree under
# the temp folder, copies it to <dir>/base-debug.apk, and removes the worktree again, on failure too.
# It touches no other worktree and leaves the checkout it runs from as it is.
#
# Usage: maestro/opening-links/build-base-apk.sh <dir>   (from android-app/)
set -uo pipefail

if [ "$#" -ne 1 ]; then echo "usage: build-base-apk.sh <dir>" >&2; exit 2; fi
BASE="${BASE:-cd40602f}"
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(git -C "$HERE" rev-parse --show-toplevel)" || { echo "not in a git checkout" >&2; exit 2; }
mkdir -p "$1"
OUT="$(cd "$1" && pwd)"
TMP_ROOT="${TMPDIR:-${TEMP:-/tmp}}"
WT="$(mktemp -d "$TMP_ROOT/lynket-base-XXXXXX")" || { echo "no scratch folder" >&2; exit 2; }
rmdir "$WT"   # git worktree add makes the folder itself.
WT_ADDED=""

cleanup() {
  # Nothing was added (the base APK was already there, or the worktree add failed): nothing to remove or note.
  [ -n "$WT_ADDED" ] || return 0
  # Only the worktree this script added is removed; no other worktree entry is touched.
  if ! git -C "$REPO" worktree remove --force "$WT" >/dev/null 2>&1; then
    rm -rf "$WT" 2>/dev/null
    git -C "$REPO" worktree list --porcelain 2>/dev/null | tr -d '\r' > "$OUT/base-worktrees.txt"
    case "$(cat "$OUT/base-worktrees.txt")" in
      *"$WT"*) echo "the scratch worktree entry for $WT is left (git worktree remove failed); remove it with: git worktree remove --force $WT" | tee "$OUT/base-cleanup.txt" >&2 ;;
    esac
  fi
  # On Windows a running Gradle daemon can hold files, and then a part of the folder stays.
  if [ -e "$WT" ]; then
    echo "a part of the scratch folder $WT is left (a process holds files in it)" | tee -a "$OUT/base-cleanup.txt" >&2
  else
    echo "scratch worktree $WT removed" > "$OUT/base-cleanup.txt"
  fi
}
trap cleanup EXIT

if [ -f "$OUT/base-debug.apk" ] && [ -f "$OUT/base-commit.txt" ] && [ "$(cat "$OUT/base-commit.txt")" = "$(git -C "$REPO" rev-parse "$BASE")" ]; then
  echo "base APK of $BASE already at $OUT/base-debug.apk"
  exit 0
fi

git -C "$REPO" worktree add --detach "$WT" "$BASE" > "$OUT/base-worktree.log" 2>&1 || { echo "worktree add failed (base-worktree.log)" >&2; rm -rf "$WT" 2>/dev/null; exit 1; }
WT_ADDED=1
# The SDK path of this checkout, which the scratch copy lacks (local.properties is not tracked).
[ -f "$REPO/android-app/local.properties" ] && cp "$REPO/android-app/local.properties" "$WT/android-app/"
if [ -x "$WT/android-app/gradlew" ] || [ -f "$WT/android-app/gradlew" ]; then
  GRADLEW=./gradlew
  case "$(uname -s)" in MINGW* | MSYS* | CYGWIN*) GRADLEW=./gradlew.bat ;; esac
else
  echo "no gradlew at $BASE" >&2; exit 1
fi
if ! (cd "$WT/android-app" && $GRADLEW :lynket:assembleDebug > "$OUT/base-build.log" 2>&1); then
  echo "the base build failed (base-build.log)" >&2
  exit 1
fi
cp "$WT/android-app/lynket/build/outputs/apk/debug/lynket-debug.apk" "$OUT/base-debug.apk" || exit 1
git -C "$REPO" rev-parse "$BASE" > "$OUT/base-commit.txt"
echo "base APK of $BASE at $OUT/base-debug.apk"
