#!/usr/bin/env bash
# Opening links in android-simulator (no emulator, no device). Modes:
#   browser   With System WebView chosen on the Custom Tab provider screen, a web link handed to
#             MainActivity (a VIEW intent) goes through the one decision of how links open, so
#             Lynket's WebViewActivity opens and its CustomTabActivity is not in the back stack (the
#             old Browser key started CustomTabActivity directly, which hands the page to the
#             simulator's browser).
#   openwith  "Open with" for a page: NOT-VERIFIED when no other app takes web links (the simulator
#             runs Lynket alone), else the pick opens it.
#   shortcut  The three static shortcuts of the debug build (New tab, History, Tabs) name the debug
#             package, and each opens its screen on top (the session runs with --launcher, which the
#             shortcut commands need).
#   deadtab   NOT-VERIFIED: the simulator has no browser whose tab could be stopped.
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
  [ -n "${top:-}" ] || { echo ""; return; }
  shot "$2"
  python - "$OUT/$2.png" "$top" "$bottom" <<'PY' 2>/dev/null || echo ""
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

# The activity names of the back stack saved in the file $1, one per line.
stack_names() {
  node -e '
    try {
      const r = JSON.parse(require("fs").readFileSync(process.argv[1], "utf8")).result || {};
      for (const a of r.activities || []) console.log(a.activity || "");
    } catch (e) {}' "$1"
}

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
  names="$(stack_names "$OUT/activities-browser.json")"
  printf '%s\n' "$names" > "$OUT/activities-browser.txt"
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
      openwith) run_openwith ;;
      shortcut) run_shortcut ;;
      deadtab) run_deadtab ;;
      all) run_browser; run_openwith; run_shortcut; run_deadtab; stop_session; run_update ;;
    esac
    ;;
esac
stop_session
result
