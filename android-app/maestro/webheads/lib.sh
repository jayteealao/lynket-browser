#!/usr/bin/env bash
# Shared helpers for the web head device checks. Source it after setting SERIAL and OUT.
# Needs adb on PATH and the debug build installed.

export MSYS_NO_PATHCONV=1
PKG=arun.com.chromer.debug
INTERCEPT=arun.com.chromer.browsing.browserintercept.BrowserInterceptActivity
MAIN=arun.com.chromer.MainActivity
# Opens a settings screen by name: am start -n "$PKG/$MAIN" -f 0x24000000 --es "$DESTINATION" BrowsingMode
DESTINATION=arun.com.chromer.extra.DESTINATION
WEB_HEAD_SERVICE=arun.com.chromer.bubbles.webheads.WebHeadService
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

hostpath() { if command -v cygpath >/dev/null; then cygpath -m "$1"; else echo "$1"; fi; }
a() { adb -s "$SERIAL" "$@"; }
# The activity that opens the Tabs screen from the shell. The Tabs screen is not exported, so a
# current debug build opens it through its shell-only OpenTabsActivity; an older installed build has
# no opener, and its Tabs screen is still exported.
tabs_start() {
  local opener=arun.com.chromer.debug.OpenTabsActivity answer
  # Asks for the component itself (it has no intent filter); the whole answer is read, no early pipe end.
  answer="$(a shell cmd package resolve-activity --brief -n "$PKG/$opener" 2>&1 | tr -d '\r')"
  case "$answer" in
    *"No activity found"*) echo arun.com.chromer.tabs.ui.TabsActivity ;;
    # --brief prints the short form (arun.com.chromer.debug/.OpenTabsActivity) or the long one.
    *OpenTabsActivity*) echo "$opener" ;;
    *) echo arun.com.chromer.tabs.ui.TabsActivity ;;
  esac
}
log() { echo "$*" | tee -a "$OUT/${LOG_NAME:-check}.txt"; }
fail() { echo "${CHECK_NAME:-check} failed: $*" | tee -a "$OUT/${LOG_NAME:-check}.txt" >&2; exit 1; }

# Screenshot of the default display (a fold has several, and screencap then needs one named).
shot() {
  local display
  display="$(a shell dumpsys SurfaceFlinger --display-id 2>/dev/null | tr -d '\r' | awk 'NR == 1 { print $2 }')"
  if [ -n "$display" ]; then a exec-out screencap -p -d "$display" > "$OUT/$1.png"; else a exec-out screencap -p > "$OUT/$1.png"; fi
}

# Screen size in px as "W H" (the override size when one is set).
screen_size() {
  a shell wm size | tr -d '\r' | awk -F': ' '/Override size/ { o = $2 } /Physical size/ { p = $2 } END { print (o != "" ? o : p) }' | tr 'x' ' '
}

# Overlay windows of the app: one line per window, "touchable left top right bottom", front first.
overlay_windows() {
  a shell dumpsys window windows | tr -d '\r' | awk -v pkg="$PKG" '
    /^  Window #/ { if (keep) print t, f; keep = 0; t = 1; f = ""; inwin = ($0 ~ ("u0 " pkg "}")) ; next }
    inwin && /ty=APPLICATION_OVERLAY/ { keep = 1 }
    inwin && /NOT_TOUCHABLE/ { t = 0 }
    inwin && f == "" && match($0, / frame=\[-?[0-9]+,-?[0-9]+\]\[-?[0-9]+,-?[0-9]+\]/) {
      s = substr($0, RSTART + 8, RLENGTH - 8); gsub(/[\[\]]/, " ", s); gsub(/,/, " ", s); f = s
    }
    END { if (keep) print t, f }'
}

overlay_count() { overlay_windows | grep -c . || true; }

# Visible centre of the front (master) head as "X Y".
head_centre() {
  local w h
  read -r w h < <(screen_size)
  overlay_windows | awk -v w="$w" -v h="$h" '$1 == 1 {
      l = $2 < 0 ? 0 : $2; r = $4 > w ? w : $4; t = $3 < 0 ? 0 : $3; b = $5 > h ? h : $5
      print int((l + r) / 2), int((t + b) / 2); exit }'
}

# Centre of the first node whose text or description is exactly $1, from a UI dump; empty if none.
node_centre() {
  a shell uiautomator dump /sdcard/webheads-ui.xml >/dev/null 2>&1 || true
  a exec-out cat /sdcard/webheads-ui.xml | tr -d '\r' | tr '>' '\n' |
    grep -F -e "text=\"$1\"" -e "content-desc=\"$1\"" | head -1 |
    sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/' |
    awk 'NF == 4 { print int(($1 + $3) / 2), int(($2 + $4) / 2) }'
}

tap_text() {
  local xy
  xy="$(node_centre "$1")"
  [ -n "$xy" ] || return 1
  # shellcheck disable=SC2086
  a shell input tap $xy
}

# A system "isn't responding" dialog of another app (a busy emulator) takes the next touch; "Wait"
# keeps that app running and clears the screen.
dismiss_anr() {
  tap_text "Wait" >/dev/null 2>&1 && sleep 1 || true
}

open_link() {
  a shell "am start -a android.intent.action.VIEW -d '$1' -n $PKG/$INTERCEPT" >/dev/null
}

app_logcat() {  # $1 = output name; the app's lines since the last logcat -c, plus the crash buffer
  local pid
  pid="$(a shell pidof "$PKG" | tr -d '\r' || true)"  # no process (the app handed off and exited)
  if [ -n "$pid" ]; then a logcat -d --pid="$pid" | tr -d '\r' > "$OUT/$1.logcat.txt"; else a logcat -d | tr -d '\r' | grep -F "$PKG" > "$OUT/$1.logcat.txt" || true; fi
  a logcat -d -b crash | tr -d '\r' > "$OUT/$1.crash.txt"
}

# Stops the web head service the way a person does: a tap on its notification closes all heads.
close_all_heads() {
  a shell cmd statusbar expand-notifications >/dev/null 2>&1 || true
  sleep 2
  tap_text "Tap to close all" || true
  sleep 3
  a shell cmd statusbar collapse >/dev/null 2>&1 || true
  sleep 1
}

# The browsing mode screen, opened through the main activity; picks a mode by its title.
choose_mode() {
  dismiss_anr
  a shell am start -W -n "$PKG/$MAIN" -f 0x24000000 --es "$DESTINATION" BrowsingMode >/dev/null
  sleep 2
  tap_text "$1" || fail "no \"$1\" row on the browsing mode screen"
  sleep 2
}

# Three-button navigation while swiping: the gesture Back zone at the screen edge takes swipes
# that start on a head resting there. Restores the navigation mode the device had.
NAV_BEFORE=""
nav_three_button() {
  NAV_BEFORE="$(a shell cmd overlay list | tr -d '\r' | awk '/\[x\] com.android.internal.systemui.navbar/ { print $2 }' | head -1)"
  a shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton >/dev/null
  sleep 2
}
nav_restore() {
  [ -n "$NAV_BEFORE" ] && a shell cmd overlay enable-exclusive --category "$NAV_BEFORE" >/dev/null || true
}

# The lines of the app's notifications that Android posted as bubbles, from a saved
# `dumpsys notification --noredact` output ($1). Newer Android names the flags
# (flags=...BUBBLE); older releases print them as hex (flags=0x1100), where the bubble flag is
# the bit 0x1000.
bubble_flag_lines() {
  local line flags
  grep -F "pkg=$PKG" "$1" | while IFS= read -r line; do
    if [[ "$line" =~ flags=([^[:space:]]*BUBBLE) ]]; then
      echo "$line"
    elif [[ "$line" =~ flags=(0x[0-9a-fA-F]+) ]]; then
      flags="${BASH_REMATCH[1]}"
      if (( flags & 0x1000 )); then echo "$line"; fi
    fi
  done
}

# Taps the node with text $1 as soon as it shows: tries every 2 s, $2 times (15 by default).
wait_tap_text() {
  local _
  for _ in $(seq 1 "${2:-15}"); do
    tap_text "$1" && return 0
    sleep 2
  done
  return 1
}

# The stored value of the setting $1, as the debug build's store dump reads it; the whole dump
# is kept as $OUT/$2.
stored_setting() {
  local finished=""
  # An old dump must not stand in for this one.
  a shell run-as "$PKG" rm -f files/debug-dump/settings.tsv
  a logcat -c
  a shell am broadcast -n "$PKG/arun.com.chromer.debug.StoreDumpReceiver" >/dev/null
  for _ in $(seq 1 40); do
    if a logcat -d -s StoreDump:I | grep "done" >/dev/null; then finished=1; break; fi
    sleep 0.5
  done
  [ -n "$finished" ] || fail "the debug build's store dump did not finish (is the debug build installed?)"
  a exec-out run-as "$PKG" cat files/debug-dump/settings.tsv | tr -d '\r' > "$OUT/$2"
  awk -F'\t' -v k="$1" '$1 == k { print $3 }' "$OUT/$2"
}

# Starts the app from the settings file $1, as a settings file restored from a backup of an
# older release arrives: clears the app's data, writes the file while the app is stopped (the
# next start imports it into the settings store), then allows notifications again.
seed_settings() {
  local prefs="shared_prefs/${PKG}_preferences.xml"
  a shell am force-stop "$PKG"
  a shell pm clear "$PKG" >/dev/null
  a shell run-as "$PKG" mkdir -p shared_prefs
  a exec-in run-as "$PKG" sh -c "cat > $prefs" < "$1"
  a shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
}

# Chrome reads its command line from /data/local/tmp only while it is the debug app; these flags
# skip its first-run screen, which otherwise covers the tab a link opens. A check that calls it
# calls chrome_restore on exit.
CHROME_CHANGED="${CHROME_CHANGED:-}"
CHROME_DEBUG_BEFORE="${CHROME_DEBUG_BEFORE:-}"
chrome_without_first_run() {
  a shell pm list packages com.android.chrome | grep -q "package:com.android.chrome" || return 0
  CHROME_DEBUG_BEFORE="$(a shell settings get global debug_app | tr -d '\r')"
  CHROME_CHANGED=1
  a shell am set-debug-app --persistent com.android.chrome >/dev/null
  a shell "echo 'chrome --disable-fre --no-default-browser-check --no-first-run' > /data/local/tmp/chrome-command-line"
  a shell am force-stop com.android.chrome
  log "Chrome first-run screen off for this run"
}

# Puts back Chrome's command line and the debug app that chrome_without_first_run changed.
chrome_restore() {
  [ -n "$CHROME_CHANGED" ] || return 0
  a shell rm -f /data/local/tmp/chrome-command-line >/dev/null 2>&1 || true
  if [ -n "$CHROME_DEBUG_BEFORE" ] && [ "$CHROME_DEBUG_BEFORE" != "null" ]; then
    a shell am set-debug-app --persistent "$CHROME_DEBUG_BEFORE" >/dev/null 2>&1 || true
  else
    a shell am clear-debug-app >/dev/null 2>&1 || true
  fi
}
