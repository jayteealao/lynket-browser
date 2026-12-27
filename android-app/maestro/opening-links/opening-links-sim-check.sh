#!/usr/bin/env bash
# Opening links in android-simulator (no emulator, no device). Modes:
#   browser   With System WebView chosen on the Custom Tab provider screen, a web link handed to
#             MainActivity (a VIEW intent) goes through the one decision of how links open, so
#             Lynket's WebViewActivity opens and its CustomTabActivity is not in the back stack (the
#             old Browser key started CustomTabActivity directly, which hands the page to the
#             simulator's browser).
#   openwith  The simulator's browser shows a page first; then "Open with" for another page, a tap
#             on Browser: the browser's activity is on top with that page, Lynket's sheet is gone,
#             and the browser's earlier page is still in the back stack; with [base-apk] the same
#             steps on the base build (which cleared that task) decide whether the simulator shows
#             the difference, else that part is NOT-VERIFIED.
#   shortcut  The three static shortcuts of the debug build (New tab, History, Tabs) name the debug
#             package, and each opens its screen on top (the session runs with --launcher, which the
#             shortcut commands need).
#   deadtab   The other half of a tab whose browser was stopped: in Custom Tab mode the same link
#             handed to the home screen twice leaves one tab of it, brought forward, not a second
#             one. The stopped browser itself is NOT-VERIFIED: the simulator stops only the app
#             (forceStop), never its browser alone.
#   update    Needs [base-apk]: the session starts on the base build, opens two pages, turns "Show
#             bottom bar" in Browsing options over, then `update`s to <apk> with the data kept: the
#             History screen lists both pages and the switch keeps its new state (read from the
#             screenshot: the switch's track is coloured when on; needs python with Pillow). Open tabs are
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
# Chrome renders the pages of the simulator; the Windows install is the default only where it exists.
if [ -z "${COMPOSE_PREVIEW_CHROMIUM:-}" ] && [ -f "C:/Program Files/Google/Chrome/Application/chrome.exe" ]; then
  export COMPOSE_PREVIEW_CHROMIUM="C:/Program Files/Google/Chrome/Application/chrome.exe"
fi
# Python is python3 or python, whichever runs here.
PYTHON=""
for c in python3 python; do
  if command -v "$c" >/dev/null 2>&1 && "$c" -c "import sys" >/dev/null 2>&1; then PYTHON="$c"; break; fi
done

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
start_session() {  # $1 = name, $2 = APK, then any start options
  local name="$1" apk="$2"
  shift 2
  S="lynket-opening-links-$name-$$"
  if ! android-simulator start --session "$S" --timeout 300000 "$@" "$apk" > "$OUT/sim-start-$name.log" 2>&1; then
    S=""
    return 1
  fi
  sleep 2
  has_text "Skip" && sim tap --text "Skip" >/dev/null
  sleep 1
  return 0
}
# Every node on screen, one per line: "<resource id>|<text>|<content description>|<l t r b>".
screen() {
  sim hierarchy --flat | node -e '
    let s = ""; process.stdin.on("data", (d) => (s += d)).on("end", () => {
      try {
        for (const n of JSON.parse(s).result.nodes) {
          const clean = (v) => (v || "").replace(/[|\n]/g, " ");
          const b = Array.isArray(n.bounds) ? n.bounds : [];
          console.log([n.resourceId || "", clean(n.text), clean(n.desc || n.contentDescription), b.join(" ")].join("|"));
        }
      } catch (e) {}
    });'
}
has_text() { screen | awk -F'|' -v t="$1" '$2 == t { f = 1 } END { exit !f }'; }
contains() { screen | awk -F'|' -v t="$1" 'index($2, t) || index($3, t) { f = 1 } END { exit !f }'; }
# The state ("on" or "off") of the switch in the row whose text is $1, read from a screenshot named $2:
# the hierarchy gives no checked state, so the right end of the row is looked at, where the track of
# an on switch is coloured and an off one is grey. "" when the row or the picture is missing.
switch_state() {
  local top bottom
  read -r top bottom < <(screen | awk -F'|' -v t="$1" '$2 == t { split($4, b, " "); print b[2], b[4]; exit }')
  shot "$2"
  [ -n "${top:-}" ] || { echo ""; return; }
  "$PYTHON" - "$OUT/$2.png" "$top" "$bottom" <<'PY' 2>/dev/null || echo ""
import colorsys, sys
from PIL import Image
img = Image.open(sys.argv[1]).convert("RGB")
w, h = img.size
top, bottom = int(sys.argv[2]), int(sys.argv[3])
mid = (top + bottom) // 2
coloured = 0
total = 0
for y in range(max(0, mid - 40), min(h, mid + 40)):
    for x in range(int(w * 0.74), int(w * 0.94)):
        r, g, b = (c / 255 for c in img.getpixel((x, y)))
        _, s, v = colorsys.rgb_to_hsv(r, g, b)
        total += 1
        if s > 0.35 and v > 0.3:
            coloured += 1
print("on" if total and coloured / total > 0.08 else "off")
PY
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
# Scrolls until the text $1 is on screen in the upper two thirds, so its whole row shows.
scroll_to() {
  local top
  for _ in 1 2 3 4 5; do
    top="$(screen | awk -F'|' -v t="$1" '$2 == t { split($4, b, " "); print b[2]; exit }')"
    [ -n "$top" ] && [ "$top" -lt 600 ] && return 0
    sim '{"cmd":"swipe","x1":270,"y1":700,"x2":270,"y2":400,"durationMs":400,"steps":20}' >/dev/null
    sleep 1
  done
  return 1
}
app_log() { android-simulator logs --session "$S" --tail 400 > "$OUT/$1-log.txt" 2>&1; }
crashed() { grep -q -E "FATAL EXCEPTION|AndroidRuntime: Shutting down" "$OUT/$1-log.txt" 2>/dev/null; }
# Whether the saved file $1 contains $2 (the file itself, so no pipe ends early under pipefail).
file_has() { grep -q -- "$2" "$1" 2>/dev/null; }


run_browser() {
  # Web View mode, as a person chooses it: System WebView on the provider screen, then Yes.
  open_destination ProviderSelection
  sleep 3
  sim '{"cmd":"tap","resourceId":"provider-webview"}' >/dev/null
  sleep 2
  has_text "OK" && sim tap --text "OK" >/dev/null
  has_text "Yes" && sim tap --text "Yes" >/dev/null
  sleep 2
  shot browser-webview-chosen
  view_link "$PAGE_A"
  local top names
  top="$(wait_top WebViewActivity 20)"
  shot browser
  back_stack browser > /dev/null
  # The saved back stack is read as data; an empty or failed answer proves nothing.
  stack_entries "$OUT/activities-browser.json" > "$OUT/activities-browser.txt"
  # Only the entries of the link sent here count: an earlier mode leaves its own pages behind.
  names="$(awk -F'|' -v p="$PAGE_A" '$2 == p { print $1 }' "$OUT/activities-browser.txt")"
  case "$names" in
    *arun.com.chromer.browsing.customtabs.CustomTabActivity*)
      nope "browser: Lynket's Custom Tab activity is in the back stack with Web View chosen (activities-browser.txt; top: ${top:-unknown})" ;;
    *arun.com.chromer.browsing.webview.WebViewActivity*)
      pass "browser: with Web View chosen, a link handed to the home screen opened in Lynket's web view (activities-browser.txt; top: ${top:-unknown})" ;;
    *)
      unseen "browser: the back stack names neither the web view nor a Custom Tab (activities-browser.txt; top: ${top:-unknown})" ;;
  esac
  app_log browser
  crashed browser && nope "browser: the app crashed (browser-log.txt)"
}

KEPT_NEW=""
KEPT_BASE=""
# The same Open with steps on the base build, for the contrast: whether the earlier page stays there.
openwith_base() {
  sim "{\"cmd\":\"startActivity\",\"intent\":{\"action\":\"android.intent.action.VIEW\",\"data\":\"$PAGE_B\",\"component\":\"com.android.browser/.BrowserActivity\",\"flags\":[\"FLAG_ACTIVITY_NEW_TASK\"]}}" >/dev/null
  sleep 3
  sim "{\"cmd\":\"startActivity\",\"intent\":{\"component\":\"arun.com.chromer.browsing.openwith.OpenIntentWithActivity\",\"data\":\"$PAGE_A\",\"flags\":[\"FLAG_ACTIVITY_NEW_TASK\"],\"extras\":{\"EXTRA_KEY_ORIGINAL_URL\":\"$PAGE_A\"}}}" >/dev/null
  sleep 3
  if has_text "Browser"; then
    sim tap --text "Browser" >/dev/null
    sleep 3
    shot openwith-base-picked
    back_stack openwith-base > /dev/null
    stack_entries "$OUT/activities-openwith-base.json" > "$OUT/activities-openwith-base.txt"
    if file_has "$OUT/activities-openwith-base.txt" "|$PAGE_B"; then KEPT_BASE="kept"; else KEPT_BASE="gone"; fi
  else
    KEPT_BASE="unseen"
  fi
  log "openwith: the other app's earlier page after Open with on the base build: $KEPT_BASE"
}
# The verdict on the other app's earlier page, from both builds.
openwith_verdict() {
  case "$KEPT_NEW/$KEPT_BASE" in
    gone/*) nope "openwith: the other app's earlier page is gone after Open with (activities-openwith.txt)" ;;
    kept/gone) pass "openwith: the other app's earlier page stays under the new one, and on the base build it was cleared (activities-openwith-base.txt)" ;;
    kept/kept) unseen "openwith: the other app's earlier page stays, but it stays on the base build too, so the simulator does not show the task clear (activities-openwith-base.txt)" ;;
    "") ;;
    *) unseen "openwith: the other app's earlier page could not be compared (this build: ${KEPT_NEW:-not run}, base: ${KEPT_BASE:-not run})" ;;
  esac
}

# The back stack saved in the file $1 as "<activity>|<data>" lines.
stack_entries() {
  node -e '
    try {
      const r = JSON.parse(require("fs").readFileSync(process.argv[1], "utf8")).result || {};
      for (const a of r.activities || []) console.log((a.activity || "") + "|" + ((a.intent && a.intent.data) || ""));
    } catch (e) {}' "$1"
}

run_openwith() {
  # A page the person had open in the other app before.
  sim "{\"cmd\":\"startActivity\",\"intent\":{\"action\":\"android.intent.action.VIEW\",\"data\":\"$PAGE_B\",\"component\":\"com.android.browser/.BrowserActivity\",\"flags\":[\"FLAG_ACTIVITY_NEW_TASK\"]}}" > "$OUT/openwith-earlier.json"
  sleep 3
  back_stack openwith-before > /dev/null
  stack_entries "$OUT/activities-openwith-before.json" > "$OUT/activities-openwith-before.txt"
  sim "{\"cmd\":\"startActivity\",\"intent\":{\"component\":\"arun.com.chromer.browsing.openwith.OpenIntentWithActivity\",\"data\":\"$PAGE_A\",\"flags\":[\"FLAG_ACTIVITY_NEW_TASK\"],\"extras\":{\"EXTRA_KEY_ORIGINAL_URL\":\"$PAGE_A\"}}}" >/dev/null
  sleep 3
  shot openwith
  if ! has_text "Browser"; then
    unseen "openwith: the sheet shows no other app to pick (openwith.png)"
  else
    sim tap --text "Browser" >/dev/null
    sleep 3
    shot openwith-picked
    back_stack openwith > /dev/null
    stack_entries "$OUT/activities-openwith.json" > "$OUT/activities-openwith.txt"
    local first
    first="$(head -1 "$OUT/activities-openwith.txt")"
    if file_has "$OUT/activities-openwith.txt" "OpenIntentWithActivity"; then
      nope "openwith: Lynket's sheet is still in the back stack after the pick (activities-openwith.txt)"
    elif [ "${first##*|}" != "$PAGE_A" ]; then
      nope "openwith: the picked app does not show the page on top (top: $first; activities-openwith.txt)"
    else
      pass "openwith: the picked app opened the page on top ($first) and Lynket's sheet closed"
    fi
    if ! file_has "$OUT/activities-openwith-before.txt" "|$PAGE_B"; then
      KEPT_NEW="unseen"
    elif file_has "$OUT/activities-openwith.txt" "|$PAGE_B"; then
      KEPT_NEW="kept"
    else
      KEPT_NEW="gone"
    fi
    log "openwith: the other app's earlier page after Open with on this build: $KEPT_NEW" 
  fi
  app_log openwith
  crashed openwith && nope "openwith: the app crashed (openwith-log.txt)"
}

run_shortcut() {
  sim '{"cmd":"shortcuts","action":"list"}' > "$OUT/shortcuts.json"
  local id class top
  for pair in new_tab:NewTabDialogActivity history:HistoryActivity tabs:TabsActivity; do
    id="${pair%%:*}"; class="${pair##*:}"
    if ! file_has "$OUT/shortcuts.json" "\"shortcutId\":\"$id\""; then
      nope "shortcut $id: not listed among the app's shortcuts (shortcuts.json)"
      continue
    fi
    if ! file_has "$OUT/shortcuts.json" "\"component\":\"$PKG/[a-z.]*$class\""; then
      nope "shortcut $id: its intent does not name $PKG (shortcuts.json)"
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
  # Custom Tab mode (the default, with the simulator's browser): the same link twice.
  local page="https://example.net/" count
  view_link "$page"
  sleep 5
  view_link "$page"
  sleep 5
  shot deadtab-live
  back_stack deadtab > /dev/null
  stack_entries "$OUT/activities-deadtab.json" > "$OUT/activities-deadtab.txt"
  count="$(awk -F'|' -v p="$page" '$2 == p && $1 !~ /MainActivity$/ { n++ } END { print n + 0 }' "$OUT/activities-deadtab.txt")"
  app_log deadtab
  if file_has "$OUT/deadtab-log.txt" "No of app tasks 0" && ! grep -q -E "No of app tasks [1-9]" "$OUT/deadtab-log.txt"; then
    unseen "deadtab: the simulator gives Lynket no app tasks (deadtab-log.txt: \"No of app tasks 0\" for each link), so the first tab cannot be found and reused here ($count entries of the page; JVM: DeadTabReuseTest)"
  elif [ "$count" -eq 0 ]; then
    unseen "deadtab: the page's tab is not in the back stack, so its reuse cannot be seen (activities-deadtab.txt)"
  elif [ "$count" -le 2 ] && [ "$(awk -F'|' -v p="$page" '$2 == p && $1 ~ /BrowserActivity$/ { n++ } END { print n + 0 }' "$OUT/activities-deadtab.txt")" -le 1 ]; then
    pass "deadtab: the same link twice left one tab of the page ($count entries of it: Lynket's tab activity and the browser's page; activities-deadtab.txt)"
  else
    nope "deadtab: the same link twice left $count entries of the page although Lynket saw its tasks (activities-deadtab.txt, deadtab-log.txt)"
  fi
  unseen "deadtab: a tab whose browser was stopped, since the simulator stops only the app (forceStop), never its browser alone (JVM: DeadTabReuseTest)"
  crashed deadtab && nope "deadtab: the app crashed (deadtab-log.txt)"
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
  scroll_to "$label"
  before="$(switch_state "$label" update-base-setting-before)"
  sim tap --text "$label" >/dev/null
  sleep 2
  after="$(switch_state "$label" update-base-setting)"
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
  scroll_to "$label"
  local kept
  kept="$(switch_state "$label" update-setting)"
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
    if ! start_session main "$APK" --launcher; then log "FAIL the simulator did not start (sim-start-main.log)"; FAILS=1; result; exit 1; fi
    case "$MODE" in
      browser) run_browser ;;
      openwith) run_openwith; [ -n "$BASE_APK" ] && { stop_session; start_session base "$BASE_APK" && openwith_base; }; openwith_verdict ;;
      shortcut) run_shortcut ;;
      deadtab) run_deadtab ;;
      # deadtab first: browser then chooses Web View for the rest of the session.
      all)
        run_deadtab; run_openwith; run_browser; run_shortcut; stop_session
        # The base build's Open with gets a session of its own, so the update starts clean.
        if [ -n "$BASE_APK" ] && [ -f "$BASE_APK" ]; then
          if start_session base-openwith "$BASE_APK"; then openwith_base; else log "openwith: the simulator did not start on the base build (sim-start-base-openwith.log)"; fi
          stop_session
        fi
        run_update; openwith_verdict ;;
    esac
    ;;
esac
stop_session
result
