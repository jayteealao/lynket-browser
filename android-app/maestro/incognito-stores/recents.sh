#!/usr/bin/env bash
# What Recents shows of a normal and an incognito page, on an emulator only.
#
# Usage (from android-app/): APK=<debug apk> bash maestro/incognito-stores/recents.sh <emulator-serial> <dir>
#
# With Slide over and the app's own web view, it opens a full-page green page titled "Recents
# normal page" (a VIEW intent), presses Home, turns the incognito tile on, opens a full-page magenta
# page titled "Recents secret page", presses Home and opens Overview. It captures Overview
# (overview-1.png, overview-1.json from the Android CLI's layout), swipes once toward the older card
# and captures again (overview-2.*). A Pillow count gives the pixels of each page colour in each
# capture.
#
# PASS when green pixels show in a capture (the method sees thumbnails), no capture holds magenta
# (under 0.1 % of the image) and no layout holds "Recents secret page" or the secret page's address.
# FAIL otherwise. On the build before the fix the incognito card is expected to show the magenta
# thumbnail and the page title, so the check fails there.
#
# Writes <dir>/recents.txt (the Android version, the counts and the result). Exits 1 on FAIL. On
# exit it turns the tile back off, removes the reverse port, stops the fixture server and clears
# the app's data (pm clear). adb is used for what the Android CLI has no command for: reverse,
# key events, the tile and pm clear.
set -uo pipefail

SERIAL="${1:?usage: APK=<apk> recents.sh <emulator-serial> <dir>}"
OUT="${2:?usage: APK=<apk> recents.sh <emulator-serial> <dir>}"
APK="${APK:?set APK to the debug build to check}"
case "$SERIAL" in
  emulator-*) ;;
  *) echo "recents: refusing $SERIAL; this check clears the app's data, so it runs on an emulator only" >&2; exit 2 ;;
esac
mkdir -p "$OUT"
LOG_NAME=recents
CHECK_NAME=recents
# shellcheck source=../webheads/lib.sh
. "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/../webheads/lib.sh"

FIXTURES="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/fixtures"
TILE=arun.com.chromer.browsing.incognito.IncognitoTile
TILE_ON=0
SERVER_PID=""
PORT=""
: > "$OUT/recents.txt"

cleanup() {
  if [ "$TILE_ON" = 1 ]; then click_incognito_tile; fi
  a shell cmd statusbar remove-tile "$PKG/$TILE" >/dev/null 2>&1 || true
  [ -n "$PORT" ] && a reverse --remove "tcp:$PORT" >/dev/null 2>&1
  [ -n "$SERVER_PID" ] && kill "$SERVER_PID" >/dev/null 2>&1
  a shell input keyevent KEYCODE_HOME >/dev/null 2>&1 || true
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

capture() {  # $1 = name
  android screen capture --device="$SERIAL" --output="$(hostpath "$OUT/$1.png")" >/dev/null 2>&1 || shot "$1"
  android layout --device="$SERIAL" --full --no-idle --output="$(hostpath "$OUT/$1.json")" >/dev/null 2>&1 \
    || a exec-out uiautomator dump /dev/tty > "$OUT/$1.json" 2>/dev/null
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

PORT="$(python -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')"
python -m http.server "$PORT" --bind 127.0.0.1 --directory "$(hostpath "$FIXTURES")" > "$OUT/server.log" 2>&1 &
SERVER_PID=$!
a reverse "tcp:$PORT" "tcp:$PORT" >/dev/null || fail "could not reverse port $PORT"
for _ in $(seq 1 20); do
  python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:$PORT/recents-normal.html')" 2>/dev/null && break
  sleep 0.5
done
NORMAL="http://127.0.0.1:$PORT/recents-normal.html"
SECRET="http://127.0.0.1:$PORT/recents-incognito.html"

a shell input keyevent KEYCODE_HOME
open_link "$NORMAL"
sleep 8
dismiss_anr
capture normal-page
a shell input keyevent KEYCODE_HOME
sleep 2

click_incognito_tile
open_link "$SECRET"
sleep 8
dismiss_anr
capture secret-page
a shell input keyevent KEYCODE_HOME
sleep 2

a shell input keyevent KEYCODE_APP_SWITCH
sleep 4
capture overview-1
read -r W H <<< "$(screen_size)"
# Toward the older card: on both Launcher3 layouts a swipe from left to right in the middle.
a shell input swipe $((W / 4)) $((H / 2)) $((W * 3 / 4)) $((H / 2)) 400
sleep 3
capture overview-2
a shell dumpsys activity recents | tr -d '\r' > "$OUT/recents-dump.txt"

COUNTS="$(python - "$(hostpath "$OUT")" <<'PY'
import sys
from pathlib import Path
from PIL import Image

out = Path(sys.argv[1])
def near(p, target, tol=40):
    return all(abs(a - b) <= tol for a, b in zip(p[:3], target))
for name in ("overview-1", "overview-2"):
    img = Image.open(out / f"{name}.png").convert("RGB")
    total = img.width * img.height
    green = magenta = 0
    for p in img.getdata():
        if near(p, (0x00, 0xC8, 0x53)):
            green += 1
        elif near(p, (0xFF, 0x00, 0xFF)):
            magenta += 1
    print(f"{name} {green} {magenta} {total}")
PY
)" || fail "the pixel count failed (is Pillow installed?)"
COUNTS="$(printf '%s\n' "$COUNTS" | tr -d '\r')"  # Python on Windows ends its lines with CR LF

GREEN_SEEN=0
MAGENTA_SEEN=0
while read -r name green magenta total; do
  [ -n "$name" ] || continue
  log "$name: green $green, magenta $magenta of $total pixels"
  [ "$green" -gt 0 ] && GREEN_SEEN=1
  # 0.1 % of the image
  [ $((magenta * 1000)) -ge "$total" ] && MAGENTA_SEEN=1
done <<< "$COUNTS"

TITLE_SEEN=0
for f in "$OUT"/overview-1.json "$OUT"/overview-2.json; do
  if [ -f "$f" ] && rg -q -F -e "Recents secret page" -e "recents-incognito.html" "$f"; then
    TITLE_SEEN=1
    log "$(basename "$f") names the secret page"
  fi
done

if [ "$GREEN_SEEN" = 1 ] && [ "$MAGENTA_SEEN" = 0 ] && [ "$TITLE_SEEN" = 0 ]; then
  log "PASS: Overview shows the normal page and nothing of the incognito page"
  exit 0
fi
if [ "$GREEN_SEEN" = 0 ]; then
  log "FAIL: no green in Overview, so the captures show no thumbnails and prove nothing"
else
  log "FAIL: Overview shows the incognito page (magenta $MAGENTA_SEEN, title or address $TITLE_SEEN)"
fi
exit 1
