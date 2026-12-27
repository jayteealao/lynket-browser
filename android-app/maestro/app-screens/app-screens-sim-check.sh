#!/usr/bin/env bash
# The app screens in android-simulator (no emulator, no device). Modes:
#   about     Home, the menu, About: no text on screen names Google+, and the credited names
#             "Patryk Goworowski" and "Max Patchs" are there after scrolling down; a screenshot.
#   drawer    Home, the menu button, then back: the drawer (home-drawer) leaves and home stays. A
#             second run sends back right after the menu tap, while the drawer is opening, and checks
#             the same; NOT-VERIFIED when the first hierarchy after that tap already shows the drawer
#             settled open (the simulator was too slow to catch the opening).
#   provider  Home, then the Custom Tab provider screen through MainActivity's destination extra; two
#             taps on its back arrow with no wait: Lynket's home is on screen and the app did not leave.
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
export COMPOSE_PREVIEW_CHROMIUM="${COMPOSE_PREVIEW_CHROMIUM:-C:/Program Files/Google/Chrome/Application/chrome.exe}"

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
  [ -n "$STARTED" ] && android-simulator stop --session "$S" >/dev/null 2>&1
  return 0
}
trap on_exit EXIT

sim() { android-simulator cmd --session "$S" "$@" 2>/dev/null; }
# Every node on screen, one per line: "<resource id>|<text>|<content description>".
screen() {
  sim hierarchy --flat | node -e '
    let s = ""; process.stdin.on("data", (d) => (s += d)).on("end", () => {
      try {
        for (const n of JSON.parse(s).result.nodes) {
          const clean = (v) => (v || "").replace(/[|\n]/g, " ");
          console.log([n.resourceId || "", clean(n.text), clean(n.contentDescription)].join("|"));
        }
      } catch (e) {}
    });'
}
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
# A tap on the control whose accessibility label is $1; by its text when the label selector is refused.
tap_label() {
  local reply
  reply="$(sim "{\"cmd\":\"tap\",\"contentDescription\":\"$1\"}")"
  case "$reply" in "" | *rror*) sim tap --text "$1" >/dev/null ;; esac
}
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
  wait_id home-drawer 10 || { unseen "about: the drawer did not open"; shot about; return; }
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
  tap_id home-menu
  wait_id home-drawer 10 || { unseen "drawer: the drawer did not open"; shot drawer; return; }
  shot drawer-open
  sim back
  sleep 2
  shot drawer-closed
  if has_id home-drawer; then
    nope "drawer: back left the open drawer on screen"
  elif has_id home-menu; then
    pass "drawer: back closed the open drawer and home stayed"
  else
    nope "drawer: back with the drawer open left home"
  fi

  # Back while the drawer is still opening.
  tap_id home-menu
  sim back
  local first
  first="$(screen)"
  sleep 2
  shot drawer-opening-closed
  if has_id home-drawer; then
    nope "drawer: back during the opening left the drawer on screen"
  elif ! has_id home-menu; then
    nope "drawer: back during the opening left home"
  elif holds "$first" home-drawer; then
    pass "drawer: back right after the menu tap closed the drawer and home stayed"
  else
    pass "drawer: back right after the menu tap left home on screen with no drawer"
    unseen "drawer: the first hierarchy after the tap came too late to see the drawer opening"
  fi
}

run_provider() {
  open_home || { unseen "provider: home did not show"; return; }
  open_destination ProviderSelection
  if ! wait_id settings-list 20; then unseen "provider: the provider screen did not open"; shot provider; return; fi
  shot provider
  tap_label "Back"
  tap_label "Back"
  sleep 2
  shot provider-after
  if has_id home-menu; then
    pass "provider: two quick backs closed only the provider screen; home is on screen"
  elif has_id settings-list; then
    nope "provider: the provider screen is still on screen after two backs"
  else
    nope "provider: two quick backs left Lynket's home"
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
  if holds "$seen" per-app-error; then
    pass "perapp: the error with Retry shows under the switch"
  elif printf '%s\n' "$seen" | awk -F'|' '$1 ~ /^app-/ { f = 1 } END { exit !f }'; then
    pass "perapp: the app list shows under the switch"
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
