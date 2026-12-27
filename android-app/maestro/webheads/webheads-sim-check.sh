#!/usr/bin/env bash
# Web heads in android-simulator (no emulator, no device). One session of its own, stopped on exit.
#   probe        Starts the web heads service with a link and looks for "Web head:" in the
#                hierarchy. With no overlay window shown, every mode asked for is NOT-VERIFIED.
#   entrance     A new link: screenshots before it and at about 100 and 600 ms; the area the head
#                covers (pixels that differ from the frame before the link, around the head) must
#                be more than none and smaller at 100 ms than at 600 ms (it grows in). Without
#                Pillow, or with frames too early or too late to tell, it is NOT-VERIFIED.
#   close-front  Three links; the front head is closed from the web head list; the next head must
#                rest where the front head rested (within 30 px), not in a corner.
#   list-task    The Settings screen open (its Browsing mode row), then the web head list and Back:
#                the Settings screen is still there. Then, with Merge tabs on (the default), a page
#                opened from the list stays when the list opens again; Merge tabs off is
#                NOT-VERIFIED here (WebHeadListTaskTest covers it).
#   trash        A quick flick of the front head into the trash: right after the release it sits on
#                the trash (its close plays there), and a moment later there is one head fewer.
#   all          Each of the above, in that order.
# Velocity, the felt flick and a real overlay are only on a phone; positions and frames are proven
# by the JVM tests (WebHeadsControllerTest, WebHeadEntranceTest, WebHeadListTaskTest).
#
# Usage: maestro/webheads/webheads-sim-check.sh <apk> <evidence-dir> <probe|entrance|close-front|list-task|trash|all>
# (from android-app/). Writes sim-check.txt (PASS, FAIL or NOT-VERIFIED lines, then one RESULT line
# with the three counts) and screenshots to <evidence-dir>. Exit 1 on a FAIL; NOT-VERIFIED is no pass.
set -uo pipefail

if [ "$#" -ne 3 ]; then echo "usage: webheads-sim-check.sh <apk> <evidence-dir> <probe|entrance|close-front|list-task|trash|all>" >&2; exit 2; fi
APK="$1"
OUT="$2"
MODE="$3"
case "$MODE" in probe|entrance|close-front|list-task|trash|all) ;; *) echo "unknown mode $MODE" >&2; exit 2 ;; esac
[ -f "$APK" ] || { echo "no APK at $APK" >&2; exit 2; }
command -v android-simulator >/dev/null || { echo "android-simulator is not on PATH" >&2; exit 2; }

hostpath() { if command -v cygpath >/dev/null; then cygpath -m "$1"; else echo "$1"; fi; }
mkdir -p "$OUT"
OUT="$(hostpath "$(cd "$OUT" && pwd)")"
LOG="$OUT/sim-check.txt"
: > "$LOG"
export COMPOSE_PREVIEW_CHROMIUM="${COMPOSE_PREVIEW_CHROMIUM:-C:/Program Files/Google/Chrome/Application/chrome.exe}"

PKG="arun.com.chromer.debug"
SERVICE="arun.com.chromer.bubbles.webheads.WebHeadService"
MAIN="arun.com.chromer.MainActivity"
OPEN_LIST="ACTION_OPEN_CONTEXT_ACTIVITY"
S="lynket-webheads-$$"

log() { echo "$*" | tee -a "$LOG"; }
PASSES=0
FAILS=0
NOTS=0
pass() { log "PASS $*"; PASSES=$((PASSES + 1)); }
nope() { log "FAIL $*"; FAILS=$((FAILS + 1)); }
notv() { log "NOT-VERIFIED $*"; NOTS=$((NOTS + 1)); }

STARTED=""
finish() {
  log "RESULT pass=$PASSES fail=$FAILS not-verified=$NOTS"
  [ -n "$STARTED" ] && android-simulator stop --session "$S" >/dev/null 2>&1
  STARTED=""
}
trap finish EXIT

sim() { android-simulator cmd --session "$S" "$@" 2>/dev/null; }
shot() { sim "{\"cmd\":\"screenshot\",\"path\":\"$OUT/$1.png\"}" >/dev/null; }

# Every node with a text or a description, one per line: "<text or description>|<centre x>|<centre y>".
nodes() {
  sim hierarchy --flat | node -e '
    const box = (b) => {
      if (!b) return null;
      if (Array.isArray(b)) return b.length === 4 ? b : null;
      if (typeof b === "object") return [b.left ?? b.l, b.top ?? b.t, b.right ?? b.r, b.bottom ?? b.b];
      const n = String(b).match(/-?\d+/g);
      return n && n.length >= 4 ? n.slice(0, 4).map(Number) : null;
    };
    let s = ""; process.stdin.on("data", (d) => (s += d)).on("end", () => {
      try {
        for (const n of JSON.parse(s).result.nodes) {
          const label = n.desc || n.text; const b = box(n.bounds);
          if (label && b) console.log(label.replace(/\|/g, "/") + "|" + Math.round((b[0] + b[2]) / 2) + "|" + Math.round((b[1] + b[3]) / 2));
        }
      } catch (e) {}
    });'
}
# The centre "x y" of the first node whose label starts with $1, or nothing.
centre_of() { nodes | awk -F'|' -v p="$1" 'index($1, p) == 1 { print $2, $3; exit }'; }
# The centre of the web head whose description holds $1 (", 1 of 3").
head_at() { nodes | awk -F'|' -v p="$1" 'index($1, "Web head:") == 1 && index($1, p) > 0 { print $2, $3; exit }'; }
# Waits up to $2 s (20) for a node whose label starts with $1.
wait_label() {
  for _ in $(seq 1 "${2:-20}"); do
    [ -n "$(centre_of "$1")" ] && return 0
    sleep 1
  done
  return 1
}

send_link() {
  sim "{\"cmd\":\"startService\",\"intent\":{\"component\":\"$SERVICE\",\"action\":\"android.intent.action.VIEW\",\"data\":\"$1\"}}" >/dev/null
}
open_list() { sim "{\"cmd\":\"broadcast\",\"intent\":{\"action\":\"$OPEN_LIST\",\"package\":\"$PKG\"}}" >/dev/null; }

start_session() {
  log "android-simulator $(android-simulator --version 2>/dev/null | head -1), APK $APK, mode $MODE"
  if ! android-simulator start --session "$S" --timeout 300000 "$APK" > "$OUT/sim-start.log" 2>&1; then
    nope "the simulator did not start (sim-start.log)"; exit 1
  fi
  STARTED=1
  # Past the intro, and allowed to draw over other apps.
  sim tap --text "Skip" >/dev/null
  sim '{"cmd":"appSettings","set":{"overlay":true}}' > "$OUT/app-settings.json"
}

# probe: does the simulator show the overlay window of a head?
OVERLAY=""
probe() {
  send_link "https://example.com/probe"
  if wait_label "Web head:" 20; then
    OVERLAY=1
    pass "probe: a web head window shows ($(centre_of 'Web head:'))"
  else
    OVERLAY=0
    notv "probe: no web head window in the hierarchy; the simulator shows no overlay window here"
  fi
  shot probe
  nodes > "$OUT/probe-nodes.txt"
}

# The number of pixels of $2 that differ from $1 in the box of half-size $5 around ($3, $4), or nothing.
changed_area() {
  python - "$1" "$2" "$3" "$4" "$5" <<'PY' 2>/dev/null
import sys
from PIL import Image, ImageChops
a, b = Image.open(sys.argv[1]).convert("RGB"), Image.open(sys.argv[2]).convert("RGB")
x, y, r = int(sys.argv[3]), int(sys.argv[4]), int(sys.argv[5])
box = (max(0, x - r), max(0, y - r), min(a.width, x + r), min(a.height, y + r))
diff = ImageChops.difference(a.crop(box), b.crop(box)).convert("L")
print(sum(1 for v in diff.getdata() if v > 24))
PY
}

entrance() {
  # The new head spawns at the stack's place, on top of the front head there: close every head
  # first, so the frame before the link shows none.
  sim "{\"cmd\":\"broadcast\",\"intent\":{\"action\":\"close_service\",\"package\":\"$PKG\"}}" >/dev/null
  sleep 2
  shot entrance-before
  send_link "https://example.com/entrance"
  sleep 0.1
  shot entrance-100
  sleep 0.5
  shot entrance-600
  local at
  at="$(centre_of 'Web head:')"
  [ -n "$at" ] || { notv "entrance: no head found after the link"; return; }
  local early late
  early="$(changed_area "$OUT/entrance-before.png" "$OUT/entrance-100.png" ${at% *} ${at#* } 120)"
  late="$(changed_area "$OUT/entrance-before.png" "$OUT/entrance-600.png" ${at% *} ${at#* } 120)"
  if [ -z "$early" ] || [ -z "$late" ]; then
    notv "entrance: no screenshots or no Pillow to measure them"
  elif [ "$early" -gt 0 ] && [ $((early * 10)) -lt $((late * 9)) ]; then
    pass "entrance: the head covers $early px at about 100 ms and $late px at about 600 ms (it grows in)"
  else
    notv "entrance: the head covers $early px at about 100 ms and $late px at about 600 ms; the frames came too late to see the entrance"
  fi
}

close_front() {
  send_link "https://example.com/a"
  send_link "https://example.com/b"
  send_link "https://example.com/c"
  sleep 2
  local front
  front="$(head_at ', 1 of ')"
  [ -n "$front" ] || { notv "close-front: no front head found"; return; }
  shot close-front-before
  open_list
  if ! wait_label "Close " 10; then notv "close-front: the web head list did not show"; return; fi
  # The list shows the newest head first: its Close is the front head's.
  local close_at
  close_at="$(centre_of 'Close ')"
  sim "{\"cmd\":\"tap\",\"x\":${close_at% *},\"y\":${close_at#* }}" >/dev/null
  sleep 0.5
  sim back >/dev/null
  sleep 2
  local next
  next="$(head_at ', 1 of ')"
  shot close-front-after
  [ -n "$next" ] || { nope "close-front: no front head after the close"; return; }
  local dx=$(( ${next% *} - ${front% *} )) dy=$(( ${next#* } - ${front#* } ))
  if [ "${dx#-}" -le 30 ] && [ "${dy#-}" -le 30 ]; then
    pass "close-front: the next head rests at the front head's place ($front -> $next)"
  else
    nope "close-front: the next head rests at $next, the front head rested at $front"
  fi
}

list_task() {
  sim "{\"cmd\":\"startActivity\",\"intent\":{\"component\":\"$MAIN\",\"flags\":[\"FLAG_ACTIVITY_NEW_TASK\",\"FLAG_ACTIVITY_CLEAR_TOP\"],\"extras\":{\"arun.com.chromer.extra.DESTINATION\":\"Settings\"}}}" >/dev/null
  # Browsing mode is a row of the Settings screen only, not of the home or its drawer.
  if ! wait_label "Browsing mode" 15; then notv "list-task: the Settings screen did not open"; return; fi
  [ -n "$(centre_of 'Web head:')" ] || send_link "https://example.com/list"
  sleep 1
  open_list
  if ! wait_label "Websites" 10; then notv "list-task: the web head list did not show"; return; fi
  shot list-task-list
  sim back >/dev/null
  sleep 1
  shot list-task-after
  if wait_label "Browsing mode" 5; then pass "list-task: the Settings screen is still there after the list"; else nope "list-task: the Settings screen is gone after the list"; fi

  # A page opened from the list stays when the list opens again.
  open_list
  if ! wait_label "Websites" 10; then notv "list-task: the web head list did not show again"; return; fi
  local row
  row="$(nodes | awk -F'|' 'index($1, "example.com") > 0 && index($1, "Close ") != 1 && index($1, "Share ") != 1 { print $2, $3; exit }')"
  [ -n "$row" ] || { notv "list-task: no site row in the list"; return; }
  sim "{\"cmd\":\"tap\",\"x\":${row% *},\"y\":${row#* }}" >/dev/null
  sleep 3
  sim activities > "$OUT/list-task-page.json"
  local page
  page="$(node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{const m=s.match(/(WebViewActivity|CustomTabActivity|ArticleActivity)/);console.log(m?m[1]:"")})' < "$OUT/list-task-page.json")"
  [ -n "$page" ] || { notv "list-task: no page opened from the list here (list-task-page.json)"; return; }
  open_list
  wait_label "Websites" 10
  sim back >/dev/null
  sleep 1
  sim activities > "$OUT/list-task-page-after.json"
  if rg -q "$page" "$OUT/list-task-page-after.json"; then
    pass "list-task: with Merge tabs on (the default), the page opened from the list ($page) is still there after the list opened again"
  else
    nope "list-task: with Merge tabs on (the default), the page opened from the list ($page) is gone after the list opened again"
  fi
  notv "list-task: a page opened from the list with Merge tabs off is not driven here (WebHeadListTaskTest covers its task flag)"
}

trash() {
  [ -n "$(centre_of 'Web head:')" ] || send_link "https://example.com/trash"
  sleep 2
  local head size w h count
  head="$(head_at ', 1 of ')"
  [ -n "$head" ] || { notv "trash: no front head found"; return; }
  # How many heads are open, from the front head's ", 1 of N".
  heads_open() { nodes | awk -F'|' 'index($1, "Web head:") == 1 && match($1, /, 1 of [0-9]+/) { print substr($1, RSTART + 7, RLENGTH - 7); exit }'; }
  count="$(heads_open)"
  size="$(sim display | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{try{const r=JSON.parse(s).result;const m=String(r.size||(r.width+"x"+r.height)).match(/(\d+)x(\d+)/);console.log(m?m[1]+" "+m[2]:"")}catch(e){console.log("")}})')"
  [ -n "$size" ] || { notv "trash: the display size is unknown"; return; }
  w="${size% *}"; h="${size#* }"
  local tx=$((w / 2)) ty=$((h - h / 6))
  # A quick flick: hold, then a short fast move into the magnet, and let go.
  sim "{\"cmd\":\"swipe\",\"x1\":${head% *},\"y1\":${head#* },\"x2\":$tx,\"y2\":$ty,\"durationMs\":120,\"holdMs\":200}" >/dev/null
  local on_trash
  on_trash="$(head_at 'Web head:')"
  [ -n "$on_trash" ] || on_trash="$(centre_of 'Web head:')"
  shot trash-released
  sleep 1.5
  shot trash-after
  if [ -z "$on_trash" ]; then
    notv "trash: the head was gone before it could be read on the trash"
  else
    local dx=$(( ${on_trash% *} - tx )) dy=$(( ${on_trash#* } - ty ))
    if [ "${dx#-}" -le 60 ] && [ "${dy#-}" -le 60 ]; then pass "trash: the released head sits on the trash ($on_trash)"; else nope "trash: the released head is at $on_trash, the trash at $tx $ty"; fi
  fi
  local after
  after="$(heads_open)"
  if [ "${after:-0}" -eq $((count - 1)) ]; then
    pass "trash: one head fewer after the close ($count -> ${after:-0})"
  else
    nope "trash: $count heads before the close and ${after:-0} after"
  fi
}

start_session
probe
run_mode() {
  if [ "$OVERLAY" != 1 ]; then notv "$1: no overlay window in this simulator (see probe)"; return; fi
  case "$1" in
    entrance) entrance ;;
    close-front) close_front ;;
    list-task) list_task ;;
    trash) trash ;;
  esac
}
case "$MODE" in
  probe) ;;
  all) for m in entrance close-front list-task trash; do run_mode "$m"; done ;;
  *) run_mode "$MODE" ;;
esac
android-simulator logs --session "$S" --tail 300 > "$OUT/sim-logs.txt" 2>&1
[ "$FAILS" -eq 0 ]
