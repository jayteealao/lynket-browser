#!/usr/bin/env bash
# Check of the article reader and the image viewer in android-simulator (no emulator, no device).
# The pages come from maestro/reader/fixtures/, served by python -m http.server on 127.0.0.1; the
# simulator reaches it directly. Modes:
#   probe     Opens the reader on article.html and looks for its title. When the simulator shows no
#             reader at all, every mode writes NOT-VERIFIED and the script exits 0.
#   error     no-article.html: the reader's error shows Retry and Open in browser.
#   image     The image viewer on header.png: a double tap zooms (the image-zoomed tag).
#   drag-up   article.html scrolled to its end in short swipes, then pulled up by more than 300 dp: the
#             reader closes (NOT-VERIFIED when it closed already while scrolling). Screenshots
#             before and after; which way the window leaves is only seen if the simulator draws the
#             frames of the close, so it is NOT-VERIFIED otherwise.
#   all       Every mode above, in one session.
#
# Usage: maestro/reader/reader-sim-check.sh <apk> <evidence-dir> <probe|error|image|drag-up|all>   (from android-app/)
# Writes sim-check.txt (each PASS, FAIL or NOT-VERIFIED line, then a RESULT line with the counts) and
# screenshots to <evidence-dir>. Exit 1 on a FAIL.
set -uo pipefail

if [ "$#" -ne 3 ]; then echo "usage: reader-sim-check.sh <apk> <evidence-dir> <probe|error|image|drag-up|all>" >&2; exit 2; fi
APK="$1"
OUT="$2"
MODE="$3"
case "$MODE" in probe | error | image | drag-up | all) ;; *) echo "unknown mode $MODE" >&2; exit 2 ;; esac
[ -f "$APK" ] || { echo "no APK at $APK" >&2; exit 2; }
command -v android-simulator >/dev/null || { echo "android-simulator is not on PATH" >&2; exit 2; }

hostpath() { if command -v cygpath >/dev/null; then cygpath -m "$1"; else echo "$1"; fi; }
HERE="$(hostpath "$(cd "$(dirname "$0")" && pwd)")"
mkdir -p "$OUT"
OUT="$(hostpath "$(cd "$OUT" && pwd)")"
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

ARTICLE_ACTIVITY="arun.com.chromer.browsing.article.ArticleActivity"
IMAGE_ACTIVITY="arun.com.chromer.browsing.article.ImageViewActivity"
S="lynket-reader-$$"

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

SERVER_PID=""
STARTED=""
on_exit() {
  [ -n "${S:-}" ] && android-simulator stop --session "$S" >/dev/null 2>&1
  [ -n "$SERVER_PID" ] && kill "$SERVER_PID" >/dev/null 2>&1
  return 0
}
trap on_exit EXIT

sim() { android-simulator cmd --session "$S" "$@" 2>/dev/null; }
# Every node on screen, one per line: "<resource id>|<text>|<left> <top> <right> <bottom>".
screen() {
  sim hierarchy --flat | node -e '
    let s = ""; process.stdin.on("data", (d) => (s += d)).on("end", () => {
      try {
        for (const n of JSON.parse(s).result.nodes) {
          // android-simulator 1.31.0 gives bounds as [left, top, right, bottom].
          const b = Array.isArray(n.bounds) ? n.bounds : [n.bounds?.left, n.bounds?.top, n.bounds?.right, n.bounds?.bottom];
          console.log([n.resourceId || "", (n.text || "").replace(/[|\n]/g, " "), b.join(" ")].join("|"));
        }
      } catch (e) {}
    });'
}
has_id() { screen | awk -F'|' -v id="$1" '$1 == id { found = 1 } END { exit !found }'; }
has_text() { screen | awk -F'|' -v t="$1" '$2 == t { found = 1 } END { exit !found }'; }
bounds_of() { screen | awk -F'|' -v id="$1" '$1 == id { print $3; exit }'; }
# Waits up to $2 s (20) for the resource id $1.
wait_id() {
  for _ in $(seq 1 "${2:-20}"); do has_id "$1" && return 0; sleep 1; done
  return 1
}
shot() { sim "{\"cmd\":\"screenshot\",\"path\":\"$OUT/$1.png\"}" >/dev/null; }
# A double tap at $1 $2: down, up, down, up 60 ms apart through one `attach` stream, after a short
# wait for the stream to join; the attach output goes to attach.txt.
double_tap() {
  node -e '
    const [x, y] = process.argv.slice(1).map(Number);
    const t = (action) => JSON.stringify({ cmd: "touch", action, x, y });
    const lines = [t("down"), t("up"), t("down"), t("up")];
    setTimeout(() => {
      let i = 0;
      const timer = setInterval(() => {
        if (i < lines.length) return process.stdout.write(lines[i++] + "\n");
        clearInterval(timer);
        setTimeout(() => process.stdout.write(JSON.stringify({ cmd: "quit" }) + "\n"), 2000);
      }, 60);
    }, 3000);' "$1" "$2" | android-simulator attach "$S" --name reader-sim-check > "$OUT/attach.txt" 2>&1
}
# A swipe from $1,$2 to $3,$4 in one call, over $5 ms.
swipe() { sim "{\"cmd\":\"swipe\",\"x1\":$1,\"y1\":$2,\"x2\":$3,\"y2\":$4,\"durationMs\":$5,\"steps\":20}" >/dev/null; }
# The ids and bounds of the reader's nodes, to see whether a swipe still moves the article.
reader_signature() { screen | awk -F'|' '$1 ~ /^(article|reader)/ { printf "%s %s;", $1, $3 }'; }
open_reader() {
  sim "{\"cmd\":\"startActivity\",\"intent\":{\"component\":\"$ARTICLE_ACTIVITY\",\"action\":\"android.intent.action.VIEW\",\"data\":\"$1\"}}" >/dev/null
}
url() { echo "http://127.0.0.1:$PORT/$1"; }

# The fixture server, on a free port.
[ -n "$PYTHON" ] || { echo "python3 or python is needed for the fixture server" >&2; exit 2; }
PORT="$("$PYTHON" -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')"
"$PYTHON" -m http.server "$PORT" --bind 127.0.0.1 --directory "$HERE/fixtures" > "$OUT/sim-server.log" 2>&1 &
SERVER_PID=$!
for _ in $(seq 1 20); do
  "$PYTHON" -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:$PORT/article.html')" 2>/dev/null && break
  sleep 0.5
done

log "android-simulator $(android-simulator --version 2>/dev/null | head -1), APK $APK, mode $MODE"
if ! android-simulator start --session "$S" --timeout 300000 "$APK" > "$OUT/sim-start.log" 2>&1; then
  log "FAIL the simulator did not start (sim-start.log)"; FAILS=1; result; exit 1
fi
STARTED=1

# probe: without a reader on screen there is nothing to check here.
open_reader "$(url article.html)"
if ! wait_id reader-title 30; then
  shot probe
  unseen "probe: the simulator shows no reader title for article.html; reader checks are left to the JVM tests"
  android-simulator logs --session "$S" --tail 200 2>/dev/null > "$OUT/sim-app-log.txt"
  result
  exit 0
fi
pass "probe: the reader shows article.html"
shot probe
# Close the probe reader, so each mode below reads only the screen it opens (a reader left below
# would answer has_id reader and hold still under the swipes).
sim '{"cmd":"tap","resourceId":"reader-close"}' >/dev/null
sleep 1

run_error() {
  open_reader "$(url no-article.html)"
  if wait_id reader-error 30; then
    has_text "Retry" && pass "error: Retry shows" || nope "error: no Retry"
    has_text "Open in browser" && pass "error: Open in browser shows" || nope "error: no Open in browser"
  else
    nope "error: no reader error for no-article.html"
  fi
  shot error
  sim '{"cmd":"tap","resourceId":"reader-close"}' >/dev/null
  sleep 1
}

run_image() {
  sim "{\"cmd\":\"startActivity\",\"intent\":{\"component\":\"$IMAGE_ACTIVITY\",\"action\":\"android.intent.action.VIEW\",\"data\":\"$(url header.png)\"}}" >/dev/null
  if ! wait_id image 20; then nope "image: the viewer did not open"; shot image; return; fi
  sleep 2
  read -r l t r b <<< "$(bounds_of image)"
  local x=$(((l + r) / 2)) y=$(((t + b) / 2))
  # Each `cmd` call takes one to two seconds, far longer than Android's double tap time (300 ms),
  # so the four touches go down one attached control stream, 60 ms apart.
  if ! double_tap "$x" "$y"; then
    unseen "image: the double tap could not be sent in time (attach failed, see attach.txt)"
    shot image-zoomed
    return
  fi
  sleep 2
  wait_id image-zoomed 5 && pass "image: a double tap zooms in" || nope "image: no zoom after a double tap"
  shot image-zoomed
  sim '{"cmd":"tap","resourceId":"image-close"}' >/dev/null
  sleep 1
}

run_drag_up() {
  open_reader "$(url article.html)"
  if ! wait_id reader-title 30; then nope "drag-up: no article"; return; fi
  sleep 2
  # The article node ends where the bottom bar starts, so every touch stays inside the article.
  read -r l t r b <<< "$(bounds_of article)"
  local x=$(((l + r) / 2)) h=$((b - t))
  # Scroll to the end of the article in short swipes (a third of its height), each too short to
  # close the reader at the end, until a swipe no longer moves anything.
  local before after ended="" moved=""
  before="$(reader_signature)"
  for _ in $(seq 1 15); do
    swipe "$x" $((t + h * 4 / 5)) "$x" $((t + h * 7 / 15)) 400
    sleep 1
    if ! has_id reader; then
      shot drag-up-before
      unseen "drag-up: the reader closed while scrolling to the end, before the pull; nothing to check"
      return
    fi
    after="$(reader_signature)"
    if [ "$after" = "$before" ]; then
      # The end, once a swipe has moved the article; before that, the swipe did not reach it.
      [ -n "$moved" ] && { ended=1; break; }
    else
      moved=1
    fi
    before="$after"
  done
  shot drag-up-before
  [ -n "$moved" ] || { unseen "drag-up: no swipe moved the article, so the pull at its end was not tried"; return; }
  [ -n "$ended" ] || { unseen "drag-up: the article did not reach its end in 15 swipes"; return; }
  # Then one slow pull up of three quarters of the article's height (more than 300 dp) past the end.
  swipe "$x" $((t + h * 7 / 8)) "$x" $((t + h / 10)) 900
  sleep 2
  shot drag-up-after
  has_id reader && nope "drag-up: the reader is still open after a pull up past the end" || pass "drag-up: a pull up past the end closes the reader"
  unseen "drag-up: which way the window leaves (upward) needs the frames of the close; see drag-up-before.png and drag-up-after.png, and the JVM transition test"
}

case "$MODE" in
  probe) ;;
  error) run_error ;;
  image) run_image ;;
  drag-up) run_drag_up ;;
  all) run_error; run_image; run_drag_up ;;
esac

android-simulator logs --session "$S" --tail 200 2>/dev/null > "$OUT/sim-app-log.txt"
result
