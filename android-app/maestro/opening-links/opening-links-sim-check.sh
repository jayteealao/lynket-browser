#!/usr/bin/env bash
# Opening links in android-simulator (no emulator, no device). Modes:
#   browser   A web link handed to MainActivity (a VIEW intent) goes through the one decision of how
#             links open: with no Custom Tab browser in the simulator that is Lynket's web view, so
#             WebViewActivity is on top and CustomTabActivity is never in the back stack (the old
#             Browser key started CustomTabActivity directly).
#   openwith  "Open with" for a page: NOT-VERIFIED when no other app takes web links (the simulator
#             runs Lynket alone), else the pick opens it.
#   shortcut  The three static shortcuts of the debug build (New tab, History, Tabs) open, each with
#             its screen on top in the debug app.
#   deadtab   NOT-VERIFIED: the simulator has no browser whose tab could be stopped.
#   update    Needs [base-apk]: the session starts on the base build, opens two pages, turns "Show
#             bottom bar" in Browsing options over, then `update`s to <apk> with the data kept: the
#             History screen lists both pages and the switch keeps its new state. Open tabs are
#             NOT-VERIFIED (the fresh JVM of the update has no tasks).
#   all       Every mode above, in one session (update in a second one, on the base build).
#
# Usage: maestro/opening-links/opening-links-sim-check.sh <apk> <evidence-dir> <browser|openwith|shortcut|deadtab|update|all> [base-apk]   (from android-app/)
# Writes sim-check.txt (each PASS, FAIL or NOT-VERIFIED line, then a RESULT line with the counts),
# screenshots and the app's log to <evidence-dir>. Exit 1 on a FAIL. One session at a time, each
# stopped on exit.
set -uo pipefail

if [ "$#" -lt 3 ] || [ "$#" -gt 4 ]; then
  echo "usage: opening-links-sim-check.sh <apk> <evidence-dir> <browser|openwith|shortcut|deadtab|update|all> [base-apk]" >&2; exit 2
fi
APK="$1"
OUT="$2"
MODE="$3"
BASE_APK="${4:-}"
case "$MODE" in browser | openwith | shortcut | deadtab | update | all) ;; *) echo "unknown mode $MODE" >&2; exit 2 ;; esac
[ -f "$APK" ] || { echo "no APK at $APK" >&2; exit 2; }
command -v android-simulator >/dev/null || { echo "android-simulator is not on PATH" >&2; exit 2; }

hostpath() { if command -v cygpath >/dev/null; then cygpath -m "$1"; else echo "$1"; fi; }
mkdir -p "$OUT"
OUT="$(hostpath "$(cd "$OUT" && pwd)")"
APK="$(hostpath "$(cd "$(dirname "$APK")" && pwd)/$(basename "$APK")")"
[ -n "$BASE_APK" ] && BASE_APK="$(hostpath "$(cd "$(dirname "$BASE_APK")" && pwd)/$(basename "$BASE_APK")")"
LOG="$OUT/sim-check.txt"
: > "$LOG"
export COMPOSE_PREVIEW_CHROMIUM="${COMPOSE_PREVIEW_CHROMIUM:-C:/Program Files/Google/Chrome/Application/chrome.exe}"

PKG="arun.com.chromer.debug"
MAIN="arun.com.chromer.MainActivity"
PAGE_A="https://example.com/"
PAGE_B="https://example.org/"
S=""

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

stop_session() {
  [ -n "$S" ] && android-simulator stop --session "$S" >/dev/null 2>&1
  S=""
  return 0
}
trap stop_session EXIT

sim() { android-simulator cmd --session "$S" "$@" 2>/dev/null; }
# Starts a session named after $1 on the APK $2; the intro, when it shows, is skipped.
start_session() {
  S="lynket-opening-links-$1-$$"
  if ! android-simulator start --session "$S" --timeout 300000 "$2" > "$OUT/sim-start-$1.log" 2>&1; then
    S=""
    return 1
  fi
  sleep 2
  has_text "Skip" && sim tap --text "Skip" >/dev/null
  sleep 1
  return 0
}
# Every node on screen, one per line: "<resource id>|<text>|<content description>|<checked>".
screen() {
  sim hierarchy --flat | node -e '
    let s = ""; process.stdin.on("data", (d) => (s += d)).on("end", () => {
      try {
        for (const n of JSON.parse(s).result.nodes) {
          const clean = (v) => (v || "").replace(/[|\n]/g, " ");
          console.log([n.resourceId || "", clean(n.text), clean(n.desc || n.contentDescription), n.checked === undefined ? "" : String(n.checked)].join("|"));
        }
      } catch (e) {}
    });'
}
has_text() { screen | awk -F'|' -v t="$1" '$2 == t { f = 1 } END { exit !f }'; }
contains() { screen | awk -F'|' -v t="$1" 'index($2, t) || index($3, t) { f = 1 } END { exit !f }'; }
# The checked state ("true" or "false") of the first checkable node in the row whose text is $1, or "".
checked_near() {
  screen | awk -F'|' -v t="$1" '$2 == t { seen = 1 } seen && $4 != "" { print $4; exit }'
}
# The top activity's class name, read from the info command.
top_activity() {
  sim '{"cmd":"info"}' | node -e '
    let s = ""; process.stdin.on("data", (d) => (s += d)).on("end", () => {
      try {
        const r = JSON.parse(s).result || {};
        const a = r.activity || r.topActivity || (r.display && r.display.activity) || "";
        console.log(typeof a === "string" ? a : (a.name || a.className || JSON.stringify(a)));
      } catch (e) { console.log(""); }
    });'
}
# The back stack, one activity per line.
back_stack() { sim '{"cmd":"activities"}' > "$OUT/activities-$1.json"; cat "$OUT/activities-$1.json"; }
shot() { sim "{\"cmd\":\"screenshot\",\"path\":\"$OUT/$1.png\"}" >/dev/null; }
view_link() {
  sim "{\"cmd\":\"startActivity\",\"intent\":{\"component\":\"$MAIN\",\"action\":\"android.intent.action.VIEW\",\"data\":\"$1\",\"flags\":[\"FLAG_ACTIVITY_NEW_TASK\"]}}" >/dev/null
}
open_destination() {
  sim "{\"cmd\":\"startActivity\",\"intent\":{\"component\":\"$MAIN\",\"flags\":[\"FLAG_ACTIVITY_NEW_TASK\",\"FLAG_ACTIVITY_CLEAR_TOP\"],\"extras\":{\"arun.com.chromer.extra.DESTINATION\":\"$1\"}}}" >/dev/null
}
start_component() {
  sim "{\"cmd\":\"startActivity\",\"intent\":{\"component\":\"$1\",\"flags\":[\"FLAG_ACTIVITY_NEW_TASK\"]}}" >/dev/null
}
wait_top() {  # $1 = a part of the class name, $2 = seconds
  local top=""
  for _ in $(seq 1 "${2:-15}"); do top="$(top_activity)"; case "$top" in *"$1"*) echo "$top"; return 0 ;; esac; sleep 1; done
  echo "$top"
  return 1
}
app_log() { android-simulator logs --session "$S" --tail 400 > "$OUT/$1-log.txt" 2>&1; }
crashed() { grep -q -E "FATAL EXCEPTION|AndroidRuntime: Shutting down" "$OUT/$1-log.txt" 2>/dev/null; }
# Whether the saved file $1 contains $2 (the file itself, so no pipe ends early under pipefail).
file_has() { grep -q -- "$2" "$1" 2>/dev/null; }

run_browser() {
  view_link "$PAGE_A"
  local top
  top="$(wait_top WebViewActivity 20)"
  shot browser
  back_stack browser > /dev/null
  # The saved back stack itself is searched (no pipe that ends early); an empty or failed answer
  # proves nothing.
  local stack="$OUT/activities-browser.json"
  if grep -q "CustomTabActivity" "$stack"; then
    nope "browser: a Custom Tab activity is in the back stack after a link handed to the home screen (activities-browser.json)"
  elif grep -q "WebViewActivity" "$stack"; then
    pass "browser: a link handed to the home screen opened by the settings decision (WebViewActivity in the back stack, no Custom Tab activity; top: ${top:-unknown})"
  else
    unseen "browser: the back stack names neither the web view nor a Custom Tab (activities-browser.json; top: ${top:-unknown})"
  fi
  app_log browser
  crashed browser && nope "browser: the app crashed (browser-log.txt)"
}

run_openwith() {
  sim "{\"cmd\":\"startActivity\",\"intent\":{\"component\":\"arun.com.chromer.browsing.openwith.OpenIntentWithActivity\",\"data\":\"$PAGE_A\",\"flags\":[\"FLAG_ACTIVITY_NEW_TASK\"],\"extras\":{\"EXTRA_KEY_ORIGINAL_URL\":\"$PAGE_A\"}}}" >/dev/null
  sleep 3
  shot openwith
  unseen "openwith: the simulator runs Lynket alone, so no other app takes the link and no other app's task can be kept (JVM: OpenWithLaunchTest)"
  app_log openwith
  crashed openwith && nope "openwith: the app crashed (openwith-log.txt)"
}

run_shortcut() {
  sim '{"cmd":"shortcuts","action":"list"}' > "$OUT/shortcuts.json"
  local id class top
  for pair in new_tab:NewTabDialogActivity history:HistoryActivity tabs:TabsActivity; do
    id="${pair%%:*}"; class="${pair##*:}"
    if ! file_has "$OUT/shortcuts.json" "\"$id\""; then
      nope "shortcut $id: not listed among the app's shortcuts (shortcuts.json)"
      continue
    fi
    sim "{\"cmd\":\"shortcut\",\"shortcutId\":\"$id\"}" > "$OUT/shortcut-$id.json"
    if top="$(wait_top "$class" 10)"; then
      shot "shortcut-$id"
      pass "shortcut $id: opened $top in the debug app"
    else
      shot "shortcut-$id"
      nope "shortcut $id: $class did not come on top (top: ${top:-unknown}; shortcut-$id.json)"
    fi
  done
  app_log shortcut
  crashed shortcut && nope "shortcut: the app crashed (shortcut-log.txt)"
}

run_deadtab() {
  unseen "deadtab: the simulator has no Custom Tab browser to stop under an open tab (JVM: DeadTabReuseTest)"
}

run_update() {
  if [ -z "$BASE_APK" ] || [ ! -f "$BASE_APK" ]; then
    nope "update: no base APK given (build-base-apk.sh)"; return
  fi
  stop_session
  if ! start_session base "$BASE_APK"; then nope "update: the simulator did not start on the base build (sim-start-base.log)"; return; fi
  view_link "$PAGE_A"; wait_top WebViewActivity 20 > /dev/null; sleep 4
  view_link "$PAGE_B"; wait_top WebViewActivity 20 > /dev/null; sleep 4
  shot update-base-page
  open_destination BrowsingOptions
  sleep 3
  local label="Show bottom bar" before after
  for _ in 1 2 3; do has_text "$label" && break; sim '{"cmd":"swipe","x1":270,"y1":800,"x2":270,"y2":300,"durationMs":400,"steps":20}' >/dev/null; sleep 1; done
  before="$(checked_near "$label")"
  sim tap --text "$label" >/dev/null
  sleep 2
  after="$(checked_near "$label")"
  shot update-base-setting
  log "update: before the update '$label' was '${before:-?}', after the tap '${after:-?}'"
  app_log update-base

  sim "{\"cmd\":\"update\",\"apk\":\"$APK\"}" > "$OUT/update.json"
  sleep 5
  start_component "arun.com.chromer.history.HistoryActivity"
  sleep 4
  shot update-history
  if contains "example.com" && contains "example.org"; then
    pass "update: History lists both pages after the update"
  else
    nope "update: History does not list both pages after the update (update-history.png)"
  fi
  open_destination BrowsingOptions
  sleep 3
  for _ in 1 2 3; do has_text "$label" && break; sim '{"cmd":"swipe","x1":270,"y1":800,"x2":270,"y2":300,"durationMs":400,"steps":20}' >/dev/null; sleep 1; done
  local kept
  kept="$(checked_near "$label")"
  shot update-setting
  if [ -z "$after" ] || [ -z "$kept" ] || [ "$before" = "$after" ]; then
    unseen "update: the switch state could not be read or did not change before the update (before '${before:-?}', after tap '${after:-?}', after update '${kept:-?}')"
  elif [ "$kept" = "$after" ]; then
    pass "update: '$label' kept its changed state ($kept) after the update"
  else
    nope "update: '$label' was $after before the update and $kept after it"
  fi
  unseen "update: open tabs, since the fresh JVM of the update has no tasks"
  app_log update
  crashed update && nope "update: the app crashed after the update (update-log.txt)"
}

log "android-simulator $(android-simulator --version 2>/dev/null | head -1), APK $APK, mode $MODE, base ${BASE_APK:-none}"
case "$MODE" in
  update) run_update ;;
  *)
    if ! start_session main "$APK"; then log "FAIL the simulator did not start (sim-start-main.log)"; FAILS=1; result; exit 1; fi
    case "$MODE" in
      browser) run_browser ;;
      openwith) run_openwith ;;
      shortcut) run_shortcut ;;
      deadtab) run_deadtab ;;
      all) run_browser; run_openwith; run_shortcut; run_deadtab; stop_session; run_update ;;
    esac
    ;;
esac
stop_session
result
