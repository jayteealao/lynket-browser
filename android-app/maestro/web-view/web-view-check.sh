#!/usr/bin/env bash
# Device check of Lynket's own web view: incognito web data, site storage, app links, downloads,
# file fields and fullscreen. Web View mode is on (seeded with the app's data cleared); pages come
# from web-view-server.py through adb reverse. One mode per run:
#   probe        One incognito page; records whether the WebView gives it its own profile (the debug
#                log line "Web profiles: multi=<b> delete=<b>").
#   profiles     A normal page writes tag n (site storage, a page cookie, /set?v=n); an incognito
#                page writes tag i; a normal page then reads n only and /read sends lynket_probe=n;
#                after the incognito page closed, a new incognito page reads nothing.
#   killed       Lists the app's web data (app_webview, sizes and paths) before an incognito page,
#                while it is open (tag k) and after a force-stop and a new start (up to 60 s, the
#                time is recorded): what the page added must be gone, no file may name its cookie
#                or the fixture's address, and a new incognito page reads nothing.
#   no-profiles  On a WebView without profiles (or with NO_PROFILES_SWITCH=1, the debug switch
#                files/debug-faults/no-web-profiles): an incognito page has no site storage, the
#                shared cookies notice shows and stays 30 s until Dismiss, and a normal page's
#                earlier cookie is still sent.
#   storage      A normal page writes tag s, closes, opens again and reads s.
#   links        Taps the mail, phone, app (an intent: link to the dialer that names a component,
#                which is dropped) and unknown links of links.html: the first three bring another
#                app to the front, the unknown one keeps the page; from an incognito
#                page, an app link with a web address loads in the page with no normal cookie;
#                ?auto=1 opens nothing.
#   abilities    The file link saves /sdcard/Download/lynket-check.txt; the blob link saves nothing
#                and keeps the page; file fields (any, .pdf, multiple) open the picker, a pick names
#                the file in the title, a Back out of the picker keeps the page able to pick again
#                (file-chooser.yaml with maestro when it is installed); the fullscreen button
#                covers the window and Back leaves it.
# For each of APK_BEFORE and APK_AFTER that is set, the check installs the build, runs the mode and
# writes <mode>-<before|after>.txt (Android and WebView versions, the profile log line, each PASS
# or FAIL, the app's log tail) with screenshots. Exit 1 only when the after run fails.
#
# Usage: maestro/web-view/web-view-check.sh <emulator-serial> <evidence-dir> <mode>
#        (from android-app/; emulators only, never emulator-5554)
set -euo pipefail

USAGE="usage: web-view-check.sh <emulator-serial> <evidence-dir> <probe|profiles|killed|no-profiles|storage|links|abilities>"
if [ "$#" -ne 3 ]; then echo "$USAGE" >&2; exit 2; fi
SERIAL="$1"
OUT="$2"
MODE="$3"
case "$MODE" in
  probe | profiles | killed | no-profiles | storage | links | abilities) ;;
  *) echo "unknown mode: $MODE; $USAGE" >&2; exit 2 ;;
esac
case "$SERIAL" in
  emulator-5554) echo "refusing $SERIAL: it belongs to another session" >&2; exit 2 ;;
  emulator-*) ;;
  *) echo "refusing $SERIAL: this check clears the app's data and runs on an emulator only" >&2; exit 2 ;;
esac

source "$(dirname "$0")/../webheads/lib.sh"
WV_HERE="$(hostpath "$(cd "$(dirname "$0")" && pwd)")"
mkdir -p "$OUT"
OUT="$(hostpath "$(cd "$OUT" && pwd)")"
COOKIES="$OUT/cookies-$MODE.log"
TILE="$PKG/arun.com.chromer.browsing.incognito.IncognitoTile"
WEBVIEW_ACTIVITY="arun.com.chromer.browsing.webview.WebViewActivity"
NOTICE="This phone's web view shares cookies between incognito and normal pages. Sign-ins made here can stay."

PORT=""
SERVER_PID=""
on_exit() {
  [ -n "$PORT" ] && a reverse --remove "tcp:$PORT" >/dev/null 2>&1 || true
  [ -n "$SERVER_PID" ] && kill "$SERVER_PID" >/dev/null 2>&1 || true
  # Web View mode and incognito go with the app's data.
  a shell pm clear "$PKG" >/dev/null 2>&1 || true
}
trap on_exit EXIT

FAILS=0
pass() { log "PASS $MODE $RUN: $*"; }
nope() { log "FAIL $MODE $RUN: $*"; FAILS=$((FAILS + 1)); }
check() { if [ "$1" = "$2" ]; then pass "$3 ($1)"; else nope "$3: got '$1', want '$2'"; fi; }

serve() {
  PORT="$(python -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')"
  : > "$COOKIES"
  python "$WV_HERE/web-view-server.py" "$PORT" "$COOKIES" > "$OUT/server-$MODE.log" 2>&1 &
  SERVER_PID=$!
  a reverse "tcp:$PORT" "tcp:$PORT" >/dev/null
  for _ in $(seq 1 20); do
    python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:$PORT/read')" 2>/dev/null && return 0
    sleep 0.5
  done
  fail "the fixture server did not start"
}
url() { echo "http://127.0.0.1:$PORT$1"; }

ui() {
  a shell uiautomator dump /sdcard/web-view-ui.xml >/dev/null 2>&1 || true
  a exec-out cat /sdcard/web-view-ui.xml 2>/dev/null | tr -d '\r'
}
# The text of the node with the resource id $1 (Compose test tags are resource ids here).
id_text() {
  ui | tr '>' '\n' | grep -F "resource-id=\"$1\"" | head -1 | sed -nE 's/.* text="([^"]*)".*/\1/p'
}
title() { id_text webview-title; }
# Waits up to $2 s (20) for the bar's title to start with $1; prints the last title.
wait_title() {
  local t=""
  for _ in $(seq 1 "${2:-20}"); do
    t="$(title)"
    case "$t" in "$1"*) echo "$t"; return 0 ;; esac
    sleep 1
  done
  echo "$t"
}
top_package() {
  a shell dumpsys activity activities | tr -d '\r' |
    awk '!done && /topResumedActivity|mResumedActivity/ { for (i = 1; i <= NF; i++) if ($i ~ /\//) { split($i, p, "/"); print p[1]; done = 1; break } }'
}
top_activity() {
  a shell dumpsys activity activities | tr -d '\r' |
    awk '!done && /topResumedActivity|mResumedActivity/ { for (i = 1; i <= NF; i++) if ($i ~ /\//) { print $i; done = 1; break } }'
}
stored() {
  a logcat -c
  a shell am broadcast -n "$PKG/arun.com.chromer.debug.StoreDumpReceiver" >/dev/null
  for _ in $(seq 1 40); do a logcat -d -s StoreDump:I | grep -q done && break; sleep 0.5; done
  a exec-out run-as "$PKG" cat files/debug-dump/settings.tsv | tr -d '\r' | awk -F'\t' -v k="$1" '$1 == k { print $3 }'
}

# Incognito on or off for the next links: the incognito tile's setting, through the tile itself.
incognito() {
  local want=false
  [ "$1" = on ] && want=true
  [ "$(stored full_incognito_mode)" = "$want" ] && return 0
  a shell cmd statusbar add-tile "$TILE" >/dev/null 2>&1 || true
  a shell cmd statusbar click-tile "$TILE" >/dev/null 2>&1 || true
  sleep 2
  a shell cmd statusbar collapse >/dev/null 2>&1 || true
  [ "$(stored full_incognito_mode)" = "$want" ] || fail "incognito did not turn $1"
}

# Opens $1 in the web view and waits for its page to load.
open_page() {
  open_link "$1"
  sleep "${2:-4}"
  dismiss_anr
}
close_pages() {
  for _ in 1 2 3; do
    case "$(top_activity)" in *WebViewActivity*) a shell input keyevent KEYCODE_BACK; sleep 1 ;; *) break ;; esac
  done
  a shell input keyevent KEYCODE_HOME
  sleep 2
}
last_cookie() { tac "$COOKIES" | grep -m1 -P "^$1\t" | cut -f2 || true; }

setup_run() {
  local apk="$1"
  a uninstall "$PKG" >/dev/null 2>&1 || true
  # The Android CLI installs; adb clears the data and seeds the settings (no CLI command for them).
  android install --device="$SERIAL" --apks="$(hostpath "$apk")" >/dev/null
  local seed="$OUT/seed-webview.xml"
  cat > "$seed" <<'SEED'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="use_webview_pref" value="true" />
    <boolean name="firstrun_3" value="false" />
</map>
SEED
  seed_settings "$seed"
  if [ "${NO_PROFILES_SWITCH:-}" = 1 ]; then
    a shell run-as "$PKG" sh -c 'mkdir -p files/debug-faults && touch files/debug-faults/no-web-profiles'
  fi
  a shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true
  sleep 4
  a shell input keyevent KEYCODE_HOME
  [ "$(stored use_webview_pref)" = true ] || fail "Web View mode is not on"
  a logcat -c
}

profile_line() { a logcat -d | tr -d '\r' | grep -m1 -oE "Web profiles: multi=[a-z]+ delete=[a-z]+" || echo "Web profiles: (no line)"; }

header() {
  log "== $MODE $RUN: $(basename "$1")"
  log "Android $(a shell getprop ro.build.version.release | tr -d '\r') (API $(a shell getprop ro.build.version.sdk | tr -d '\r'))"
  log "WebView $(a shell dumpsys webviewupdate | tr -d '\r' | grep -m1 -E 'Current WebView package' || echo unknown)"
}

mode_probe() {
  incognito on
  open_page "$(url /read)"
  log "$(profile_line)"
  shot "probe-$RUN"
  case "$(profile_line)" in *multi=*) pass "profile line logged" ;; *) nope "no profile line (a build without it)" ;; esac
}

mode_profiles() {
  incognito off
  open_page "$(url '/storage.html?mode=write&tag=n')"
  check "$(wait_title 'storage n')" "storage n cookie n" "normal page writes n"
  open_page "$(url '/set?v=n')"
  close_pages
  incognito on
  open_page "$(url '/storage.html?mode=write&tag=i')"
  log "$(profile_line)"
  check "$(wait_title 'storage i')" "storage i cookie i" "incognito page writes i in its own storage"
  open_page "$(url '/set?v=i')"
  shot "profiles-incognito-$RUN"
  close_pages
  incognito off
  open_page "$(url '/storage.html?mode=read')"
  check "$(wait_title 'storage')" "storage n cookie n" "normal page still reads n only"
  open_page "$(url /read)"
  check "$(last_cookie /read)" "lynket_probe=n" "normal cookie unchanged"
  close_pages
  incognito on
  open_page "$(url '/storage.html?mode=read')"
  check "$(wait_title 'storage')" "storage none cookie none" "a new incognito page reads nothing"
  open_page "$(url /read)"
  check "$(last_cookie /read)" "-" "a new incognito page sends no cookie"
  shot "profiles-$RUN"
}

# The app's web data, one "<size> <path>" line per file and folder, sorted.
web_data() {
  a shell "run-as $PKG find app_webview -exec stat -c '%s %n' {} +" 2>/dev/null | tr -d '\r' | sort -k2 || true
}

mode_killed() {
  web_data > "$OUT/killed-$RUN-1-before.txt"
  incognito on
  open_page "$(url '/storage.html?mode=write&tag=k')"
  check "$(wait_title 'storage k')" "storage k cookie k" "incognito page writes k"
  open_page "$(url '/set?v=k')"
  web_data > "$OUT/killed-$RUN-2-open.txt"
  # What the incognito page added: paths in the second listing that the first did not have.
  awk '{ print $2 }' "$OUT/killed-$RUN-1-before.txt" | sort > "$OUT/killed-$RUN-paths-1.txt"
  awk '{ print $2 }' "$OUT/killed-$RUN-2-open.txt" | sort > "$OUT/killed-$RUN-paths-2.txt"
  comm -13 "$OUT/killed-$RUN-paths-1.txt" "$OUT/killed-$RUN-paths-2.txt" > "$OUT/killed-$RUN-new.txt"
  if [ -s "$OUT/killed-$RUN-new.txt" ]; then
    pass "the incognito page added $(wc -l < "$OUT/killed-$RUN-new.txt") paths"
    log "its folders: $(awk -F/ 'NF > 2 { print $2 "/" $3 } NF == 2 { print $2 }' "$OUT/killed-$RUN-new.txt" | sort -u | head -5 | tr '\n' ' ')"
  else
    nope "the incognito page added nothing to the app's web data (no proof possible)"
  fi
  a shell am force-stop "$PKG"
  a shell am start -n "$PKG/$MAIN" >/dev/null
  local waited=0 left=1
  while [ "$waited" -le 60 ]; do
    sleep 5
    waited=$((waited + 5))
    web_data > "$OUT/killed-$RUN-3-after.txt"
    awk '{ print $2 }' "$OUT/killed-$RUN-3-after.txt" | sort > "$OUT/killed-$RUN-paths-3.txt"
    left="$(comm -12 "$OUT/killed-$RUN-new.txt" "$OUT/killed-$RUN-paths-3.txt" | grep -c . || true)"
    [ "$left" -eq 0 ] && break
  done
  a shell input keyevent KEYCODE_HOME
  log "after the start: $left of the incognito page's paths left after ${waited} s"
  comm -12 "$OUT/killed-$RUN-new.txt" "$OUT/killed-$RUN-paths-3.txt" > "$OUT/killed-$RUN-left.txt"
  if [ -s "$OUT/killed-$RUN-new.txt" ] && [ "$left" -eq 0 ]; then pass "everything the incognito page added is gone after the start (${waited} s)"; else nope "$left paths of the incognito page are left"; fi
  local hits
  hits="$(a shell "run-as $PKG grep -rlE 'lynket_probe=k|lynket_page=k|127\.0\.0\.1:$PORT' app_webview" 2>/dev/null | tr -d '\r' || true)"
  echo "$hits" > "$OUT/killed-$RUN-hits.txt"
  if [ -z "$hits" ]; then pass "no file names the page's cookie or address"; else nope "files still name the page: $(echo "$hits" | head -3 | tr '\n' ' ')"; fi
  open_page "$(url '/storage.html?mode=read')"
  check "$(wait_title 'storage')" "storage none cookie none" "a new incognito page reads nothing"
  open_page "$(url /read)"
  check "$(last_cookie /read)" "-" "a new incognito page sends no cookie"
}

mode_no_profiles() {
  incognito off
  open_page "$(url '/set?v=n')"
  close_pages
  incognito on
  open_page "$(url '/storage.html?mode=write&tag=i')"
  local line; line="$(profile_line)"
  log "$line"
  case "$line" in *multi=true*) nope "this WebView has profiles and the switch is off: not a no-profiles run"; return ;; esac
  check "$(wait_title 'storage')" "storage off cookie i" "incognito page has no site storage"
  ui | grep -qF "text=\"$NOTICE\"" && pass "the notice shows" || nope "no notice"
  sleep 30
  shot "no-profiles-notice-$RUN"
  ui | grep -qF "text=\"$NOTICE\"" && pass "the notice still shows after 30 s" || nope "the notice went by itself"
  tap_text "Dismiss" || nope "no Dismiss"
  sleep 1
  ui | grep -qF "text=\"$NOTICE\"" && nope "the notice stays after Dismiss" || pass "Dismiss removes the notice"
  close_pages
  incognito off
  open_page "$(url /read)"
  check "$(last_cookie /read)" "lynket_probe=n" "normal cookie kept"
}

mode_storage() {
  incognito off
  open_page "$(url '/storage.html?mode=write&tag=s')"
  check "$(wait_title 'storage s')" "storage s cookie s" "normal page writes s"
  close_pages
  open_page "$(url '/storage.html?mode=read')"
  check "$(wait_title 'storage')" "storage s cookie s" "normal page reads s the next time"
}

# Taps the link with text $1 and records the package in front afterwards.
tap_link() {
  open_page "$(url /links.html)"
  tap_text "$1" || { nope "no link '$1' on the page"; return 1; }
  sleep 3
}

mode_links() {
  incognito off
  local name pkg
  for name in "Mail link" "Phone link" "App link"; do
    tap_link "$name" || continue
    pkg="$(top_package)"
    shot "links-$(echo "$name" | tr ' ' '-' | tr 'A-Z' 'a-z')-$RUN"
    if [ -n "$pkg" ] && [ "$pkg" != "$PKG" ]; then pass "$name opens $pkg"; else nope "$name opened no other app (front: $pkg)"; fi
    a shell input keyevent KEYCODE_BACK
    sleep 1
    close_pages
  done
  # A web address in an app link stays in the incognito page: no normal cookie goes with it.
  open_page "$(url '/set?v=n')"
  close_pages
  incognito on
  tap_link "Web app link" && {
    check "$(top_package)" "$PKG" "the web app link stays in Lynket"
    check "$(last_cookie /read)" "-" "the web app link loads in the incognito page, with no normal cookie"
    shot "links-web-app-link-$RUN"
  }
  close_pages
  incognito off
  tap_link "Unknown link" && {
    check "$(top_package)" "$PKG" "the unknown link keeps the page in front"
    check "$(title)" "Links" "the page stays"
    shot "links-unknown-$RUN"
  }
  close_pages
  open_page "$(url '/links.html?auto=1')" 5
  check "$(top_package)" "$PKG" "a link opened with no tap opens nothing"
  check "$(title)" "Links" "the page stays after the untapped link"
  close_pages
}

picker_open() { case "$(top_package)" in *documentsui*|*DocumentsUI*) return 0 ;; *) return 1 ;; esac; }

mode_abilities() {
  incognito off
  a shell rm -f /sdcard/Download/lynket-check.txt /sdcard/Download/lynket-blob.txt
  a shell "echo pick > /sdcard/Download/lynket-pick.txt"
  a shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/lynket-pick.txt >/dev/null 2>&1 || true
  open_page "$(url /abilities.html)"
  tap_text "File link" || nope "no file link"
  for _ in $(seq 1 15); do a shell ls /sdcard/Download/lynket-check.txt >/dev/null 2>&1 && break; sleep 1; done
  a shell ls /sdcard/Download/lynket-check.txt >/dev/null 2>&1 && pass "the file is in Downloads" || nope "no lynket-check.txt in Downloads"
  close_pages
  open_page "$(url /abilities.html)"
  tap_text "Blob link" || nope "no blob link"
  sleep 3
  shot "abilities-blob-$RUN"
  a shell ls /sdcard/Download/lynket-blob.txt >/dev/null 2>&1 && nope "a blob file was saved" || pass "the blob link saves nothing"
  check "$(top_package)" "$PKG" "the blob link keeps the page"
  local field
  for field in "Any file" "PDF only" "Several files"; do
    close_pages
    open_page "$(url /abilities.html)"
    tap_text "$field" || { nope "no field '$field'"; continue; }
    sleep 3
    if picker_open; then pass "$field opens the picker"; else nope "$field opened no picker (front: $(top_package))"; fi
    shot "abilities-picker-$(echo "$field" | tr ' ' '-' | tr 'A-Z' 'a-z')-$RUN"
    a shell input keyevent KEYCODE_BACK
    sleep 2
    check "$(top_package)" "$PKG" "Back from the picker of '$field' returns to the page"
  done
  # A pick after a cancel: the field still answers.
  close_pages
  open_page "$(url /abilities.html)"
  tap_text "Any file" || true
  sleep 3
  if command -v maestro >/dev/null; then
    maestro --device "$SERIAL" test "$WV_HERE/file-chooser.yaml" > "$OUT/abilities-maestro-$RUN.txt" 2>&1 || true
  else
    wait_tap_text "lynket-pick.txt" 5 || true
  fi
  sleep 2
  check "$(wait_title 'picked' 10)" "picked lynket-pick.txt" "a pick names the file"
  close_pages
  open_page "$(url /abilities.html)"
  tap_text "Fullscreen" || nope "no fullscreen button"
  sleep 3
  shot "abilities-fullscreen-$RUN"
  if [ -z "$(title)" ]; then pass "fullscreen covers the bars"; else nope "the bars still show in fullscreen"; fi
  a shell input keyevent KEYCODE_BACK
  sleep 2
  check "$(wait_title 'fullscreen off' 5)" "fullscreen off" "Back leaves fullscreen"
  check "$(top_package)" "$PKG" "Back keeps the page"
}

run_mode() {
  RUN="$1"
  LOG_NAME="$MODE-$RUN"
  : > "$OUT/$LOG_NAME.txt"
  FAILS=0
  header "$2"
  setup_run "$2"
  case "$MODE" in
    probe) mode_probe ;;
    profiles) mode_profiles ;;
    killed) mode_killed ;;
    no-profiles) mode_no_profiles ;;
    storage) mode_storage ;;
    links) mode_links ;;
    abilities) mode_abilities ;;
  esac
  close_pages
  app_logcat "$MODE-$RUN"
  tail -n 40 "$OUT/$MODE-$RUN.logcat.txt" >> "$OUT/$LOG_NAME.txt" 2>/dev/null || true
  if [ "$FAILS" -eq 0 ]; then log "RESULT $MODE $RUN: PASS"; else log "RESULT $MODE $RUN: FAIL ($FAILS)"; fi
  return 0
}

serve
AFTER_FAILS=0
if [ -n "${APK_BEFORE:-}" ]; then run_mode before "$APK_BEFORE"; fi
if [ -n "${APK_AFTER:-}" ]; then run_mode after "$APK_AFTER"; AFTER_FAILS=$FAILS; fi
[ -n "${APK_BEFORE:-}${APK_AFTER:-}" ] || fail "set APK_BEFORE, APK_AFTER or both"
[ "$AFTER_FAILS" -eq 0 ]
