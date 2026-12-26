#!/usr/bin/env bash
# The tabs of one page in the two modes, before and after a reboot, on an emulator only.
#
# Usage (from android-app/): APK=<debug apk> bash maestro/incognito-links/tab-modes.sh <emulator-serial> <dir>
#
# With Slide over, tabs in the app's web view and every page in its own task, it opens one page
# normally, then with the incognito tile on, then normally again; reboots the emulator; and opens
# it normally and with the tile on once more. After each open it counts the app's tasks of that
# page in Recents (adb: the Android CLI has no read of Recents) and takes a screenshot.
#
# PASS when the incognito open after the normal tab makes a second task, marked, the normal open
# after it brings back the first (still two), and after the reboot neither mode takes the other's
# task: the normal open leaves exactly one unmarked task of the page and the incognito open adds or
# brings back exactly one marked task (two in all). Android 16 restores no task of these pages after
# a reboot (each is a document task that Android removes with its last activity), so the check logs
# how many came back and does not need them. FAIL otherwise; the build before the fix is expected to
# fail at the first incognito open (one task: the normal tab reused).
#
# Writes <dir>/tab-mode.txt (the Android version, each count and the result), open-<n>.png and the
# Recents dump after each open. Exits 1 on FAIL. On exit it turns the tile back off and clears the
# app's data (pm clear).
set -uo pipefail

SERIAL="${1:?usage: APK=<apk> tab-modes.sh <emulator-serial> <dir>}"
OUT="${2:?usage: APK=<apk> tab-modes.sh <emulator-serial> <dir>}"
APK="${APK:?set APK to the debug build to check}"
case "$SERIAL" in
  emulator-*) ;;
  *) echo "tab-modes: refusing $SERIAL; this check reboots the device, so it runs on an emulator only" >&2; exit 2 ;;
esac
mkdir -p "$OUT"
LOG_NAME=tab-mode
CHECK_NAME=tab-modes
# shellcheck source=../webheads/lib.sh
. "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/../webheads/lib.sh"

PAGE="https://example.org/"
TILE=arun.com.chromer.browsing.incognito.IncognitoTile
TILE_ON=0
: > "$OUT/tab-mode.txt"

cleanup() {
  if [ "$TILE_ON" = 1 ]; then click_incognito_tile; fi
  a shell cmd statusbar remove-tile "$PKG/$TILE" >/dev/null 2>&1 || true
  a shell pm clear "$PKG" >/dev/null 2>&1 || true
}
trap cleanup EXIT

click_incognito_tile() {  # a click registers only with Quick Settings open
  a shell cmd statusbar add-tile "$PKG/$TILE" >/dev/null 2>&1 || true
  a shell cmd statusbar expand-settings >/dev/null 2>&1 || true
  sleep 6
  a shell cmd statusbar click-tile "$PKG/$TILE" >/dev/null
  sleep 2
  a shell cmd statusbar collapse >/dev/null 2>&1 || true
  sleep 1
  TILE_ON=$((1 - TILE_ON))
}

wait_for_boot() {
  a wait-for-device
  for _ in $(seq 1 120); do
    [ "$(a shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && { sleep 10; return 0; }
    sleep 2
  done
  fail "the emulator did not finish booting"
}

# The base intents of the app's tasks of the page, one line each, from Recents.
page_tasks() {
  a shell dumpsys activity recents | tr -d '\r' | grep -F "baseIntent=" | grep -F "cmp=$PKG/" | grep -F "example.org" || true
}

N=0
COUNTS=()
INCOGNITO=()
open_page() {  # $1 = what this open is, for the log
  N=$((N + 1))
  a shell input keyevent KEYCODE_HOME
  open_link "$PAGE"
  sleep 6
  dismiss_anr
  android screen capture --device="$SERIAL" --output="$(hostpath "$OUT/open-$N.png")" >/dev/null 2>&1 || shot "open-$N"
  a shell dumpsys activity recents | tr -d '\r' > "$OUT/recents-$N.txt"
  local tasks count marked
  tasks="$(page_tasks)"
  count="$(printf '%s\n' "$tasks" | grep -c . || true)"
  marked="$(printf '%s\n' "$tasks" | grep -c "arun.com.chromer.category.INCOGNITO" || true)"
  COUNTS+=("$count")
  INCOGNITO+=("$marked")
  log "open $N ($1): $count task(s) of the page, $marked with the incognito mark"
}

log "Android $(a shell getprop ro.build.version.release | tr -d '\r') (API $(a shell getprop ro.build.version.sdk | tr -d '\r')), $(basename "$APK")"

a shell am force-stop "$PKG" >/dev/null 2>&1 || true
a shell pm clear "$PKG" >/dev/null 2>&1 || true
android install --device="$SERIAL" --apks="$(hostpath "$APK")" >/dev/null || fail "could not install $APK"
# Slide over (the default), the app's web view, one task per page, the intro passed.
SEED="$(mktemp)"
cat > "$SEED" <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="use_webview_pref" value="true" />
    <boolean name="merge_tabs_and_apps_preference" value="true" />
    <boolean name="full_incognito_mode" value="false" />
    <boolean name="firstrun_3" value="false" />
</map>
XML
seed_settings "$SEED"
rm -f "$SEED"

open_page "normal"
click_incognito_tile
open_page "incognito, tile on"
click_incognito_tile
open_page "normal again"

log "rebooting"
a reboot
wait_for_boot
a shell dumpsys activity recents | tr -d '\r' > "$OUT/recents-after-reboot.txt"
log "after the reboot: $(page_tasks | grep -c . || true) task(s) of the page restored in Recents"

open_page "normal after the reboot"
click_incognito_tile
open_page "incognito after the reboot"

# 1: one normal task; 2: a second task, marked; 3: still two, one marked; 4: exactly one unmarked
# task (a restored incognito one may stay beside it); 5: two, one marked.
UNMARKED4=$(( ${COUNTS[3]} - ${INCOGNITO[3]} ))
if [ "${COUNTS[0]}" = 1 ] && [ "${INCOGNITO[0]}" = 0 ] && [ "${COUNTS[1]}" = 2 ] && [ "${INCOGNITO[1]}" = 1 ] \
  && [ "${COUNTS[2]}" = 2 ] && [ "${INCOGNITO[2]}" = 1 ] && [ "$UNMARKED4" = 1 ] && [ "${INCOGNITO[3]}" -le 1 ] \
  && [ "${COUNTS[4]}" = 2 ] && [ "${INCOGNITO[4]}" = 1 ]; then
  log "PASS: the tabs of the two modes stay apart, also after the reboot (counts ${COUNTS[*]}, marks ${INCOGNITO[*]})"
  exit 0
fi
log "FAIL: counts ${COUNTS[*]}, incognito marks ${INCOGNITO[*]}; expected 1 2 2 then one unmarked task after the reboot, then 2 with one marked"
exit 1
