<!-- sdlc:wf-rules v3 START - managed by sdlc-workflow; edit outside this fence -->
## Working in this repo (sdlc-workflow)

- `/wf` is the lifecycle entry point. Workflow artifacts live under `.ai/`; treat rendered or
  generated output as read-only — regenerate, don't hand-edit.
- Ground facts in real source instead of guessing: reach for **study-sources** before asserting
  how a library, framework, SDK, or API actually behaves.
- Durable per-workflow constraints (vetoes, preferences) go in `.ai/workflows/<slug>/decisions.yaml`
  as `steer` entries by the person. A steer or an answer that the person picked in the question tool is
  recorded with `decide add --by person` and the question as asked (`wf_decide` on Claude); one typed in the
  chat goes through `wf_person` in the main session. A rule for every workflow of the project is a project
  rule, written only by `rule add` (`wf_person` on Claude) on the person's words.
<!-- sdlc:wf-rules v3 END -->

## Android checks: never use an emulator

Build and test the app without ever using an Android emulator. This binds every agent, sub-agent and
unattended driver run in this repo. It replaces every instruction that says otherwise: the emulator
sections of a user-level `CLAUDE.md`, the device checks in `android-app/CLAUDE.md`, and any plan,
acceptance criterion, skill or script that asks for a device.

### Banned

- The `emulator` command, `android emulator`, `avdmanager`, and any `system-images` download
- Gradle managed devices (here `:lynket:generateBaselineProfile`) or CI actions that boot an emulator
- Genymotion, Waydroid, redroid and virtual devices in cloud labs
- Physical phones, cloud devices, or uploading the APK anywhere, unless the person approves it

If only an emulator could check something, don't work around this. Report it as "Not verified".

### Allowed tools (these are not emulators)

- JUnit and Robolectric: logic and Android framework code
- Preview renders: `android preview list`, then `android preview render --fqn <name>`. Alternative:
  `compose-render render --json --filter <name>` (github.com/yschimke/compose-ai-tools)
- Roborazzi: screenshot regression tests
- android-simulator (github.com/yschimke/android-simulator): the default for running the app. Not for
  Intel Macs.
- apksim (github.com/aglose/apksim only, ignore copies): androidTest suites. Native on Apple Silicon,
  Docker on Linux.
- Google's droidsim via `asim` (github.com/tajchert/asim): optional second opinion. Apple Silicon or
  Linux x86_64 only.

### Setup

1. Detect the OS, CPU, Java and Android SDK, and the project's real module, variant and task names.
2. Check what's installed. Propose the fewest tools needed and wait for the person's approval before
   installing.

On the main Windows 11 x64 PC, android-simulator 1.31.0 is installed: don't install or update anything
there. The app module is `:lynket`, the variant `debug`, and the instrumentation runner
`arun.com.chromer.HiltTestRunner`.

### Running the app

- Run `android-simulator` by that name, from Git Bash or PowerShell. On the Windows PC it is a wrapper in
  `~/.local/bin` that works around a command-line length limit. Never start the tool's own launcher in
  `~/.local/share/android-simulator`: it crashes with "CreateProcess error=206" or "Connection reset".
- Never use `android-simulator remote` or `--server`: they use a hosted service. Never upload the APK.
- Starting takes from 7 seconds to over 3 minutes. Run at most two sessions at once, and none while
  something is being timed. `android-simulator sessions` lists what's running.

In Git Bash, from `android-app/`:

```sh
./gradlew :lynket:assembleDebug
APK=lynket/build/outputs/apk/debug/lynket-debug.apk
export COMPOSE_PREVIEW_CHROMIUM="C:/Program Files/Google/Chrome/Application/chrome.exe"
S=<a session name only you use>
android-simulator start --session $S --timeout 300000 "$APK"
android-simulator cmd --session $S hierarchy --flat
android-simulator cmd --session $S tap --text "Skip"
android-simulator cmd --session $S '{"cmd":"startActivity","intent":{"component":"arun.com.chromer.browsing.webview.WebViewActivity","action":"android.intent.action.VIEW","data":"<url>"}}'
android-simulator cmd --session $S '{"cmd":"screenshot","path":"C:/full/path/screen.png"}'
android-simulator logs --session $S --tail 100
android-simulator stop --session $S
android-simulator check "$APK" --out lynket/build/simulator-check
```

`COMPOSE_PREVIEW_CHROMIUM` matters: without it the tool doesn't find Chrome on Windows and every web page
stays blank. `check` runs the common checks (dark theme, font size, rotation, offline and more).

### Instrumented tests

```sh
./gradlew :lynket:assembleDebugAndroidTest
TEST=lynket/build/outputs/apk/androidTest/debug/lynket-debug-androidTest.apk
android-simulator "$APK" --instrument "$TEST" --device phone
```

On Apple Silicon, use `apksim --instrument "$TEST" "$APK"` instead.

Don't run `connectedAndroidTest`, `connectedDebugAndroidTest` or `installDebug`. Don't run the scripts in
`android-app/maestro/` that take a serial unless it belongs to a simulator you started. android-simulator's
adb mode can appear as `emulator-5554`, so never use that serial unless you started it.

### What the simulator can't show here

Report these as "Not verified":

- Incognito pages keeping their own cookies and storage: the simulator has no WebView profiles. It behaves
  like an old WebView, so it shows the fallback for those.
- Native bubbles: the two tests in `NativeBubbleSystemTest` fail in android-simulator 1.31.0, because the
  simulated phone reports bubbles as off after the test turns them on. Don't change the tests to pass there.
- File pickers of web pages: in a trial on 2026-12-26, tapping a page's upload field opened no picker and
  logged no event. The cause isn't known.
- Behaviour that differs between Android or WebView versions on real devices.

On a fresh install, `check` exits 1 with one expected failure, `navigation`: Skip ends the intro for good, so
Back doesn't return to it. Treat any other failure as real until you know its cause.

### For every UI change

1. Keep screens stateless: pass in state and callbacks, not a ViewModel.
2. Write previews for loading, content, empty, error, dark theme and large font, where they apply.
3. Render them, open the images and look. A successful render is not a visual check.
4. Fix and re-render until it's right.
5. Run the app in a simulator, go through the changed flow and read the logs.
6. Add or update tests for the changed behaviour.

### Rules

- Find elements by label or test tag, not coordinates. Re-read the screen after it changes.
- Stop every simulator session you start, and none that you didn't.
- Open every screenshot and look at it. A command that succeeds is not a visual check.
- Never skip or weaken a test, or re-record reference screenshots, just to get a pass.
- If a command fails, read its `--help`. After three failed attempts, stop and tell the person what you
  tried.

### Before saying you're done

Run lint, unit tests, screenshot tests, the debug build, `android-simulator check` and the instrumented
tests. Here the Gradle part is:

```sh
./gradlew :lynket:lintDebug :lynket:testDebugUnitTest :disk-cache:testDebugUnitTest :lynket:verifyRoborazziDebug :lynket:assembleDebug
```

Then report:

- **Changed:** what you changed
- **Verified:** each check you actually ran, the tool and the real result
- **Not verified:** what's left, and what would verify it

Say "passes in android-simulator" (or the simulator you used), never "works on Android". "Not verified"
always includes real performance, real Play services and sign-in, push notifications, camera, Bluetooth and
biometrics: they need a physical phone.
