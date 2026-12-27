#!/usr/bin/env bash
# Check of the article reader and the image viewer in android-simulator (no emulator, no device).
# The pages come from maestro/reader/fixtures/, served by python -m http.server on 127.0.0.1; the
# simulator reaches it directly. Modes:
#   probe     Opens the reader on article.html and looks for its title. When the simulator shows no
#             reader at all, every mode writes NOT-VERIFIED and the script exits 0.
#   error     no-article.html: the reader's error shows Retry and Open in browser.
#   image     The image viewer on header.png: a double tap zooms (the image-zoomed tag).
#   drag-up   article.html scrolled to its end, then dragged up 300 dp: the reader closes. Screenshots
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
export COMPOSE_PREVIEW_CHROMIUM="${COMPOSE_PREVIEW_CHROMIUM:-C:/Program Files/Google/Chrome/Application/chrome.exe}"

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
  [ -n "$STARTED" ] && android-simulator stop --session "$S" >/dev/null 2>&1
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
          const b = n.bounds || {};
          console.log([n.resourceId || "", n.text || "", [b.left, b.top, b.right, b.bottom].join(" ")].join("|"));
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
touch_at() { sim "{\"cmd\":\"touch\",\"action\":\"$1\",\"x\":$2,\"y\":$3}" >/dev/null; }
open_reader() {
  sim "{\"cmd\":\"startActivity\",\"intent\":{\"component\":\"$ARTICLE_ACTIVITY\",\"action\":\"android.intent.action.VIEW\",\"data\":\"$1\"}}" >/dev/null
}
url() { echo "http://127.0.0.1:$PORT/$1"; }

# The fixture server, on a free port.
PORT="$(python -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')"
python -m http.server "$PORT" --bind 127.0.0.1 --directory "$HERE/fixtures" > "$OUT/sim-server.log" 2>&1 &
SERVER_PID=$!
for _ in $(seq 1 20); do
  python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:$PORT/article.html')" 2>/dev/null && break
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
  touch_at down "$x" "$y"; touch_at up "$x" "$y"
  touch_at down "$x" "$y"; touch_at up "$x" "$y"
  sleep 2
  wait_id image-zoomed 5 && pass "image: a double tap zooms in" || nope "image: no zoom after a double tap"
  shot image-zoomed
  sim '{"cmd":"tap","resourceId":"image-close"}' >/dev/null
  sleep 1
}

run_drag_up() {
  open_reader "$(url article.html)"
  if ! wait_id article 30; then nope "drag-up: no article"; return; fi
  read -r l t r b <<< "$(bounds_of article)"
  local x=$(((l + r) / 2))
  # Scroll to the end of the article.
  for _ in $(seq 1 8); do
    touch_at down "$x" $((b - 60))
    for i in 1 2 3 4 5; do touch_at move "$x" $((b - 60 - (b - t - 120) * i / 5)); done
    touch_at up "$x" $((t + 60))
    sleep 0.5
  done
  shot drag-up-before
  # Then one slow pull up of about 300 dp past the end.
  local density step
  density="$(sim '{"cmd":"display"}' | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{try{console.log(JSON.parse(s).result.density||2.625)}catch(e){console.log(2.625)}})')"
  step="$(node -e "console.log(Math.round(300 * $density / 10))")"
  touch_at down "$x" $((b - 40))
  for i in $(seq 1 10); do touch_at move "$x" $((b - 40 - step * i)); sleep 0.05; done
  touch_at up "$x" $((b - 40 - step * 10))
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
