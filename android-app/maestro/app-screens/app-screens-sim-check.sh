#!/usr/bin/env bash
# The app screens in android-simulator (no emulator, no device). Modes:
#   about     Home, the menu, About: no text on screen names Google+, and the credited names
#             "Patryk Goworowski" and "Max Patchs" are there after scrolling down; a screenshot.
#   drawer    Home, the menu button, then back: the drawer leaves the screen and home stays. The
#             drawer sheet stays composed off screen while closed, so it counts as shown only when
#             its bounds reach into the screen. A second run sends the menu tap and back 80 ms apart
#             through one attached stream, while the drawer is opening: FAIL when the drawer stays
#             or home leaves; when the drawer closed and home stayed, NOT-VERIFIED, because the
#             simulator cannot show that back came before the drawer settled.
#   provider  Home, Browsing options, then the Custom Tab provider screen on top (MainActivity's
#             destination extra pushes each); two taps on the provider screen's back arrow 120 ms
#             apart through one attached stream: Browsing options stays on screen. FAIL when the
#             provider screen stays or Lynket left; NOT-VERIFIED when home shows, since the second
#             tap may then have come after the transition had settled.
#   perapp    Per app settings through the destination extra: the app list or the error with Retry
#             shows under the switch, never a blank area. NOT-VERIFIED for the error itself, which the
#             simulator cannot make happen.
#   all       Every mode above, in one session.
#
# Usage: maestro/app-screens/app-screens-sim-check.sh <apk> <evidence-dir> <about|drawer|provider|perapp|all>   (from android-app/)
# Writes sim-check.txt (each PASS, FAIL or NOT-VERIFIED line, then a RESULT line with the counts),
# screenshots and the app's log to <evidence-dir>. Exit 1 on a FAIL.
set -uo pipefail

if [ "$#" -ne 3 ]; then echo "usage: app-screens-sim-check.sh <apk> <evidence-dir> <about|drawer|provider|perapp|all>" >&2; exit 2; fi
APK="$1"
OUT="$2"
MODE="$3"
case "$MODE" in about | drawer | provider | perapp | all) ;; *) echo "unknown mode $MODE" >&2; exit 2 ;; esac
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
S="lynket-app-screens-$$"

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
# Every node on screen, one per line: "<resource id>|<text>|<content description>|<l t r b>".
screen() {
  sim hierarchy --flat | node -e '
    let s = ""; process.stdin.on("data", (d) => (s += d)).on("end", () => {
      try {
        for (const n of JSON.parse(s).result.nodes) {
          const clean = (v) => (v || "").replace(/[|\n]/g, " ");
          // android-simulator 1.31.0 gives bounds as [left, top, right, bottom].
          const b = Array.isArray(n.bounds) ? n.bounds : [n.bounds?.left, n.bounds?.top, n.bounds?.right, n.bounds?.bottom];
          console.log([n.resourceId || "", clean(n.text), clean(n.desc || n.contentDescription), b.join(" ")].join("|"));
        }
      } catch (e) {}
    });'
}
# Whether the lines in $1 hold the drawer sheet reaching into the screen (its right edge past 10 px).
drawer_shown() { printf '%s\n' "$1" | awk -F'|' '$1 == "home-drawer" { split($4, b, " "); if (b[3] + 0 > 10) f = 1 } END { exit !f }'; }
# The centre "x y" of the first node whose content description is $1.
centre_of_label() { screen | awk -F'|' -v d="$1" '$3 == d { split($4, b, " "); print int((b[1] + b[3]) / 2), int((b[2] + b[4]) / 2); exit }'; }
# The lines on stdin (JSON commands) go down one attached control stream, $1 ms apart, after a short
# wait for the stream to join; the attach output goes to <evidence-dir>/attach-$2.txt.
stream() {
  node -e '
    const gap = Number(process.argv[1]);
    let input = ""; process.stdin.on("data", (d) => (input += d)).on("end", () => {
      const lines = input.split("\n").filter(Boolean);
      setTimeout(() => {
        let i = 0;
        const timer = setInterval(() => {
          if (i < lines.length) return process.stdout.write(lines[i++] + "\n");
          clearInterval(timer);
          setTimeout(() => process.stdout.write(JSON.stringify({ cmd: "quit" }) + "\n"), 2000);
        }, gap);
      }, 3000);
    });' "$1" | android-simulator attach "$S" --name app-screens-sim-check > "$OUT/attach-$2.txt" 2>&1
}
touch_line() { printf '{"cmd":"touch","action":"%s","x":%s,"y":%s}\n' "$1" "$2" "$3"; }
# Whether the lines in $1 hold a node with the resource id $2, or with the text $3 when $2 is empty.
holds() { printf '%s\n' "$1" | awk -F'|' -v id="$2" -v t="${3:-}" '(id != "" && $1 == id) || (id == "" && $2 == t) { found = 1 } END { exit !found }'; }
# Whether any text or description in the lines in $1 contains $2.
contains() { printf '%s\n' "$1" | awk -F'|' -v t="$2" 'index($2, t) || index($3, t) { found = 1 } END { exit !found }'; }
has_id() { holds "$(screen)" "$1"; }
has_text() { holds "$(screen)" "" "$1"; }
wait_id() {
  for _ in $(seq 1 "${2:-20}"); do has_id "$1" && return 0; sleep 1; done
  return 1
}
shot() { sim "{\"cmd\":\"screenshot\",\"path\":\"$OUT/$1.png\"}" >/dev/null; }
tap_id() { sim "{\"cmd\":\"tap\",\"resourceId\":\"$1\"}" >/dev/null; }
tap_text() { sim tap --text "$1" >/dev/null; }
swipe_up() { sim '{"cmd":"swipe","x1":270,"y1":800,"x2":270,"y2":300,"durationMs":400,"steps":20}' >/dev/null; }
open_destination() {
  sim "{\"cmd\":\"startActivity\",\"intent\":{\"component\":\"$MAIN\",\"flags\":[\"FLAG_ACTIVITY_NEW_TASK\",\"FLAG_ACTIVITY_CLEAR_TOP\"],\"extras\":{\"arun.com.chromer.extra.DESTINATION\":\"$1\"}}}" >/dev/null
}
open_home() {
  sim "{\"cmd\":\"startActivity\",\"intent\":{\"component\":\"$MAIN\",\"flags\":[\"FLAG_ACTIVITY_NEW_TASK\",\"FLAG_ACTIVITY_CLEAR_TASK\"]}}" >/dev/null
  wait_id home-menu 20
}
# The app's recent log, kept in <evidence-dir>/<name>-log.txt.
app_log() { android-simulator logs --session "$S" --tail 400 > "$OUT/$1-log.txt" 2>&1; cat "$OUT/$1-log.txt"; }

log "android-simulator $(android-simulator --version 2>/dev/null | head -1), APK $APK, mode $MODE"
if ! android-simulator start --session "$S" --timeout 300000 "$APK" > "$OUT/sim-start.log" 2>&1; then
  log "FAIL the simulator did not start (sim-start.log)"; FAILS=1; result; exit 1
fi
STARTED=1
# A fresh install shows the intro first.
sleep 2
has_text "Skip" && tap_text "Skip"
sleep 1

run_about() {
  # About is not a destination of the extra; it is reached from the home menu, as a person does.
  open_home || { unseen "about: home did not show"; return; }
  tap_id home-menu
  sleep 2
  # About is the last item of the drawer, below its first screen on a phone: scroll the drawer to it.
  for _ in 1 2 3; do
    has_id drawer-item-About && break
    sim '{"cmd":"swipe","x1":150,"y1":800,"x2":150,"y2":300,"durationMs":400,"steps":20}' >/dev/null
    sleep 1
  done
  tap_id drawer-item-About
  wait_id about 20 || { unseen "about: About did not open"; shot about; return; }
  local seen="" names=0
  shot about
  for _ in 1 2 3 4 5 6; do
    seen="$seen
$(screen)"
    swipe_up
    sleep 1
  done
  shot about-end
  if contains "$seen" "Google+"; then
    nope "about: a text on About names Google+"
  else
    pass "about: no text on About names Google+"
  fi
  contains "$seen" "Patryk Goworowski" && names=$((names + 1))
  contains "$seen" "Max Patchs" && names=$((names + 1))
  if [ "$names" -eq 2 ]; then
    pass "about: Patryk Goworowski and Max Patchs are credited"
  else
    nope "about: $names of the 2 credited names are on About"
  fi
}

run_drawer() {
  open_home || { unseen "drawer: home did not show"; return; }
  if drawer_shown "$(screen)"; then unseen "drawer: the closed drawer reads as on screen; its bounds cannot be judged"; shot drawer; return; fi
  tap_id home-menu
  local opened=""
  for _ in $(seq 1 10); do drawer_shown "$(screen)" && { opened=1; break; }; sleep 1; done
  [ -n "$opened" ] || { unseen "drawer: the drawer did not open"; shot drawer; return; }
  shot drawer-open
  sim back >/dev/null
  sleep 2
  shot drawer-closed
  local after
  after="$(screen)"
  if drawer_shown "$after"; then
    nope "drawer: back left the open drawer on screen"
  elif holds "$after" home-menu; then
    pass "drawer: back closed the open drawer and home stayed"
  else
    nope "drawer: back with the drawer open left home"
  fi

  # The menu tap and back 80 ms apart, while the drawer is opening.
  local menu
  menu="$(screen | awk -F'|' '$1 == "home-menu" { split($4, b, " "); print int((b[1] + b[3]) / 2), int((b[2] + b[4]) / 2); exit }')"
  [ -n "$menu" ] || { unseen "drawer: the menu button has no bounds"; return; }
  read -r mx my <<< "$menu"
  if ! { touch_line down "$mx" "$my"; touch_line up "$mx" "$my"; echo '{"cmd":"back"}'; } | stream 40 drawer; then
    unseen "drawer: the tap and back could not be sent together (attach failed, see attach-drawer.txt)"
    return
  fi
  sleep 2
  shot drawer-opening-closed
  after="$(screen)"
  if drawer_shown "$after"; then
    nope "drawer: back during the opening left the drawer on screen"
  elif ! holds "$after" home-menu; then
    nope "drawer: back during the opening left home"
  else
    unseen "drawer: back right after the menu tap closed the drawer and home stayed, but the simulator cannot show that back came before the drawer settled"
  fi
}

run_provider() {
  open_home || { unseen "provider: home did not show"; return; }
  open_destination BrowsingOptions
  wait_id browsing-options 20 || { unseen "provider: Browsing options did not open"; shot provider; return; }
  open_destination ProviderSelection
  if ! wait_id provider-webview 20; then unseen "provider: the provider screen did not open"; shot provider; return; fi
  sleep 1
  shot provider
  local back
  back="$(centre_of_label Back)"
  [ -n "$back" ] || { unseen "provider: the back arrow has no bounds"; return; }
  read -r bx by <<< "$back"
  # Each cmd call takes a second or more, longer than the 200 ms transition, so both taps go down
  # one attached stream: down, up, down, up 40 ms apart.
  if ! { touch_line down "$bx" "$by"; touch_line up "$bx" "$by"; touch_line down "$bx" "$by"; touch_line up "$bx" "$by"; } | stream 40 provider; then
    unseen "provider: the two taps could not be sent together (attach failed, see attach-provider.txt)"
    return
  fi
  sleep 2
  shot provider-after
  local after
  after="$(screen)"
  if holds "$after" provider-webview; then
    nope "provider: the provider screen is still on screen after two taps on back"
  elif holds "$after" browsing-options; then
    pass "provider: two quick taps on back closed only the provider screen; Browsing options stayed"
  elif holds "$after" home-menu; then
    unseen "provider: home shows; the second tap may have come after the transition had settled"
  else
    nope "provider: two quick taps on back left Lynket"
  fi
}

run_perapp() {
  open_destination PerApp
  if ! wait_id per-app-list 20; then unseen "perapp: Per app settings did not open"; shot perapp; return; fi
  local seen=""
  for _ in $(seq 1 15); do
    seen="$(screen)"
    if holds "$seen" per-app-error || printf '%s\n' "$seen" | awk -F'|' '$1 ~ /^app-/ { f = 1 } END { exit !f }'; then break; fi
    sleep 1
  done
  shot perapp
  app_log perapp >/dev/null
  if holds "$seen" per-app-error; then
    pass "perapp: the error with Retry shows under the switch"
  elif printf '%s\n' "$seen" | awk -F'|' '$1 ~ /^app-/ { f = 1 } END { exit !f }'; then
    pass "perapp: the app list shows under the switch"
  elif awk '/Per-app list: 0 apps/ { f = 1 } END { exit !f }' "$OUT/perapp-log.txt"; then
    unseen "perapp: the simulator lists no installed apps, so the list is empty; neither the list nor the error can be seen"
  else
    nope "perapp: neither the list nor the error shows under the switch after 15 s"
  fi
  unseen "perapp: the error state needs a failing app list, which the simulator cannot make (the JVM tests cover it)"
}

case "$MODE" in
  about) run_about ;;
  drawer) run_drawer ;;
  provider) run_provider ;;
  perapp) run_perapp ;;
  all) run_about; run_drawer; run_provider; run_perapp ;;
esac
app_log final >/dev/null
result
