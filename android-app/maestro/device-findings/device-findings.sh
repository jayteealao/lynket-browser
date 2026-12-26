#!/usr/bin/env bash
# Device checks of seven faults that only a running phone can show. Each mode runs one scenario on
# the build before the fixes (APK_BEFORE) and on the build after them (APK_AFTER), each when set,
# and writes <mode>-before.txt and <mode>-after.txt: the Android version, the conditions tried,
# PASS or FAIL with its reason, and the tail of the app's log. A FAIL of the before run is the
# fault shown on that build; the script exits 1 only when the after run fails (2 on a usage error).
#
#   back-swipe      web heads mode, one link: with the head resting on the right edge, then on the
#                   left, a back swipe from that edge through the head's centre (gesture
#                   navigation). PASS when the head is still there, no page opened and no trash
#                   shows.
#   chooser-source  no default browser, the app colour based on the app; Settings in front, a link
#                   opened through the system's "Open with" dialog, Lynket picked once. PASS when
#                   the app logs Settings as the link source. The package of the dialog is noted.
#   resize          Web View mode, a tall page that counts its window resize events in its title:
#                   ten slow swipes up, ten down and one to the end. PASS when the layout viewport
#                   changed size at most RESIZE_LIMIT times (one per rest of the top bar); resize
#                   events that only change the visual viewport are logged apart. Then the end of
#                   the long page must be on screen and stay there after the bars rest, and a page
#                   that cannot scroll must end inside the web view, on screen.
#   undo            three History rows; the second swiped away, Undo, 5 s, a rotation, 3 s. PASS
#                   when the row shows after both waits and the history store still holds it.
#   voice           the stub recogniser of the debug build (opaque, then translucent), each case
#                   from a fresh install with no open tab; a Custom Tab, New tab, the mic
#                   (voice.yaml). PASS when the recognised address opens with each case run.
#   close-motion    Settings in front, a link in a Custom Tab (Slide Right), Back at a tenfold
#                   animation scale with frames taken on the device; close-frames.py FAILs when a
#                   frame is nearly all the dark window of the hand-off screen.
#   retry-bars      Web View mode, the tall page scrolled until both bars hide, its "Fail" link to a
#                   port with no server, the server started, Retry. PASS when the bottom bar shows
#                   on the short page that loads.
#
# Every mode reinstalls the app (its data on that device is cleared) and puts back the system
# settings it changed (navigation mode, rotation, animation scale, browser role, stub state).
#
# Usage: maestro/device-findings/device-findings.sh <serial> <evidence-dir> <mode>   (from android-app/)
# Env: APK_BEFORE, APK_AFTER (at least one), RESIZE_LIMIT (default 6), VOICE_STUBS (the voice
# cases: VoiceStubActivity and/or VoiceStubTranslucent; default both).
set -uo pipefail

USAGE="usage: device-findings.sh <serial> <evidence-dir> <back-swipe|chooser-source|resize|undo|voice|close-motion|retry-bars>"
SERIAL="${1:?$USAGE}"
OUT="${2:?$USAGE}"
MODE="${3:?$USAGE}"
case "$MODE" in back-swipe|chooser-source|resize|undo|voice|close-motion|retry-bars) ;; *) echo "$USAGE" >&2; exit 2 ;; esac
[ -n "${APK_BEFORE:-}${APK_AFTER:-}" ] || { echo "set APK_BEFORE and/or APK_AFTER" >&2; exit 2; }
source "$(dirname "$0")/../webheads/lib.sh"
DF_HERE="$(hostpath "$(cd "$(dirname "$0")" && pwd)")"
FIXTURES="$DF_HERE/fixtures"
mkdir -p "$OUT"
OUT="$(hostpath "$(cd "$OUT" && pwd)")"
RESIZE_LIMIT="${RESIZE_LIMIT:-6}"
HISTORY=arun.com.chromer.history.HistoryActivity
VARIANT=""
RESULT=""
REASON=""
CONDITIONS=()

# ---------------------------------------------------------------------------------------------
# Restoring what a mode changed

SERVER_PIDS=()
REVERSED=()
NAV_GESTURE_BEFORE=""
ROTATION_BEFORE=""
AUTO_ROTATE_BEFORE=""
SCALE_BEFORE=""
ROLE_BEFORE=""
ROLE_CHANGED=""
CHROME_OFF=""
NIGHT_BEFORE=""
VOICE_OFF=""

restore_all() {
  local pid port
  for pid in "${SERVER_PIDS[@]}"; do kill "$pid" >/dev/null 2>&1 || true; done
  SERVER_PIDS=()
  for port in "${REVERSED[@]}"; do a reverse --remove "tcp:$port" >/dev/null 2>&1 || true; done
  REVERSED=()
  if [ -n "$NAV_GESTURE_BEFORE" ]; then
    a shell cmd overlay enable-exclusive --category "$NAV_GESTURE_BEFORE" >/dev/null 2>&1 || true
    NAV_GESTURE_BEFORE=""
  fi
  if [ -n "$ROTATION_BEFORE" ]; then
    a shell settings put system user_rotation "$ROTATION_BEFORE" >/dev/null 2>&1 || true
    a shell settings put system accelerometer_rotation "$AUTO_ROTATE_BEFORE" >/dev/null 2>&1 || true
    ROTATION_BEFORE=""
  fi
  if [ -n "$SCALE_BEFORE" ]; then
    a shell settings put global transition_animation_scale "$SCALE_BEFORE" >/dev/null 2>&1 || true
    a shell settings put global window_animation_scale "$SCALE_BEFORE" >/dev/null 2>&1 || true
    SCALE_BEFORE=""
  fi
  if [ -n "$NIGHT_BEFORE" ]; then
    a shell cmd uimode night "$NIGHT_BEFORE" >/dev/null 2>&1 || true
    NIGHT_BEFORE=""
  fi
  if [ -n "$CHROME_OFF" ]; then
    a shell pm enable com.android.chrome >/dev/null 2>&1 || true
    CHROME_OFF=""
  fi
  if [ -n "$ROLE_CHANGED" ]; then
    local holder
    for holder in $ROLE_BEFORE; do a shell cmd role add-role-holder android.app.role.BROWSER "$holder" >/dev/null 2>&1 || true; done
    ROLE_CHANGED=""
  fi
  stub_switch off
  local pkg
  for pkg in $VOICE_OFF; do a shell pm enable "$pkg" >/dev/null 2>&1 || true; done
  VOICE_OFF=""
  chrome_restore
  a shell input keyevent KEYCODE_HOME >/dev/null 2>&1 || true
}
trap restore_all EXIT

# ---------------------------------------------------------------------------------------------
# Helpers

# The stub recognisers of the debug build: opaque, translucent or off. The app switches its own
# components (Android 14 and later refuse `pm enable` from the shell).
stub_switch() {
  a shell am broadcast -n "$PKG/arun.com.chromer.debug.VoiceStubSwitchReceiver" --es stub "$1" >/dev/null 2>&1 || true
}

ui_dump() {
  local i
  for i in 1 2 3 4 5; do
    a shell rm -f /sdcard/df-ui.xml
    timeout 30 adb -s "$SERIAL" shell uiautomator dump /sdcard/df-ui.xml >/dev/null 2>&1 || true
    a shell ls /sdcard/df-ui.xml >/dev/null 2>&1 && { a exec-out cat /sdcard/df-ui.xml | tr -d '\r'; return 0; }
    sleep 1
  done
}
# Bounds "L T R B" of the first node whose dump line holds the fragment $1; empty if none.
bounds_of() {
  ui_dump | tr '>' '\n' | rg -F -- "$1" | head -1 |
    sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/' | awk 'NF == 4'
}
centre_of() { bounds_of "$1" | awk '{ print int(($1 + $3) / 2), int(($2 + $4) / 2) }'; }
tap_on() {  # $1 = dump fragment; tries for about 30 s
  local xy _
  for _ in $(seq 1 15); do
    xy="$(centre_of "$1")"
    if [ -n "$xy" ]; then
      # shellcheck disable=SC2086
      a shell input tap $xy
      return 0
    fi
    dismiss_anr
    sleep 2
  done
  return 1
}
wait_for() {  # $1 = dump fragment, $2 = tries (2 s apart)
  local _
  for _ in $(seq 1 "${2:-20}"); do
    ui_dump | rg -qF -- "$1" && return 0
    dismiss_anr
    sleep 2
  done
  return 1
}
# The activity in front; Android 11 names it mResumedActivity, later releases topResumedActivity.
top_activity() {
  a shell dumpsys activity activities | tr -d '\r' | awk '!done && /topResumedActivity|mResumedActivity/ { for (i = 1; i <= NF; i++) if ($i ~ /\//) { print $i; done = 1; break } }'
}
# The overlay windows of the app as lib.sh reads them, also on Android 11, whose dump writes the
# window frame as mFrame=[l,t][r,b] (later releases: frame=[l,t][r,b]).
overlay_windows() {
  a shell dumpsys window windows | tr -d '\r' | awk -v pkg="$PKG" '
    /^  Window #/ { if (keep) print t, f; keep = 0; t = 1; f = ""; inwin = ($0 ~ ("u0 " pkg "}")) ; next }
    inwin && /ty=APPLICATION_OVERLAY/ { keep = 1 }
    inwin && /NOT_TOUCHABLE/ { t = 0 }
    inwin && f == "" && match($0, / (m)?[Ff]rame=\[-?[0-9]+,-?[0-9]+\]\[-?[0-9]+,-?[0-9]+\]/) {
      s = substr($0, RSTART, RLENGTH); sub(/^ (m)?[Ff]rame=/, "", s); gsub(/[\[\]]/, " ", s); gsub(/,/, " ", s); f = s
    }
    END { if (keep) print t, f }'
}
cli_shot() { android screen capture --device="$SERIAL" --output="$OUT/$1.png" >/dev/null 2>&1 || shot "$1"; }
cond() { CONDITIONS+=("$*"); log "condition: $*"; }
verdict() {  # $1 = PASS or FAIL, $2 = reason
  RESULT="$1"
  REASON="$2"
  log "$MODE $VARIANT: $1 ($2)"
}

# A settings file the next start imports (fresh install): the intro passed, Custom Tabs, plus the
# name=value booleans given.
seed_prefs() {
  local file="$OUT/$MODE-$VARIANT-prefs.xml" kv
  {
    echo "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>"
    echo "<map>"
    echo "    <boolean name=\"firstrun_3\" value=\"false\" />"
    for kv in "$@"; do echo "    <boolean name=\"${kv%%=*}\" value=\"${kv#*=}\" />"; done
    echo "</map>"
  } > "$file"
  seed_settings "$file"
  a shell am start -W -n "$PKG/$MAIN" >/dev/null
  sleep 4
  a shell input keyevent KEYCODE_HOME
  sleep 1
}

install_variant() {  # $1 = APK
  a shell am force-stop "$PKG" >/dev/null 2>&1 || true
  a uninstall "$PKG" >/dev/null 2>&1 || true
  if ! android install --device="$SERIAL" "$1" > "$OUT/$MODE-$VARIANT-install.txt" 2>&1; then
    a install "$1" | tr -d '\r' | tail -1 | rg -q '^Success' || return 1
  fi
  a shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
}

# Serves the fixtures on $1 (a free port when empty) and reverses the port; prints the port.
serve() {
  local port="${1:-}"
  [ -n "$port" ] || port="$(python -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')"
  python -m http.server "$port" --bind 127.0.0.1 --directory "$FIXTURES" > "$OUT/server-$port.log" 2>&1 &
  SERVER_PIDS+=($!)
  reverse_port "$port"
  local _
  for _ in $(seq 1 20); do
    python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:$port/short.html')" 2>/dev/null && break
    sleep 0.5
  done
  echo "$port"
}
reverse_port() { a reverse "tcp:$1" "tcp:$1" >/dev/null; REVERSED+=("$1"); }

# Web View mode for links: Slide over (a link opens in a window, not a head) and "Use Web View".
webview_seed() {
  seed_prefs webhead_enabled_pref=false native_bubbles_preference=false use_webview_pref=true
  local now attempt w h _
  now="$(stored_setting use_webview_pref "$MODE-$VARIANT-settings.tsv")"
  # An older settings file does not carry the provider choice: pick "Use Web View" on the provider
  # screen, as a person does.
  for attempt in 1 2 3; do
    [ "$now" = true ] && break
    a shell am start -W -n "$PKG/$MAIN" -f 0x24000000 --es "$DESTINATION" ProviderSelection >/dev/null
    sleep 3
    read -r w h < <(screen_size)
    for _ in $(seq 1 8); do
      ui_dump | rg -qF 'resource-id="provider-webview"' && break
      a shell input swipe $((w / 2)) $((h * 3 / 4)) $((w / 2)) $((h / 3)) 300
      sleep 1
    done
    tap_on 'resource-id="provider-webview"' || true
    wait_for 'text="Are you sure?"' 3 || true
    tap_on 'text="OK"' || tap_on 'text="Yes"' || true
    sleep 2
    a shell input keyevent KEYCODE_HOME
    now="$(stored_setting use_webview_pref "$MODE-$VARIANT-settings.tsv")"
  done
  cond "Web View mode (use_webview_pref=$now), Slide over"
  [ "$now" = true ]
}
page_title() { ui_dump | tr '>' '\n' | rg -F 'resource-id="webview-title"' | head -1 | sed -E 's/.* text="([^"]*)".*/\1/'; }
wait_title() {  # $1 = regex the title must match; prints the title
  local t _
  for _ in $(seq 1 30); do
    t="$(page_title)"
    if printf '%s' "$t" | rg -q -- "$1"; then echo "$t"; return 0; fi
    dismiss_anr
    sleep 2
  done
  echo "$t"
  return 1
}
# Slow swipes over the middle of the screen: $1 = up (the page scrolls down) or down, $2 = count.
swipes() {
  local w h i
  read -r w h < <(screen_size)
  for i in $(seq 1 "$2"); do
    if [ "$1" = up ]; then a shell input swipe $((w / 2)) $((h * 2 / 3)) $((w / 2)) $((h / 3)) 900
    else a shell input swipe $((w / 2)) $((h / 3)) $((w / 2)) $((h * 2 / 3)) 900; fi
    sleep 1
  done
}
# The bottom bar's top edge, or empty when it is not on screen.
bottom_bar_top() {
  local b w h
  read -r w h < <(screen_size)
  b="$(bounds_of 'resource-id="browsing-bottom-bar"')"
  [ -n "$b" ] || return 0
  # shellcheck disable=SC2086
  set -- $b
  [ "$4" -gt "$2" ] && [ "$2" -lt $((h - 10)) ] && echo "$2"
}

# ---------------------------------------------------------------------------------------------
# Modes

mode_back_swipe() {
  local before_n after_n top_before top_after xy x y w h edge failures="" l_before l_after back_fired=0
  seed_prefs webhead_enabled_pref=true native_bubbles_preference=false
  a shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow
  NAV_GESTURE_BEFORE="$(a shell cmd overlay list | tr -d '\r' | awk '/\[x\] com.android.internal.systemui.navbar/ { print $2 }' | head -1)"
  a shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural >/dev/null
  sleep 3
  cond "gesture navigation (was ${NAV_GESTURE_BEFORE:-unknown}); web heads mode; one link; a Settings page in front, so a back gesture that fires shows by closing it"
  a logcat -c
  open_link "https://example.com/?df=back-swipe"
  sleep 6
  read -r w h < <(screen_size)
  for edge in right left; do
    a shell input keyevent KEYCODE_HOME
    sleep 2
    xy="$(head_centre)"
    [ -n "$xy" ] || { failures="$failures; no head on screen before the $edge swipe"; continue; }
    read -r x y <<< "$xy"
    # Drag the head to the other wall, slowly, so it rests there. The drag starts on the head's
    # inner side, outside the back gesture zone at the screen edge.
    if [ "$edge" = left ] && [ "$x" -gt $((w / 2)) ]; then
      a shell input swipe $((w - 80)) "$y" 20 "$y" 1500
      sleep 3
    elif [ "$edge" = right ] && [ "$x" -lt $((w / 2)) ]; then
      a shell input swipe 80 "$y" $((w - 20)) "$y" 1500
      sleep 3
    fi
    a shell am start -W -a android.settings.DISPLAY_SETTINGS >/dev/null
    sleep 3
    xy="$(head_centre)"; read -r x y <<< "$xy"
    overlay_windows > "$OUT/back-swipe-$VARIANT-$edge-windows-before.txt"
    before_n="$(awk '$1 == 1' "$OUT/back-swipe-$VARIANT-$edge-windows-before.txt" | wc -l)"
    l_before="$(awk '$1 == 1 { print $2; exit }' "$OUT/back-swipe-$VARIANT-$edge-windows-before.txt")"
    top_before="$(top_activity)"
    cli_shot "back-swipe-$VARIANT-$edge-before"
    # A back swipe from the very edge, through the head's centre, a third of the width inwards.
    if [ "$edge" = right ]; then a shell input swipe $((w - 2)) "$y" $((w * 2 / 3)) "$y" 250
    else a shell input swipe 2 "$y" $((w / 3)) "$y" 250; fi
    sleep 4
    overlay_windows > "$OUT/back-swipe-$VARIANT-$edge-windows-after.txt"
    after_n="$(awk '$1 == 1' "$OUT/back-swipe-$VARIANT-$edge-windows-after.txt" | wc -l)"
    l_after="$(awk '$1 == 1 { print $2; exit }' "$OUT/back-swipe-$VARIANT-$edge-windows-after.txt")"
    top_after="$(top_activity)"
    cli_shot "back-swipe-$VARIANT-$edge-after"
    log "$edge edge: head at $x,$y (left side $l_before -> ${l_after:-none}); touchable overlay windows $before_n -> $after_n; front $top_before -> $top_after"
    case "$top_after" in
      *"$PKG"*|*com.android.chrome*) failures="$failures; $edge: $top_after came to the front (a page opened)" ;;
    esac
    if [ "$top_after" != "$top_before" ]; then back_fired=$((back_fired + 1)); log "$edge: the back gesture fired (the Settings page closed)"
    else log "$edge: the back gesture did not fire"; fi
    [ "$after_n" -ge 1 ] || failures="$failures; $edge: the head is gone"
    if [ -n "$l_after" ] && [ -n "$l_before" ] && [ $(( l_after - l_before )) -gt 100 -o $(( l_before - l_after )) -gt 100 ]; then
      failures="$failures; $edge: the head moved from x $l_before to $l_after (flung or dragged by the back swipe)"
    fi
    [ "$(wc -l < "$OUT/back-swipe-$VARIANT-$edge-windows-after.txt")" -le "$(wc -l < "$OUT/back-swipe-$VARIANT-$edge-windows-before.txt")" ] \
      || failures="$failures; $edge: more overlay windows after the swipe (the trash shows)"
  done
  close_all_heads
  cond "the back gesture fired on $back_fired of 2 edges"
  if [ -n "$failures" ]; then verdict FAIL "${failures#; }"
  elif [ "$back_fired" -lt 2 ]; then verdict FAIL "the back gesture fired on only $back_fired of 2 edges, so the run shows nothing about it"
  else verdict PASS "the back gesture fired on both edges; the head stayed where it rested, nothing opened, no trash"; fi
}

mode_chooser_source() {
  local dialog seen
  seed_prefs webhead_enabled_pref=false native_bubbles_preference=false toolbar_color_pref=true dynamic_color=true dynamic_color_app=true dynamic_color_web=false
  a shell appops set "$PKG" GET_USAGE_STATS allow
  ROLE_BEFORE="$(a shell cmd role get-role-holders android.app.role.BROWSER | tr -d '\r')"
  ROLE_CHANGED=1
  # The browser role falls back to Chrome while Chrome is enabled, and then a link never shows the
  # system's dialog; Chrome is turned off for the run (on again on exit, with the role).
  CHROME_OFF=1
  a shell pm disable-user --user 0 com.android.chrome >/dev/null 2>&1 || true
  a shell cmd role clear-role-holders android.app.role.BROWSER >/dev/null 2>&1 || true
  sleep 2
  cond "no default browser (was: ${ROLE_BEFORE:-none}; Chrome turned off for the run); usage access; app colour based on the app; Settings in front"
  a shell am start -W -a android.settings.SETTINGS >/dev/null
  sleep 3
  a logcat -c
  # The app reads the usage events of the last 10 s when the link arrives, so the dialog is
  # answered at the pace of a person: one look at the dialog, then the two taps.
  a shell "am start -a android.intent.action.VIEW -d 'https://example.com/?df=chooser'" >/dev/null
  sleep 2
  ui_dump > "$OUT/chooser-source-$VARIANT-dialog.xml"
  local pick once
  pick="$(tr '>' '\n' < "$OUT/chooser-source-$VARIANT-dialog.xml" | rg -F 'text="Lynket' | head -1 |
    sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/' | awk 'NF == 4 { print int(($1 + $3) / 2), int(($2 + $4) / 2) }')"
  once="$(tr '>' '\n' < "$OUT/chooser-source-$VARIANT-dialog.xml" | rg -i 'text="Just once"' | head -1 |
    sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/' | awk 'NF == 4 { print int(($1 + $3) / 2), int(($2 + $4) / 2) }')"
  dialog="$(top_activity)"
  cond "the link dialog: $dialog"
  if [ -n "$pick" ]; then
    # shellcheck disable=SC2086
    a shell input tap $pick
    sleep 0.5
  elif ! rg -qF 'text="Open with Lynket' "$OUT/chooser-source-$VARIANT-dialog.xml"; then
    # With one suggested app, the dialog names it in its title ("Open with Lynket Dev") and
    # "Just once" opens it. No dialog at all (Lynket the only browser): the link went straight in.
    cli_shot "chooser-source-$VARIANT-dialog"
    log "Open with: no dialog with Lynket ($dialog)"
    once=""
  fi
  # shellcheck disable=SC2086
  [ -n "$once" ] && a shell input tap $once
  sleep 6
  a logcat -d | tr -d '\r' > "$OUT/chooser-source-$VARIANT.logcat.txt"
  seen="$(rg -o 'Link source: [^ ]*' "$OUT/chooser-source-$VARIANT.logcat.txt" | tail -1)"
  seen="${seen#Link source: }"
  log "Open with: the app logged the link source ${seen:-(none)}"
  local open_with="$seen"
  # The system chooser, as an app opens it with Intent.createChooser: the debug build's probe
  # sends the link (its own package is never a link source), with Settings in front before it.
  a shell am force-stop "$PKG"
  a shell input keyevent KEYCODE_HOME
  a shell am start -W -a android.settings.SETTINGS >/dev/null
  sleep 3
  a logcat -c
  a shell am start -n "$PKG/arun.com.chromer.debug.ChooserProbeActivity" -d "https://example.com/?df=chooser-probe" >/dev/null
  sleep 4
  local chooser; chooser="$(top_activity)"
  ui_dump > "$OUT/chooser-source-$VARIANT-chooser.xml"
  cli_shot "chooser-source-$VARIANT-chooser"
  cond "the system chooser: $chooser"
  pick="$(tr '>' '\n' < "$OUT/chooser-source-$VARIANT-chooser.xml" | rg -F 'text="Lynket' | head -1 |
    sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/' | awk 'NF == 4 { print int(($1 + $3) / 2), int(($2 + $4) / 2) }')"
  local via=""
  if [ -n "$pick" ] || [ "${chooser%%/*}" = "$PKG" ]; then
    # shellcheck disable=SC2086
    [ -n "$pick" ] && a shell input tap $pick
    # With one target (Android 14 leaves the sending app's own package out), the chooser shows no
    # screen and hands the link straight over: the source is logged, but the run shows nothing
    # about the chooser, so it is not counted.
    [ -n "$pick" ] || log "system chooser: no screen; the link went straight to the app ($chooser)"
    # A cold start of the app on a busy emulator can take a while: wait for the line, up to 20 s.
    local _
    for _ in $(seq 1 20); do
      a logcat -d | tr -d '\r' > "$OUT/chooser-source-$VARIANT-chooser.logcat.txt"
      rg -q 'Link source' "$OUT/chooser-source-$VARIANT-chooser.logcat.txt" && break
      sleep 1
    done
    via="$(rg -o 'Link source: [^ ]*' "$OUT/chooser-source-$VARIANT-chooser.logcat.txt" | tail -1)"
    via="${via#Link source: }"
    log "system chooser: the app logged the link source ${via:-(none)}"
    # What Android recorded: the usage events of the last minute, so a reader sees whether the
    # chooser itself shows up between Settings and the app.
    a shell dumpsys usagestats | tr -d '\r' | rg 'type=ACTIVITY_(RESUMED|PAUSED|STOPPED)' | tail -40 > "$OUT/chooser-source-$VARIANT-usage-events.txt" || true
    log "usage events: $(rg -c 'intentresolver' "$OUT/chooser-source-$VARIANT-usage-events.txt" 2>/dev/null || echo 0) of the chooser's package in the last $(wc -l < "$OUT/chooser-source-$VARIANT-usage-events.txt") events"
  else
    log "system chooser: no Lynket target in the chooser"
  fi
  local failures=""
  [ -z "$open_with" ] || [ "$open_with" = com.android.settings ] || failures="$failures; Open with ($dialog): $open_with taken as the source"
  [ -z "$pick" ] || [ -z "$via" ] || [ "$via" = com.android.settings ] || failures="$failures; system chooser ($chooser): $via taken as the source"
  if [ -n "$failures" ]; then verdict FAIL "${failures#; }"
  elif [ -z "$pick" ]; then verdict FAIL "not run: the system chooser showed no screen to pick Lynket in (source ${via:-not logged}; Open with: ${open_with:-not reached})"
  elif [ -z "$via" ]; then verdict FAIL "not run: the link did not reach the app through the system chooser (Open with: ${open_with:-not reached})"
  else verdict PASS "Settings was the link source past the Open with dialog (${open_with:-not reached}) and the system chooser (${via:-not reached})"; fi
}

mode_resize() {
  local port t n reach before_reach
  webview_seed || { verdict FAIL "Web View mode did not turn on"; return; }
  port="$(serve)"
  chrome_without_first_run
  open_link "http://localhost:$port/resize-log.html"
  t="$(wait_title '^resizes [0-9]+ h [0-9]+')" || { verdict FAIL "the resize page did not load (title: $t)"; return; }
  sleep 3
  t="$(page_title)"
  log "loaded: $t"
  cli_shot "resize-$VARIANT-loaded"
  local start="${t#resizes }"; start="${start%% *}"
  swipes up 10
  swipes down 10
  swipes up 1
  sleep 3
  # The bar with the title is hidden now: the page's own line fixed on screen holds the count.
  t="$(ui_dump | tr '>' '\n' | rg -o 'text="resizes [0-9]+ h [0-9]+[^"]*"' | head -1 | sed -E 's/text="([^"]*)"/\1/')"
  # Each entry: width x height of the layout viewport / height of the visual viewport, in css px.
  local trace="${t#* seq }"
  log "window size after each resize event (width x layout height / visual height, css px): $trace"
  t="${t%% seq *}"
  cli_shot "resize-$VARIANT-end"
  n="${t#resizes }"; n="${n%% *}"
  n=$((n - start))
  # The page is laid out again only when the layout viewport changes size. Android's web view also
  # fires a resize event when only the visible part changes (the visual viewport, while the bar
  # moves over the page), which lays nothing out; those events are counted apart.
  local relayouts
  relayouts="$(printf '%s\n' "$trace" | tr ',' '\n' | sed 's#/.*##' | awk 'NF { if (NR > 1 && $0 != prev) c++; prev = $0 } END { print c + 0 }')"
  cond "Web View, a 6000 px page, 10 slow swipes up, 10 down, 1 up; screen $(screen_size)"
  log "resize events during the swipes: $n, of which the layout viewport changed size $relayouts times (title at the end: $t)"
  # The end of a long page: scrolled to the end, its last line is on screen above the bottom bar,
  # and stays there after the bars come to rest.
  local endv1 endv2
  local w h _
  read -r w h < <(screen_size)
  # Quick flings to the end of the page (slow swipes move it about 300 css px each).
  for _ in $(seq 1 25); do a shell input swipe $((w / 2)) $((h * 3 / 4)) $((w / 2)) $((h / 4)) 80; done
  sleep 2
  endv1="$(end_visible)"
  sleep 3
  endv2="$(end_visible)"
  cli_shot "resize-$VARIANT-end-of-page"
  log "the last line of the long page at its end: $endv1; after the bars rest: $endv2"
  echo "$endv1 $endv2" > "$OUT/resize-$VARIANT-end.txt"
  # Reach: a page that cannot scroll, with a notice fixed to its bottom.
  a shell input keyevent KEYCODE_BACK
  sleep 2
  open_link "http://localhost:$port/fixed-bottom.html"
  wait_title '^Bottom bar page$' >/dev/null || log "the bottom notice page did not load"
  sleep 2
  cli_shot "resize-$VARIANT-fixed-bottom"
  ui_dump > "$OUT/resize-$VARIANT-fixed-bottom.xml"
  # In the page's own view: the notice ends inside the web view and on screen. (Whether the app's
  # bottom bar covers it is noted too; it does on both builds, the bar lies over the page's end.)
  local notice web covered=no
  notice="$(bounds_of 'resource-id="notice"')"
  web="$(bounds_of 'class="android.webkit.WebView"')"
  local bar; bar="$(bottom_bar_top)"
  reach=no
  if [ -n "$notice" ] && [ -n "$web" ]; then
    # shellcheck disable=SC2086
    set -- $notice $web
    [ "$4" -le "$8" ] && [ "$4" -le "$(screen_size | awk '{ print $2 }')" ] && reach=yes
    [ -n "$bar" ] && [ "$4" -gt "$bar" ] && covered=yes
  fi
  echo "$reach" > "$OUT/resize-$VARIANT-reach.txt"
  log "the notice fixed to the bottom of a page that cannot scroll ends inside the web view, on screen: $reach (notice $notice, web view $web; under the app's bottom bar: $covered)"
  before_reach="$(cat "$OUT/resize-before-reach.txt" 2>/dev/null || echo unknown)"
  if [ "$relayouts" -gt "$RESIZE_LIMIT" ]; then verdict FAIL "the page was laid out at a new size $relayouts times while the bar moved (limit $RESIZE_LIMIT; $n resize events)"; return; fi
  if [ "$endv1 $endv2" != "yes yes" ]; then verdict FAIL "the last line of a long page is not on screen at its end ($endv1, then $endv2)"; return; fi
  if [ "$reach" != yes ]; then verdict FAIL "the bottom of a page that cannot scroll is outside the web view or the screen"; return; fi
  verdict PASS "the page was laid out at a new size $relayouts times while the bar moved (limit $RESIZE_LIMIT; $n resize events in all); the end of a long page stays on screen; a page that cannot scroll ends inside the web view (before: $before_reach)"
}

# Whether the long page's last line ("End of page") is on screen and above the app's bottom bar.
end_visible() {
  local b bar h
  b="$(bounds_of 'text="End of page"')"
  [ -n "$b" ] || { echo no; return; }
  bar="$(bottom_bar_top)"
  h="$(screen_size | awk '{ print $2 }')"
  # shellcheck disable=SC2086
  set -- $b
  if [ "$4" -le "${bar:-$h}" ] && [ "$2" -ge 0 ] && [ "$4" -gt "$2" ]; then echo yes; else echo no; fi
}

three_rows_sql() {  # $1 = now in ms
  local i
  for i in 1 2 3; do
    echo "INSERT INTO history (url, title, amp_url, bookmarked, created_at, visit_count) VALUES ('https://example.com/device-row-$i', 'Device row $i', NULL, 0, $(($1 - i * 600000)), 1);"
  done
}
# Writes the rows of three_rows_sql into the app's history database (as history-tabs-check.sh does).
seed_three_rows() {
  local tmp now f _
  tmp="$(hostpath "$(mktemp -d)")"
  a shell am start -W -n "$PKG/$HISTORY" >/dev/null
  for _ in $(seq 1 45); do
    rm -f "$tmp"/chromer.db*
    a exec-out run-as "$PKG" sh -c "cat databases/chromer.db 2>/dev/null" > "$tmp/chromer.db" || true
    [ -s "$tmp/chromer.db" ] && [ "$(sqlite3 "$tmp/chromer.db" "select count(*) from sqlite_master where name = 'history';" 2>/dev/null | tr -d '\r')" = 1 ] && break
    sleep 2
  done
  sleep 3
  a shell am force-stop "$PKG"
  rm -f "$tmp"/chromer.db*
  for f in chromer.db chromer.db-wal chromer.db-shm; do
    a exec-out run-as "$PKG" sh -c "cat databases/$f 2>/dev/null" > "$tmp/$f" || true
    [ -s "$tmp/$f" ] || rm -f "$tmp/$f"
  done
  [ -f "$tmp/chromer.db" ] || return 1
  now="$(($(date +%s) * 1000))"
  { echo "BEGIN;"; three_rows_sql "$now"; echo "COMMIT;"; echo "PRAGMA wal_checkpoint(TRUNCATE);"; echo "PRAGMA journal_mode=DELETE;"; } | sqlite3 "$tmp/chromer.db" >/dev/null
  a exec-in run-as "$PKG" sh -c "cat > databases/chromer.db" < "$tmp/chromer.db"
  a shell run-as "$PKG" rm -f databases/chromer.db-wal databases/chromer.db-shm
  rm -rf "$tmp"
}
history_holds() {  # $1 = title; the store dump of the debug build
  local _
  a shell run-as "$PKG" rm -f files/debug-dump/history.tsv
  a logcat -c
  a shell am broadcast -n "$PKG/arun.com.chromer.debug.StoreDumpReceiver" >/dev/null
  for _ in $(seq 1 30); do a logcat -d -s StoreDump:I | rg -q done && break; sleep 1; done
  a exec-out run-as "$PKG" cat files/debug-dump/history.tsv | tr -d '\r' > "$OUT/undo-$VARIANT-history.tsv"
  rg -qF "$1" "$OUT/undo-$VARIANT-history.tsv"
}

mode_undo() {
  local xy x y w h failures=""
  seed_prefs webhead_enabled_pref=false native_bubbles_preference=false
  seed_three_rows || { verdict FAIL "the history rows could not be seeded"; return; }
  ROTATION_BEFORE="$(a shell settings get system user_rotation | tr -d '\r')"
  AUTO_ROTATE_BEFORE="$(a shell settings get system accelerometer_rotation | tr -d '\r')"
  a shell settings put system accelerometer_rotation 0
  a shell settings put system user_rotation 0
  cond "three History rows; swipe the second left, Undo, 5 s, rotate to landscape, 3 s, back to portrait, 3 s"
  a shell am start -W -n "$PKG/$HISTORY" >/dev/null
  wait_for 'text="Device row 2"' 20 || { verdict FAIL "History did not show the seeded rows"; return; }
  sleep 2
  # Control: the third row removed from its menu (no swipe), then Undo, must come back; it tells a
  # row deleted again on its return apart from an Undo that does nothing.
  local control=no
  xy="$(centre_of 'text="Device row 3"')"; read -r x y <<< "$xy"
  read -r w h < <(screen_size)
  a shell input tap $((w - 60)) "$y"
  sleep 1
  tap_on 'text="Remove from history"' >/dev/null 2>&1 || log "control: no Remove from history in the row menu"
  sleep 1
  tap_on 'text="Undo"' >/dev/null 2>&1 || log "control: no Undo after the menu removal"
  wait_for 'text="Device row 3"' 4 && control=yes
  cond "control: the third row removed from its menu, then Undo; it came back: $control"
  sleep 4
  xy="$(centre_of 'text="Device row 2"')"; read -r x y <<< "$xy"
  a shell input swipe $((w * 4 / 5)) "$y" $((w / 10)) "$y" 300
  sleep 1
  tap_on 'text="Undo"' || tap_on 'text="UNDO"' || { verdict FAIL "no Undo after the swipe"; return; }
  # Whether the row came back at all, and whether a second "Removed" message shows: a row deleted
  # again on its return shows both.
  local back=no removed=0 _
  for _ in 1 2 3 4 5 6; do
    ui_dump > "$OUT/undo-$VARIANT-poll.xml"
    rg -qF 'text="Device row 2"' "$OUT/undo-$VARIANT-poll.xml" && back=yes
    rg -qi 'removed' "$OUT/undo-$VARIANT-poll.xml" && removed=$((removed + 1))
    sleep 0.5
  done
  log "the row showed again after Undo: $back; dumps with a Removed message after Undo: $removed of 6"
  sleep 2
  cli_shot "undo-$VARIANT-after-undo"
  ui_dump | rg -qF 'text="Device row 2"' || failures="$failures; the row is gone 5 s after Undo"
  a shell settings put system user_rotation 1
  sleep 3
  cli_shot "undo-$VARIANT-rotated"
  # In landscape the rows sit below the switches, off screen: turn back to portrait to look.
  a shell settings put system user_rotation 0
  sleep 3
  cli_shot "undo-$VARIANT-rotated-back"
  ui_dump | rg -qF 'text="Device row 2"' || failures="$failures; the row is gone after a turn to landscape and back"
  history_holds "device-row-2" || failures="$failures; the history store no longer holds the row"
  if [ -z "$failures" ]; then verdict PASS "the row came back and stayed, also after the rotation, and the store holds it"; else verdict FAIL "${failures#; }"; fi
}

mode_voice() {
  local stub failures="" log_name first=1
  chrome_without_first_run
  # Other recognisers on the phone (Google's speech services) are turned off for the run, so the
  # mic goes straight to the stub with no "Open with" dialog in between; on again on exit.
  local other
  for other in $(a shell pm query-activities -a android.speech.action.RECOGNIZE_SPEECH | tr -d '\r' | sed -n 's/.*packageName=//p' | sort -u); do
    [ "$other" = "$PKG" ] && continue
    a shell pm disable-user --user 0 "$other" >/dev/null 2>&1 && VOICE_OFF="$VOICE_OFF $other"
  done
  cond "other recognisers turned off for the run:${VOICE_OFF:- none}"
  # VOICE_STUBS picks the cases (default: both). Each case starts from a fresh install with no
  # open tab of the app: a tab left by the case before would be brought to front for the same
  # address instead of a new one, and its page is gone once Chrome is stopped between the cases.
  for stub in ${VOICE_STUBS:-VoiceStubActivity VoiceStubTranslucent}; do
    if [ -z "$first" ]; then
      install_variant "$VARIANT_APK" || { failures="$failures; $stub: the fresh install failed"; continue; }
    fi
    first=""
    seed_prefs webhead_enabled_pref=false native_bubbles_preference=false
    cond "$stub: a fresh install, no open tab of the app"
    if [ "$stub" = VoiceStubActivity ]; then stub_switch opaque; else stub_switch translucent; fi
    sleep 1
    a shell pm resolve-activity -a android.speech.action.RECOGNIZE_SPEECH 2>/dev/null | tr -d '\r' > "$OUT/voice-$VARIANT-$stub-resolve.txt" || true
    cond "the stub recogniser $stub answers example.org after 3 s"
    a shell am force-stop com.android.chrome
    open_link "https://example.com/?df=voice-$stub"
    sleep 8
    log_name="voice-$VARIANT-$stub"
    if maestro --device "$SERIAL" test -e OUT="$OUT" -e NAME="$log_name" "$DF_HERE/voice.yaml" > "$OUT/$log_name.maestro.txt" 2>&1; then
      log "$stub: the recognised address opened"
    else
      failures="$failures; $stub: the recognised address did not open (see $log_name.maestro.txt)"
    fi
    a shell am force-stop dev.mobile.maestro >/dev/null 2>&1 || true
    a shell am force-stop dev.mobile.maestro.test >/dev/null 2>&1 || true
    a shell input keyevent KEYCODE_HOME
    sleep 2
  done
  if [ -z "$failures" ]; then verdict PASS "New tab opened the recognised address with each recogniser run (${VOICE_STUBS:-VoiceStubActivity VoiceStubTranslucent})"; else verdict FAIL "${failures#; }"; fi
}

mode_close_motion() {
  local port display frames
  seed_prefs webhead_enabled_pref=false native_bubbles_preference=false
  # The app's own screens leave the task the link opens in; the system's light theme, so the app
  # behind (Settings) is light and a dark frame can only be a window of the hand-off.
  a shell am force-stop "$PKG"
  NIGHT_BEFORE="$(a shell cmd uimode night | tr -d '\r' | awk '{ print $NF }')"
  a shell cmd uimode night no >/dev/null
  chrome_without_first_run
  port="$(serve)"
  SCALE_BEFORE="$(a shell settings get global transition_animation_scale | tr -d '\r')"
  [ "$SCALE_BEFORE" = null ] && SCALE_BEFORE=1
  # Warm-up open: Chrome's first start draws late.
  a shell am start -W -a android.settings.SETTINGS >/dev/null
  sleep 2
  open_link "http://localhost:$port/short.html"
  sleep 10
  a shell input keyevent KEYCODE_BACK
  sleep 3
  a shell settings put global transition_animation_scale 10
  a shell settings put global window_animation_scale 10
  cond "Settings in front (light theme; was night mode ${NIGHT_BEFORE:-unknown}), a link in a Custom Tab (Slide Right, the default), Back at animation scale 10"
  a shell am start -W -a android.settings.SETTINGS >/dev/null
  sleep 3
  # The open: how long Settings shows through the hand-off window before the tab covers it.
  local t0 t1 front="" _
  t0="$(date +%s%N)"
  open_link "http://localhost:$port/short.html"
  for _ in $(seq 1 60); do
    front="$(top_activity)"
    case "$front" in *com.android.chrome*) break ;; esac
    sleep 0.2
  done
  t1="$(date +%s%N)"
  log "open: the tab was in front $(( (t1 - t0) / 1000000 )) ms after the link ($front)"
  sleep 12
  cli_shot "close-motion-$VARIANT-tab"
  display="$(a shell dumpsys SurfaceFlinger --display-id 2>/dev/null | tr -d '\r' | awk 'NR == 1 { print $2 }')"
  a shell "rm -rf /data/local/tmp/df && mkdir -p /data/local/tmp/df"
  # JPEG frames are quicker; screencap takes -j from Android 15 on, PNG before.
  local fmt="-j" ext=jpg
  [ "$(a shell getprop ro.build.version.sdk | tr -d '\r')" -ge 35 ] || { fmt="-p"; ext=png; }
  a shell "end=\$((\$(date +%s) + 9)); while [ \$(date +%s) -lt \$end ]; do screencap ${display:+-d $display} $fmt /data/local/tmp/df/\$(date +%s%N | cut -c1-13).$ext; done" &
  local cap=$!
  sleep 1
  a shell input keyevent KEYCODE_BACK
  wait "$cap" || true
  frames="$OUT/close-motion-$VARIANT-frames"
  rm -rf "$frames"
  a pull /data/local/tmp/df "$frames" >/dev/null
  a shell rm -rf /data/local/tmp/df
  cli_shot "close-motion-$VARIANT-end"
  log "front after Back: $(top_activity); $(ls "$frames" | wc -l) frames"
  local out
  if out="$(python "$DF_HERE/close-frames.py" "$frames")"; then verdict PASS "$out"; else verdict FAIL "$out"; fi
}

mode_retry_bars() {
  local port t top
  webview_seed || { verdict FAIL "Web View mode did not turn on"; return; }
  port="$(serve)"
  reverse_port 8001
  cond "Web View; the tall page scrolled until both bars hide; its Fail link to port 8001 with no server; the server started; Retry"
  open_link "http://localhost:$port/resize-log.html"
  t="$(wait_title '^resizes')" || { verdict FAIL "the tall page did not load"; return; }
  swipes up 3
  sleep 2
  top="$(bottom_bar_top)"
  cli_shot "retry-bars-$VARIANT-scrolled"
  log "bottom bar after the swipes: ${top:-hidden}"
  [ -z "$top" ] || log "the bottom bar did not hide while the page scrolled"
  tap_on 'text="Fail"' || { verdict FAIL "no Fail link on the page"; return; }
  wait_for 'resource-id="webview-error"' 20 || { verdict FAIL "no error page for the port with no server"; return; }
  cli_shot "retry-bars-$VARIANT-error"
  serve 8001 >/dev/null
  tap_on 'text="Retry"' || { verdict FAIL "no Retry on the error page"; return; }
  t="$(wait_title '^Short page$')" || { verdict FAIL "the short page did not load after Retry (title: $t)"; return; }
  sleep 3
  top="$(bottom_bar_top)"
  cli_shot "retry-bars-$VARIANT-loaded"
  if [ -n "$top" ]; then verdict PASS "the bottom bar shows on the page that loaded after Retry (top edge at $top px)"
  else verdict FAIL "the bottom bar stays hidden on the page that loaded after Retry"; fi
}

# ---------------------------------------------------------------------------------------------

run_variant() {  # $1 = before|after, $2 = APK
  VARIANT="$1"
  VARIANT_APK="$2"
  LOG_NAME="$MODE-$VARIANT"
  CHECK_NAME="$MODE $VARIANT"
  RESULT=""
  REASON=""
  CONDITIONS=()
  : > "$OUT/$LOG_NAME.txt"
  log "apk: $2"
  log "Android $(a shell getprop ro.build.version.release | tr -d '\r') (API $(a shell getprop ro.build.version.sdk | tr -d '\r')), $(a shell getprop ro.product.model | tr -d '\r'), screen $(screen_size)"
  dismiss_anr
  install_variant "$2" || { verdict FAIL "install of $2 failed"; return; }
  a logcat -c
  a logcat -b crash -c >/dev/null 2>&1 || true
  case "$MODE" in
    back-swipe) mode_back_swipe ;;
    chooser-source) mode_chooser_source ;;
    resize) mode_resize ;;
    undo) mode_undo ;;
    voice) mode_voice ;;
    close-motion) mode_close_motion ;;
    retry-bars) mode_retry_bars ;;
  esac
  restore_all
  {
    echo "--- app log (last 80 lines)"
    timeout 20 lazylogcat logs dump --device "$SERIAL" --pkg "$PKG" --lines 80 --format text 2>/dev/null || true
    echo "--- crash buffer"
    a logcat -d -b crash | tr -d '\r' | tail -40
  } >> "$OUT/$LOG_NAME.txt"
  echo "RESULT: ${RESULT:-FAIL} - ${REASON:-the mode ended without a verdict}" >> "$OUT/$LOG_NAME.txt"
}

STATUS=0
if [ -n "${APK_BEFORE:-}" ]; then
  run_variant before "$APK_BEFORE"
  echo "before: ${RESULT:-FAIL} - $REASON"
fi
if [ -n "${APK_AFTER:-}" ]; then
  run_variant after "$APK_AFTER"
  echo "after: ${RESULT:-FAIL} - $REASON"
  [ "$RESULT" = PASS ] || STATUS=1
fi
exit "$STATUS"
