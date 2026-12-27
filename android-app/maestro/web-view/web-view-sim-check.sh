#!/usr/bin/env bash
# Check of Lynket's own web view in android-simulator (no emulator, no device). Pages come from
# web-view-server.py on 127.0.0.1; the simulator's web view reaches it directly. It checks what the
# simulator can show:
#   storage      A normal page writes tag s, closes, opens again and reads s.
#   no-profiles  The simulator's web view has no separate profiles, like an old WebView: an
#                incognito page shows the shared cookies notice, which stays 30 s until Dismiss; a
#                normal page shows none; a normal page's earlier cookie is still sent afterwards.
#   links        Mail and phone links are handed to another app with BROWSABLE and the page stays;
#                the app link that names a component is handed on without it; the unknown link
#                opens nothing and the page stays; from an incognito page, an app link with a web
#                address loads in the same page.
# What it can't show (the simulator's web view has no profiles, ignores the page's site storage
# setting, never calls the file chooser and counts a script's navigation as a tap, so ?auto=1 is
# only logged) is left to the unit tests and reported as not verified.
#
# Usage: maestro/web-view/web-view-sim-check.sh <apk> <evidence-dir>   (from android-app/)
# Writes sim-check.txt (each PASS or FAIL) and screenshots to <evidence-dir>. Exit 1 on a FAIL.
set -uo pipefail

if [ "$#" -ne 2 ]; then echo "usage: web-view-sim-check.sh <apk> <evidence-dir>" >&2; exit 2; fi
APK="$1"
OUT="$2"
[ -f "$APK" ] || { echo "no APK at $APK" >&2; exit 2; }
command -v android-simulator >/dev/null || { echo "android-simulator is not on PATH" >&2; exit 2; }

hostpath() { if command -v cygpath >/dev/null; then cygpath -m "$1"; else echo "$1"; fi; }
HERE="$(hostpath "$(cd "$(dirname "$0")" && pwd)")"
mkdir -p "$OUT"
OUT="$(hostpath "$(cd "$OUT" && pwd)")"
LOG="$OUT/sim-check.txt"
COOKIES="$OUT/sim-cookies.log"
: > "$LOG"
: > "$COOKIES"
# Chrome renders the pages of the simulator; the Windows install is the default only where it exists.
if [ -z "${COMPOSE_PREVIEW_CHROMIUM:-}" ] && [ -f "C:/Program Files/Google/Chrome/Application/chrome.exe" ]; then
  export COMPOSE_PREVIEW_CHROMIUM="C:/Program Files/Google/Chrome/Application/chrome.exe"
fi
# Python is python3 or python, whichever runs here.
PYTHON=""
for c in python3 python; do
  if command -v "$c" >/dev/null 2>&1 && "$c" -c "import sys" >/dev/null 2>&1; then PYTHON="$c"; break; fi
done

WEBVIEW_ACTIVITY="arun.com.chromer.browsing.webview.WebViewActivity"
CATEGORY_INCOGNITO="arun.com.chromer.category.INCOGNITO"
NOTICE="This phone's web view shares cookies between incognito and normal pages. Sign-ins made here can stay."
S="lynket-web-view-$$"

log() { echo "$*" | tee -a "$LOG"; }
FAILS=0
pass() { log "PASS $*"; }
nope() { log "FAIL $*"; FAILS=$((FAILS + 1)); }
check() { if [ "$1" = "$2" ]; then pass "$3 ($1)"; else nope "$3: got '$1', want '$2'"; fi; }

SERVER_PID=""
STARTED=""
on_exit() {
  [ -n "${S:-}" ] && android-simulator stop --session "$S" >/dev/null 2>&1
  [ -n "$SERVER_PID" ] && kill "$SERVER_PID" >/dev/null 2>&1
  return 0
}
trap on_exit EXIT

sim() { android-simulator cmd --session "$S" "$@" 2>/dev/null; }

# Every text on screen, one per line, "<resource id>|<text>".
screen() {
  sim hierarchy --flat | node -e '
    let s = ""; process.stdin.on("data", (d) => (s += d)).on("end", () => {
      try { for (const n of JSON.parse(s).result.nodes) if (n.text) console.log((n.resourceId || "") + "|" + n.text); } catch (e) {}
    });'
}
# Waits up to $2 s (20) for a text on screen that starts with $1; prints it, or the page state last seen.
wait_text() {
  local t=""
  for _ in $(seq 1 "${2:-20}"); do
    t="$(screen | sed 's/^[^|]*|//' | awk -v p="$1" 'index($0, p) == 1 { print; exit }')"
    [ -n "$t" ] && { echo "$t"; return 0; }
    sleep 1
  done
  screen | awk -F'|' '$1 == "state" { print $2; exit }'
}
on_screen() { screen | sed 's/^[^|]*|//' | grep -qxF -- "$1"; }
shot() { sim "{\"cmd\":\"screenshot\",\"path\":\"$OUT/$1.png\"}" >/dev/null; }

# The highest event number so far; events after it are read with since.
mark() { MARK="$(android-simulator events --session "$S" 2>/dev/null | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{try{console.log(JSON.parse(s).lastSeq||0)}catch(e){console.log(0)}})')"; }
# Events after the mark, one JSON object per line.
since() {
  android-simulator events --session "$S" --since "$MARK" 2>/dev/null | node -e '
    let s = ""; process.stdin.on("data", (d) => (s += d)).on("end", () => {
      try { for (const e of JSON.parse(s).events) console.log(JSON.stringify(e)); } catch (e) {}
    });'
}
# Cookie headers of requests of path $1 since the cookie mark.
cookie_mark() { CMARK="$(wc -l < "$COOKIES")"; }
cookies_of() { tail -n +"$((CMARK + 1))" "$COOKIES" | awk -F'\t' -v p="$1" '$1 == p { print $2 }'; }

url() { echo "http://127.0.0.1:$PORT$1"; }
# Opens $1 in the web view; $2 = incognito marks it incognito as the app's own links do.
open_page() {
  local extra=""
  [ "${2:-}" = incognito ] && extra=",\"categories\":[\"$CATEGORY_INCOGNITO\"]"
  sim "{\"cmd\":\"startActivity\",\"intent\":{\"component\":\"$WEBVIEW_ACTIVITY\",\"action\":\"android.intent.action.VIEW\",\"data\":\"$1\"$extra}}" >/dev/null
  sleep "${3:-3}"
}
# Ends the page in front with its Close button.
close_page() { sim '{"cmd":"tap","resourceId":"webview-close"}' >/dev/null; sleep 1; }
tap_text() { sim "{\"cmd\":\"tap\",\"text\":\"$1\"}" | grep -q '"ok":true'; }

# The fixture server, on a free port.
[ -n "$PYTHON" ] || { echo "python3 or python is needed for the fixture server" >&2; exit 2; }
PORT="$("$PYTHON" -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')"
"$PYTHON" "$HERE/web-view-server.py" "$PORT" "$COOKIES" > "$OUT/sim-server.log" 2>&1 &
SERVER_PID=$!
for _ in $(seq 1 20); do
  "$PYTHON" -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:$PORT/read')" 2>/dev/null && break
  sleep 0.5
done

log "android-simulator $(android-simulator --version 2>/dev/null | head -1), APK $APK"
if ! android-simulator start --session "$S" --timeout 300000 "$APK" > "$OUT/sim-start.log" 2>&1; then
  log "FAIL the simulator did not start (sim-start.log)"; exit 1
fi
STARTED=1
grep -q '"event":"ready"' "$OUT/sim-start.log" || { log "FAIL the simulator did not report ready"; exit 1; }

# storage: a normal page keeps its site storage for next time.
open_page "$(url '/storage.html?mode=write&tag=s')"
check "$(wait_text 'storage s')" "storage s cookie s" "storage: a normal page writes s"
close_page
open_page "$(url '/storage.html?mode=read')"
check "$(wait_text 'storage s')" "storage s cookie s" "storage: a normal page reads s the next time"
shot storage-read
on_screen "$NOTICE" && nope "storage: a normal page shows the shared cookies notice" || pass "storage: a normal page shows no notice"
close_page

# no-profiles: the notice of an incognito page, and the normal cookie afterwards.
open_page "$(url '/set?v=n')"
close_page
open_page "$(url '/storage.html?mode=write&tag=i')" incognito
[ -n "$(wait_text "$NOTICE" 10)" ] && on_screen "$NOTICE" && pass "no-profiles: the incognito page shows the notice" || nope "no-profiles: no notice on the incognito page"
shot no-profiles-notice
sleep 30
on_screen "$NOTICE" && pass "no-profiles: the notice still shows after 30 s" || nope "no-profiles: the notice went by itself"
tap_text "Dismiss" || nope "no-profiles: no Dismiss"
sleep 1
on_screen "$NOTICE" && nope "no-profiles: the notice stays after Dismiss" || pass "no-profiles: Dismiss removes the notice"
shot no-profiles-dismissed
close_page
cookie_mark
open_page "$(url /read)"
read_cookies="$(cookies_of /read | tr '\n' '|')"
log "no-profiles: cookies of /read: $read_cookies"
case "$read_cookies" in *lynket_probe=n*) pass "no-profiles: the normal cookie is kept" ;; *) nope "no-profiles: the normal cookie is lost" ;; esac
close_page

# links: what each link hands to another app, and the page stays.
open_page "$(url /links.html)"
link() {
  # $1 link text, $2 the data the handed-on intent must have ("" = nothing may be handed on)
  mark
  tap_text "$1" || { nope "links: no '$1' on the page"; return; }
  sleep 2
  local events handoff
  events="$(since)"
  handoff="$(echo "$events" | grep '"event":"handoff"' | head -1)"
  if [ -z "$2" ]; then
    [ -z "$handoff" ] && pass "links: '$1' hands nothing to another app" || nope "links: '$1' handed on $handoff"
  else
    case "$handoff" in
      *"\"data\":\"$2\""*BROWSABLE*) pass "links: '$1' hands $2 to another app with BROWSABLE" ;;
      *) nope "links: '$1' handed on '$handoff', want $2 with BROWSABLE" ;;
    esac
    case "$handoff" in *'"component"'* | *'"selector"'*) nope "links: '$1' passed on a component or selector" ;; esac
  fi
  on_screen "Mail link" && pass "links: the page stays after '$1'" || nope "links: the page went after '$1'"
}
link "Mail link" "mailto:check@example.org"
link "Phone link" "tel:5551234"
link "App link" "tel:5551234"
link "Unknown link" ""
shot links-after
close_page
# The simulator's web view reports every navigation as made with a tap, also a page script's own
# (location = "mailto:..." with no tap at all), so a link opened with no tap is only logged here;
# the unit tests check that case.
mark
open_page "$(url '/links.html?auto=1')" "" 4
if [ -z "$(since | grep '"event":"handoff"')" ]; then
  log "NOTE links: a link opened with no tap hands nothing on"
else
  log "NOTE links: a link opened with no tap was handed on; the simulator counts a script's navigation as a tap (not shown here)"
fi
close_page
open_page "$(url /links.html)" incognito
mark
cookie_mark
tap_text "Web app link" || nope "links: no 'Web app link' on the page"
check "$(wait_text 'Cookie read' 10)" "Cookie read" "links: the web app link loads in the incognito page"
[ -z "$(since | grep '"event":"handoff"')" ] && pass "links: the web app link is handed to no other app" || nope "links: the web app link was handed on"
log "links: cookies of /read from the incognito page: $(cookies_of /read | tr '\n' '|') (shared without profiles)"
shot links-web-app-link
close_page

android-simulator logs --session "$S" --tail 200 2>/dev/null | grep -v -e 'Davey!' -e TIME_TICK > "$OUT/sim-app-log.txt"
log "RESULT $([ "$FAILS" -eq 0 ] && echo pass || echo "fail ($FAILS)")"
[ "$FAILS" -eq 0 ]
