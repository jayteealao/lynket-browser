#!/usr/bin/env bash
# Settings in android-simulator (no emulator, no device). Modes:
#   probe            Opens Settings through MainActivity's destination extra and looks for the settings
#                    list. When the simulator shows no Settings, every mode writes NOT-VERIFIED and the
#                    script exits 0.
#   default-browser  The default browser card is on the first screen of Settings; a tap on Set starts
#                    the browser role request (or the default apps page). PASS for either, FAIL for the
#                    app details page of another browser, NOT-VERIFIED when the logs name no page.
#   notifications    Browsing mode, Web heads, with the notification permission refused when the
#                    simulator lets the shell refuse it; Grant of the notification explainer ("Show web
#                    head controls", never the overlay explainer) is tapped twice, and only the log
#                    lines written after the taps are read for the app's notification settings page.
#                    NOT-VERIFIED when the simulator cannot refuse the permission, shows the overlay
#                    explainer instead, or names no page.
#   sheets           Look and feel, the opening animation sheet (told by its choice "None"): a choice is
#                    picked, and screenshots are taken at once and 1 s later. PASS when the sheet is still
#                    in the first hierarchy and gone in the second; NOT-VERIFIED when the first hierarchy
#                    came too late to see it.
#   all              Every mode above, in one session.
#
# Usage: maestro/settings/settings-sim-check.sh <apk> <evidence-dir> <probe|default-browser|notifications|sheets|all>   (from android-app/)
# Writes sim-check.txt (each PASS, FAIL or NOT-VERIFIED line, then a RESULT line with the counts),
# screenshots and the app's log to <evidence-dir>. Exit 1 on a FAIL.
set -uo pipefail

if [ "$#" -ne 3 ]; then echo "usage: settings-sim-check.sh <apk> <evidence-dir> <probe|default-browser|notifications|sheets|all>" >&2; exit 2; fi
APK="$1"
OUT="$2"
MODE="$3"
case "$MODE" in probe | default-browser | notifications | sheets | all) ;; *) echo "unknown mode $MODE" >&2; exit 2 ;; esac
[ -f "$APK" ] || { echo "no APK at $APK" >&2; exit 2; }
command -v android-simulator >/dev/null || { echo "android-simulator is not on PATH" >&2; exit 2; }

hostpath() { if command -v cygpath >/dev/null; then cygpath -m "$1"; else echo "$1"; fi; }
mkdir -p "$OUT"
OUT="$(hostpath "$(cd "$OUT" && pwd)")"
LOG="$OUT/sim-check.txt"
: > "$LOG"
# Chrome renders the pages of the simulator; the Windows install is the default only where it exists.
if [ -z "${COMPOSE_PREVIEW_CHROMIUM:-}" ] && [ -f "C:/Program Files/Google/Chrome/Application/chrome.exe" ]; then
  export COMPOSE_PREVIEW_CHROMIUM="C:/Program Files/Google/Chrome/Application/chrome.exe"
fi

MAIN="arun.com.chromer.MainActivity"
PACKAGE="arun.com.chromer.debug"
S="lynket-settings-$$"

log() { echo "$*" | tee -a "$LOG"; }
PASSES=0
FAILS=0
UNSEEN=0
pass() { log "PASS $*"; PASSES=$((PASSES + 1)); }
nope() { log "FAIL $*"; FAILS=$((FAILS + 1)); }
unseen() { log "NOT-VERIFIED $*"; UNSEEN=$((UNSEEN + 1)); }
result() {
  log "RESULT pass=$PASSES fail=$FAILS not-verified=$UNSEEN"
  [ "$FAILS" -eq 0 ]
}

STARTED=""
on_exit() {
  [ -n "${S:-}" ] && android-simulator stop --session "$S" >/dev/null 2>&1
  return 0
}
trap on_exit EXIT

sim() { android-simulator cmd --session "$S" "$@" 2>/dev/null; }
# Every node on screen, one per line: "<resource id>|<text>".
screen() {
  sim hierarchy --flat | node -e '
    let s = ""; process.stdin.on("data", (d) => (s += d)).on("end", () => {
      try {
        for (const n of JSON.parse(s).result.nodes) {
          console.log([n.resourceId || "", (n.text || "").replace(/[|\n]/g, " ")].join("|"));
        }
      } catch (e) {}
    });'
}
# Whether the lines in $1 hold a node with the resource id $2, or with the text $3 when $2 is empty.
holds() { printf '%s\n' "$1" | awk -F'|' -v id="$2" -v t="${3:-}" '(id != "" && $1 == id) || (id == "" && $2 == t) { found = 1 } END { exit !found }'; }
has_id() { holds "$(screen)" "$1"; }
has_text() { holds "$(screen)" "" "$1"; }
wait_id() {
  for _ in $(seq 1 "${2:-20}"); do has_id "$1" && return 0; sleep 1; done
  return 1
}
shot() { sim "{\"cmd\":\"screenshot\",\"path\":\"$OUT/$1.png\"}" >/dev/null; }
tap_id() { sim "{\"cmd\":\"tap\",\"resourceId\":\"$1\"}" >/dev/null; }
tap_text() { sim tap --text "$1" >/dev/null; }
open_settings() {
  sim "{\"cmd\":\"startActivity\",\"intent\":{\"component\":\"$MAIN\",\"flags\":[\"FLAG_ACTIVITY_NEW_TASK\",\"FLAG_ACTIVITY_CLEAR_TOP\"],\"extras\":{\"arun.com.chromer.extra.DESTINATION\":\"$1\"}}}" >/dev/null
}
# The app's recent log, kept in <evidence-dir>/<name>-log.txt.
app_log() { android-simulator logs --session "$S" --tail 400 > "$OUT/$1-log.txt" 2>&1; cat "$OUT/$1-log.txt"; }
# Whether the text in $1 matches the extended regular expression $2.
mentions() { [[ "$1" =~ $2 ]]; }
# The lines of the log in $2 that the log in $1 did not hold: what was written between the two reads.
new_lines() { awk 'NR == FNR { seen[$0] = 1; next } !($0 in seen)' "$1" "$2"; }

log "android-simulator $(android-simulator --version 2>/dev/null | head -1), APK $APK, mode $MODE"
if ! android-simulator start --session "$S" --timeout 300000 "$APK" > "$OUT/sim-start.log" 2>&1; then
  log "FAIL the simulator did not start (sim-start.log)"; FAILS=1; result; exit 1
fi
STARTED=1
# A fresh install shows the intro first.
sleep 2
has_text "Skip" && tap_text "Skip"
sleep 1

open_settings Settings
if ! wait_id settings-list 30; then
  shot probe
  unseen "probe: the simulator shows no Settings list; settings checks are left to the JVM tests"
  app_log probe >/dev/null
  result
  exit 0
fi
pass "probe: Settings opens"
shot probe

run_default_browser() {
  open_settings Settings
  wait_id settings 20
  if has_id default-browser-card; then
    pass "default-browser: the card is on the first screen of Settings"
  else
    unseen "default-browser: no card on the first screen (the simulator may report Lynket as the default browser)"
    shot default-browser
    return
  fi
  shot default-browser
  app_log default-browser-before >/dev/null
  tap_text "Set"
  sleep 3
  shot default-browser-after
  app_log default-browser >/dev/null
  local logs
  logs="$(new_lines "$OUT/default-browser-before-log.txt" "$OUT/default-browser-log.txt")"
  if mentions "$logs" "APPLICATION_DETAILS_SETTINGS"; then
    nope "default-browser: Set opened an app details page"
  elif mentions "$logs" "REQUEST_ROLE|MANAGE_DEFAULT_APPS_SETTINGS"; then
    pass "default-browser: Set asked for the browser role or opened the default apps page"
  else
    unseen "default-browser: the simulator names no page that Set started (default-browser-log.txt)"
  fi
}

run_notifications() {
  local revoke
  revoke="$(sim "{\"cmd\":\"shell\",\"command\":\"pm revoke $PACKAGE android.permission.POST_NOTIFICATIONS\"}")"
  if [ -z "$revoke" ] || mentions "$revoke" "error|unknown|not supported"; then
    unseen "notifications: the simulator cannot refuse the notification permission ($revoke)"
    return
  fi
  open_settings BrowsingMode
  wait_id browsing-mode 20 || { unseen "notifications: Browsing mode did not open"; return; }
  tap_id mode-web-heads
  sleep 2
  if has_text "Allow web heads to float"; then
    shot notifications
    unseen "notifications: the overlay explainer shows first (no overlay permission in the simulator); its Grant is not the one checked"
    return
  fi
  app_log notifications-before >/dev/null
  local logs taps=0
  for _ in 1 2; do
    if has_text "Show web head controls" && has_text "Grant"; then
      taps=$((taps + 1))
      tap_text "Grant"
      sleep 2
      # The permission prompt, when the simulator draws one, is refused.
      has_text "Don't allow" && tap_text "Don't allow"
      sleep 2
      tap_id mode-web-heads
      sleep 2
    fi
  done
  shot notifications
  if [ "$taps" -eq 0 ]; then
    unseen "notifications: the notification explainer did not show (the simulator may allow notifications)"
    return
  fi
  app_log notifications >/dev/null
  logs="$(new_lines "$OUT/notifications-before-log.txt" "$OUT/notifications-log.txt")"
  if mentions "$logs" "APP_NOTIFICATION_SETTINGS|APPLICATION_DETAILS_SETTINGS"; then
    pass "notifications: Grant opened the notification settings after the refusals"
  else
    unseen "notifications: the simulator names no page after Grant (notifications-log.txt)"
  fi
}

run_sheets() {
  open_settings LookAndFeel
  wait_id look-and-feel 20 || { unseen "sheets: Look and feel did not open"; return; }
  # The row sits below the first screen: swipe up until it is drawn.
  for _ in 1 2 3 4; do
    has_text "Opening animation" && break
    sim '{"cmd":"swipe","x1":270,"y1":800,"x2":270,"y2":400,"durationMs":400,"steps":20}' >/dev/null
    sleep 1
  done
  tap_text "Opening animation"
  # The sheet is told by its own choice "None" (the simulator gives no test tags inside the sheet's window).
  local opened=""
  for _ in $(seq 1 10); do has_text "None" && { opened=1; break; }; sleep 1; done
  if [ -z "$opened" ]; then unseen "sheets: the opening animation sheet did not open"; shot sheets; return; fi
  tap_text "Slide Up"
  local first second
  first="$(screen)"
  shot sheets-at-tap
  sleep 1
  second="$(screen)"
  shot sheets-after-1s
  if holds "$second" "" "None"; then
    nope "sheets: the sheet is still open 1 s after the pick"
  elif holds "$first" "" "None"; then
    pass "sheets: the sheet was still on screen right after the pick and gone 1 s later"
  else
    unseen "sheets: the first hierarchy after the tap came too late to see the sheet leave"
  fi
}

case "$MODE" in
  default-browser) run_default_browser ;;
  notifications) run_notifications ;;
  sheets) run_sheets ;;
  all) run_default_browser; run_sheets; run_notifications ;;
esac
app_log final >/dev/null
result
