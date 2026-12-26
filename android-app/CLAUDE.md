# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

Lynket is an Android browser application that provides custom tabs functionality, web heads (bubble-style browsing), and article reading modes. The project is a multi-module Gradle build:

- **lynket**: The application module. Hilt is the only dependency injection system.
- **disk-cache**: A Kotlin disk LRU cache library for Parcelable values (website and article caches).
- **benchmark**: Macrobenchmarks for link-open start-up and web head drag (runs against the `benchmark` build type of `:lynket`).
- **baselineprofile**: Generates the app's Baseline Profile (a link open and the home screen); the profile ships in every non-debug build.

## Build Configuration

### Prerequisites

- JetBrains Runtime 21 (Android Studio's bundled JBR qualifies). `gradle/gradle-daemon-jvm.properties` asks for it, and Gradle runs on a matching local JDK whatever `JAVA_HOME` names; it downloads none. Gradle finds JDKs in `JAVA_HOME`, the usual install folders, `~/.jdks` and `~/.gradle/jdks`, but not inside Android Studio; if it reports no match, add `org.gradle.java.installations.paths=<Android Studio>/jbr` to `~/.gradle/gradle.properties`. To change the version, run `./gradlew updateDaemonJvm --jvm-version=<n> --jvm-vendor=JETBRAINS`.
- Android SDK with platform `android-37` (compileSdk) and build-tools 36.0.0 or later.

### Toolchain

- **Android Gradle Plugin**: 9.4.1, with AGP's built-in Kotlin (no `org.jetbrains.kotlin.android` plugin).
- **Gradle**: 9.8.1 (wrapper), from the `-all` distribution, which the wrapper checks against `distributionSha256Sum` in `gradle/wrapper/gradle-wrapper.properties` when it downloads. A version change takes the new sum from `https://services.gradle.org/distributions/gradle-<version>-all.zip.sha256`, for example `./gradlew wrapper --gradle-version <v> --distribution-type all --gradle-distribution-sha256-sum <sum>`.
- **Kotlin**: 2.4.21. AGP 9 brings KGP 2.2.10; the Kotlin plugins in the root `build.gradle.kts` `plugins {}` block (parcelize, serialization, the Compose compiler, all at the catalog's `kotlin` version) and KSP put KGP 2.4.21 and the KSP Gradle plugin on the build classpath, so there is no `buildscript` block.
- **KSP**: 2.3.12. Hilt 2.60.1 and Room 3 (`androidx.room3` 3.0.3, Gradle plugin `androidx.room3`) run on KSP. There is no kapt; `scripts/check-compose-only.sh` fails if kapt, the Kotlin Android plugin or an AGP opt-out flag comes back.
- **gradle.properties**: AGP 9 defaults (non-transitive and final R class, optimized resource shrinking, Hilt's install-in check). Jetifier is off; no dependency needs it. The configuration cache is on, and any configuration-cache problem fails the build (`org.gradle.configuration-cache.problems=fail`); fix the problem rather than switching to `warn`.
- **SDK levels**: compileSdk 37 (Compose BOM 2026.09.00 / Compose UI 1.12 needs it), targetSdk 36, minSdk 24. Do not raise targetSdk to 37.
- **Release build**: the release build type turns on R8 code and resource shrinking with AGP's `optimization { enable = true }` block (`keepRules.includeDefault` keeps `proguard-android-optimize.txt`); the benchmark build type copies it through `initWith`. App keep rules live in `lynket/src/main/keepRules/` as `*.keep` files (AGP ignores any other extension there); `lynket/build/outputs/mapping/release/configuration.txt` shows the merged rules.
- **Libraries**: Compose BOM 2026.09.00, Coil 3.6.3, Robolectric 4.17 (tests run at API 36, the targetSdk, set once in `lynket/src/test/resources/robolectric.properties`; a test pins another level with `@Config(sdk = [...])` only on purpose, such as `WindowThemeParityTest` at API 30), Roborazzi 1.77.0, Baseline Profile plugin and Macrobenchmark 1.5.0, ProfileInstaller 1.4.1.
- **Back handling**: targetSdk 36 turns on predictive back, and the system no longer calls `onBackPressed`. Use `OnBackPressedDispatcher` callbacks.

### Gradle Commands

**Never use an emulator.** "Android checks: never use an emulator" in the root `AGENTS.md` overrides every device step in this file. Commands below that boot an emulator or a Gradle Managed Device are banned, and those that take a serial may run only against a simulator you started. Report what only an emulator could check as "Not verified".

Run from `android-app/`:
- `./gradlew :lynket:assembleDebug` - Build the debug APK
- `./gradlew :lynket:testDebugUnitTest` - Run the JVM unit tests; Compose UI tests also run the accessibility checks of `AccessibilityChecksRule` (`ui/accessibility/AccessibilityChecks.kt`, whose KDoc says what they check)
- `./gradlew :lynket:verifyRoborazziDebug` - Compare the screenshot goldens (`lynket/src/test/screenshots`); `recordRoborazziDebug` records them again. `ThemeMatrixGoldenTest` draws every screen in the light, dark and black themes at a phone and a fold size
- `bash scripts/check-compose-only.sh` - Fails on an XML layout other than the Custom Tab bottom bar's RemoteViews layout, a menu or preference XML, a View, Fragment or Adapter subclass, `setContentView` with a layout, kapt, an AGP opt-out flag, or a JVM Compose UI test without `AccessibilityChecksRule`
- `./gradlew :disk-cache:testDebugUnitTest` - Run the disk cache tests: the journal format, and parcels and lists written by earlier releases read back at API 24, 33 and 36 with the version check
- `./gradlew :lynket:assembleBenchmark :benchmark:assembleBenchmark` - Build the minified benchmark app and the benchmarks
- `./gradlew :lynket:installDebug` - Install the debug build on a device
- `./gradlew :lynket:assembleRelease -Plynket.composeReports=true` - Writes the Compose compiler stability reports and metrics to `lynket/build/compose_compiler/`
- `./gradlew :lynket:lintDebug` - Lint; it fails on any issue not listed in `lynket/lint-baseline.xml`
- `bash maestro/release/release-check.sh <serial> <dir>` - The minified release build on an emulator: signs a copy of the release APK with the SDK debug key, then checks a link in a Custom Tab, the reader through the Article tile, a web head through the Web heads tile and the History list from the home menu, with no crash (`SKIP_BUILD=1` reuses the last `assembleRelease` output; stops if `arun.com.chromer` is already installed, and uninstalls its own install)
- `bash maestro/release/per-app-upgrade-check.sh <serial> <dir> <paper-APPS.tar>` - The release build reads the per-app rules release 2.1.3 saved with PaperDB (Kryo through R8): needs `adb root` (a `google_apis` or `default` emulator image) and the `seed/paper-APPS.tar` that `upgrade-check.sh` writes; checks the migration report and the crash buffer. It fails on today's release build: R8 makes the constructors of Paper's `io.paperdb.PaperTable` public (`-allowaccessmodification` from the default optimize rules), so Kryo cannot build the table and all three 2.1.3 records read as `failed` in `report.tsv` (the release build loses 2.1.3 per-app rules until that is fixed). Until then, compare its `report.tsv` with the untrimmed release build's: the same three `failed` lines and nothing new failing
- `"$ANDROID_HOME/build-tools/36.1.0/zipalign" -c -P 16 -v 4 lynket/build/outputs/apk/release/lynket-release-unsigned.apk` - Checks that the release APK's native libraries are 16 KB page aligned (build-tools 36 or later; prints "Verification successful")
- `./gradlew :lynket:generateBaselineProfile` - Regenerate the Baseline Profile into `lynket/src/main/generated/baselineProfiles/` on a Gradle Managed Device (API 36, Google Play image, `pixel6Api36` in `baselineprofile/build.gradle.kts`) that Gradle creates and boots itself; no adb device is used. Needs the x86_64 emulator with hardware acceleration (WHPX/Hyper-V on Windows); the first run creates the device (about 1.9 GB image download if the image is not installed). The profile build keeps class names (`lynket/src/nonMinifiedRelease/keepRules/`). Commit both files
- `bash maestro/charter/charter-check.sh <phone> <fold> <dir>` - The whole path of a user who updates from release 2.1.3: the update on the phone, a link through the intercept activity, a Chrome Custom Tab with the bottom bar, the Lynket options sheet, web heads through the permission explainer, the drag recording, a native bubble, History from the drawer (read against the database) and the 2.1.3 pinned shortcut; then the update, the drag recording and History on the fold. Each step writes PASS or FAIL to `charter.txt`
- `bash maestro/upgrade/upgrade-check.sh <serial> <dir>` / `maestro/upgrade/tile-check.sh` - Device checks that settings and per-app rules survive an update from release 2.1.3 and that the web heads tile reaches every reader (debug build; it dumps both stores with the debug-only `StoreDumpReceiver`)
- `bash maestro/upgrade/link-source-check.sh <serial> <dir>` - After the upgrade check: no app-detection service or notification, and a link from a blacklisted app follows its per-app rule
- `bash maestro/browsing/app-colour-check.sh <serial> <dir>` - Five links from one app in one process look for its toolbar colour once: builds a small white app from `maestro/browsing/fixtures/no-colour-app/` with the SDK tools (`--build-fixture <dir>` only builds it), seeds `maestro/seed/app-colour.xml` (the toolbar takes the colour of the app), sends five links from it and counts the look-up lines of the app's process through lazylogcat; checks one process and no crash, and records the stored colour (debug build; `./gradlew :lynket:assembleDebug` first)
- `bash maestro/upgrade/history-check.sh <serial> <dir>` - Device check that 500 history rows of release 2.1.3 (5 written by the app, 495 appended in its format) survive an update and show in the History screen
- `bash maestro/webheads/webheads-check.sh <serial> <dir> <head|permission|bubble|refused|restart|rotation|resnap|fling|speech|trash|aggressive|bubble-minimize|page-state|page-state-worst|page-state-speech>` - Web heads on a device, one mode per run (the header comment of the script describes each mode, `aggressive` and `bubble-minimize` included):
  - `head`: A head and the trash window and their removal
  - `permission`: The permission explainer, the special-use foreground start and the tab fallback when the start is refused
  - `bubble`: A native bubble that opens its page
  - `refused`: With web heads chosen and the overlay permission denied, a link opens in a tab and no settings page opens (restores the permission on exit)
  - `restart`: A start with no link stops at once, and after the app's process is killed with a head open, the restarted service leaves no web heads notification and no head
  - `rotation`: Two heads resting on the left at 70 % of the height in portrait; after a turn to landscape a new link spawns its head on the left edge at the same share of the height (restores the rotation settings)
  - `resnap`: Three heads on the right at half the height, then six at 90 % on the left; after each turn to landscape every head rests on the same edge inside the screen at the same share of the height (restores the rotation settings)
  - `fling`: At the phone's width and on a 1280 dp window, the same flick from the middle snaps the head to the edge it points to, both ways (restores the size and density)
  - `speech`: With three heads open, a dump of every window shows the front head described as "Web head: <title>, 1 of 3", with the page state word after it when one is known (", loaded")
  - `trash`: With a head held in a drag, a dump of every window shows the trash as "Close target", "Release to close" while the head is on it and not after it leaves; the trash window takes touches only while it shows (with TalkBack installed it also probes whether a held drag still moves the head with TalkBack on, and restores the accessibility services and the navigation mode), and records what the vibrator service saw of the ticks
  - `page-state`: A link to a page that `maestro/webheads/slow-page-server.py` (a local server through `adb reverse`, whose `/slow?s=<seconds>&id=<n>` pages take that long to arrive) holds for 6 s: screenshots every 500 ms show the head's ring turning and its fill faded while the page loads, and the head still and full from 1 s after it finished (`HTTPBIN=1` uses `https://httpbin.org/delay/5`; needs Pillow)
  - `page-state-worst`: Five slow links held 25 s; with the stack at rest, `dumpsys gfxinfo` frame stats over 5 s show only one head window drawing, and on a phone its 95th percentile frame time within one refresh interval (written as a floor on an emulator), with the refresh rate and the host load
  - `page-state-speech`: A link that `slow-page-server.py` holds 20 s (under the 30 s limit after which a head turns unknown): a dump of every window shows the head described as "Web head: <title>, 1 of 1, loading" while it loads and ", loaded" after its "Head page ... Loaded" log line, and an accessibility events capture around the finish counts the head's content-description change events (logged, never failing); a link to a local port with no server gives ", page did not load". With TalkBack installed it turns TalkBack on by adb, taps a new loading head so TalkBack's focus moves to it, keeps TalkBack's log while the page loads and after it finished, and restores the accessibility services on exit
- `bash maestro/webheads/bubble-guidance-check.sh <serial> <dir> <selected|none|device|notifications|all|setup|talkback|overlay|service>` - Native bubbles and web heads that Android refuses: with the bubble setting at selected, none, the device switch off or notifications off, a link opens in a tab with the message and Open Settings opens the matching Android page; with web heads chosen and the overlay permission denied, a link opens in a tab with "Web heads need Display over other apps" and Open Settings opens "Display over other apps"; with service, the same for a link sent straight to the web heads service after the permission is denied (the debug build exports the service to the shell): the tab and the message, no head, the service stopped; no settings page opens before the tap; with all, ten links bubble with no message; the Browsing mode setup explains "All conversations can bubble" and shows the new setting on return; with TalkBack on, the message stays past 15 s and Back closes it (restores the settings it changed, including the overlay permission and "Time to take action", which it sets to a minute for the slow dumps)
- `bash maestro/webheads/overflow-probe.sh <serial> <dir> <dismiss|return|limits|registry|close|close-stack|close-x|close-last|close-icon|count|count-long|shade|story|dont-bubble>` - Native bubbles past the stack limit, on an emulator only: it refuses any other serial, and each mode reinstalls the debug build. Needs adb, curl and python with Pillow. The header of the script says what each mode does, and `docs/native-bubble-overflow.md` holds the results
- `ANDROID_SERIAL=<emulator serial> ./gradlew :lynket:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=arun.com.chromer.bubbles.system.NativeBubbleSystemTest` - Native bubbles against an emulator's own notification service (API 34, booted headless with `-gpu host`): a posted bubble gets Android's bubble flag, and a bubble Android refuses opens its link in a tab. It changes the device's bubble settings through the shell, so run it on an emulator
- `bash maestro/webheads/context-events-check.sh <serial> <dir>` - The web head list and the head colour on a device: two heads, the colour set in Look and feel repaints them (pixel count on a screenshot, needs Pillow), then open, share, close one and close all from the list, and close all from the notification; restores the colour and the browsing mode (debug build; serves `maestro/reader/fixtures/`)
- `bash maestro/webheads/drag-check.sh <serial> <dir>` - Records drag, fling, edge snap, trash, queue, list and tap; a person watches `drag.mp4` and signs `feel-checklist.md` (rows 11-13: the trash ticks, felt on a real phone)
- `bash maestro/webheads/charter-check.sh <serial> <dir>` - From a 2.1.3 install: upgrade, a link in a tab, web heads turned on through the explainer, the drag check and a native bubble
- `bash maestro/shell/shell-check.sh <serial> <dir> <intro|seed-recents|captures|offline|back-gesture|deeplink>` - Home and first run on a device: the intro once on a fresh install, captures of every shell screen, the offline message, a held back swipe from About, Tips and the drawer, and a web link handed to the launcher (intro, captures and offline reinstall the debug build)
- `bash maestro/shell/link-slide-check.sh <serial> <dir> <slide|off|double-tap>` - The motion of the screens a link opens: `slide` takes frames on the device at a tenfold animation scale of the link error screen sliding up over a still home, Back sliding it down, a held edge swipe dragging it down, a valid link (home stays still until the Custom Tab covers it) and the reader rising from the bottom and leaving through it; `off` shows each screen settled on its first frame with animations off; `double-tap` taps History and the Tabs button inside one transition, then runs `double-tap.yaml`, and one Back must show home. Writes `<mode>.txt`, `<mode>.mp4`, `frames/` and stills, and restores the animation scales and the reverse port (serves `maestro/reader/fixtures/`)
- `bash maestro/settings/settings-check.sh <serial> <dir>` - Every settings screen at every scroll position, the rows and dialogs, the per-app loading list and search, and the no-provider state with Chrome disabled (enabled again on exit), then a link in a Custom Tab
- `bash maestro/shell/legacy-2.1.3-captures.sh <serial> <dir>` - Reference captures of release 2.1.3's intro, changelog, home, menu, About and Tips (installs the existing 2.1.3 APK, then removes it)
- `bash maestro/browsing/browsing-check.sh <serial> <dir> <legacy|captures|entry-points|amp-error|bottom-bar|recreate>` - The browsing dialogs are Compose (`ui/browsing/`: the Lynket options sheet, New tab, the AMP lookup with its offline error, the shortcut creator; Open with uses `AppPickerSheet`); `ChromerOptionsActivity`, `OpenIntentWithActivity`, `NewTabDialogActivity`, `AmpResolverActivity` and `HomeScreenShortcutCreatorActivity` stay and each host one of them on `Theme.Lynket.Translucent`. Custom Tab menu, action button and bottom-bar callbacks are mutable, explicit PendingIntents (`browsing/customtabs/CallbackPendingIntents.kt`) so Chrome can add the page address and the clicked view; receivers read it with `browsingUrl()`. Chrome's bottom-bar views have no resource ids in a UI dump, so the check taps them by label. A tile click only registers with Quick Settings open (`cmd statusbar expand-settings` first)
- `bash maestro/browsing/link-open-timing.sh <serial> <dir> <webview|bubble> [runs=10]` / `... compare <before.tsv> <after.tsv>` - The time from a link intent to the first page finish of the web view page (the debug build's first `Page finished` line), over cold opens: `webview` turns Web View mode on (off again on exit), `bubble` needs a prior `webheads-check.sh <serial> <dir> bubble` and taps the bubble as soon as it shows; rows go to `<dir>/<mode>.tsv`, and `compare` prints the medians and PASS when each after median is at most 1.05 times its before median (exit 1 on FAIL). Measure both builds in one quiet window (no other emulator, no Gradle daemon), on the same device and build type (serves `maestro/reader/fixtures/`)
- `bash maestro/browsing/error-page-check.sh <serial> <dir> <offline-bubble|offline-webview|certificate|subframe|worst|retry-bubble|retry-webview|retry-offline|retry-certificate|retry-local>` - A page that did not load, one mode per run: offline in a bubble (after `webheads-check.sh <serial> <dir> bubble`) and in Web View mode, a certificate error, a frame or a site's own 404 that keeps the page, a very long address in a short window, and Retry online, still offline, on a certificate error and on a local port. Each mode writes `<mode>.png`, `<mode>.xml`, `<mode>-crash.txt` and PASS or FAIL in `error-page.txt`, restores what it changed (airplane mode, the screen size, the browsing mode), and fails when the bar shows the web view's own error title. The header comment of the script gives each mode's steps and its settings (`CERT_URL`, `CERT_LOCAL`, `HTTPBIN`, `RETRY_URL`, `RETRY_TITLE`, `PULL`)
- `bash maestro/browsing/bubble-menu-check.sh <serial> <dir> <full-window|item <name>|audit-menu|audit-action|audit-bar|audit-bar-off|hidden|site-colour>` - The menu and the bars of a page in a native bubble, one mode per run: `full-window` (after `webheads-check.sh <serial> <dir> bubble`) checks Open in full window, the audit modes test each item of the menu and the bottom bar in a bubble and write `bubble-menu-audit.tsv`, `hidden` checks that a bubble hides what the table says, and `site-colour` checks the bars of a bubble in the site's colour. The audit and site-colour modes clear the app's data and set up native bubbles themselves. The header comment of the script gives each mode's steps, settings and evidence files. The table in `lynket/src/test/resources/bubble-menu-audit.tsv` is the source of the items a bubble hides (`HIDDEN_IN_A_BUBBLE` in `browsing/menu/MenuDelegate.kt`), and `BubbleMenuAuditTest` fails when the code and the table differ; a new device row that says misbehaves hides the item in a bubble only
- `bash maestro/browsing/website-extra-check.sh <serial> <dir>` - The page's Website extra on a device: two web heads, a tap opens the front one in a Custom Tab, the web head list closes one site, and Web View mode opens a page in `WebViewActivity`; restores the browsing mode and the Web View choice (debug build; serves `maestro/reader/fixtures/` like the reader check)
- `bash maestro/settings/main-thread-check.sh <serial> <dir>` - Main-thread disk waits in the debug build: with StrictMode on, it drives settings, per-app rules, History, a link in a Custom Tab and in Web View mode, the four tiles, the home's search engine, a web head tap and the reader's Open full page with the website-coloured toolbar, and a first start after the app data is cleared, then writes each section's `MainThreadWait` and StrictMode lines and `counts.tsv` (`ONLY=<section>` runs one section; reinstalls the debug build)
- `bash maestro/browsing/transition-check.sh <serial> <dir> <tag>` - The Custom Tab opening animation (Look and feel > Opening animation): at a tenfold system animation scale it opens a fixture page with the animation off, Slide Right and Slide Up, takes JPEG frames on the device and writes per frame where the tab's toolbar sits (`frames.tsv`, `summary.txt`) plus one screen recording per case; restores the scale and the setting
- `bash maestro/browsing/sheet-check.sh <emulator-serial> <dir> <phone|wide|widths|off|fallback>` - "Open as a sheet" in Slide over, on an emulator only (it refuses any other serial): `phone` a bottom sheet at half the height over Settings, a tap above it that does not reach Settings, and the close on a quick drag down (a tap outside is only noted: current Chrome keeps the sheet open on it); `wide` a side sheet on a window 600 dp wide or more; `widths` a side sheet at 1400 px, a bottom sheet at 1000 px and with the side sheet option off; `off` a full-screen tab and the debug launch log line `sheet=false`; `fallback` a full-screen tab with no message from a provider without sheets (`APK=<path>` installs it, `PROVIDER=<package>` picks it). Seeds `maestro/seed/sheet-on*.xml`, serves `maestro/reader/fixtures/`, writes PASS or FAIL to `sheet.txt`, and restores Chrome's first run, the screen size and the reverse port
- `bash maestro/browsing/ephemeral-check.sh <emulator-serial> <dir> <ephemeral|webview>` - Incognito links in Slide over with full incognito mode on, on an emulator only (it refuses any other serial): `ephemeral` a browser with ephemeral tabs (Chrome on a current Play image) opens the link in Chrome with the debug launch log line `ephemeral=true`, and after the tab closes Chrome sends no cookie of it and its History does not list it (`maestro/browsing/cookie-server.py`, through `adb reverse`, logs the cookies; a control visit in Chrome proves it sees a kept cookie); `webview` a browser without them (an older Chrome, named by `maestro/seed/incognito-full-provider.xml`; `APK=<path>` installs it) opens the link in Lynket's web view with no message. Records Chrome's version and whether it declares ephemeral browsing, writes PASS or FAIL to `ephemeral.txt`, and restores Chrome's first run, the reverse port and the app's data
- `bash maestro/reader/reader-check.sh <serial> <dir> <legacy|captures|error|image|webview|refresh|bubble|recreate>` - The article reader, the image viewer and the web view are Compose (`ui/reader/`, `ui/webview/`); `ArticleActivity`, `ImageViewActivity`, `WebViewActivity` and `EmbeddableWebViewActivity` keep their names and each host one screen. The reader and the web view share one menu model (`browsing/menu/MenuDelegate`: `menuItems()`, `bottomBarItems()`, `handleItemSelected`) and one top-bar and bottom-bar component (`ui/browsing/BrowsingBars.kt`). The web view's WebView is a View inside an `AndroidView`, wrapped by a `SwipeRefreshLayout` (Compose's `PullToRefreshBox` gets no nested scroll from the WebView, so a pull never reaches it); the manifest handles rotation, fold, bubble resize and night mode for both web view activities, so the page and its history stay, and `saveState` covers process death (one `WebView created` log line per instance). The check serves `maestro/reader/fixtures/` from this host with `python -m http.server` on a free port and reaches it through `adb reverse`, so every run reads the same article (legacy and captures reinstall the debug build). `refresh` pulls down on `long.html` three times at the top (one reload each) and three times inside the page (no reload, the page scrolls) and writes `refresh.tsv`
- `bash maestro/history-tabs/history-tabs-check.sh <serial> <dir> <legacy|captures|clear-all|tabs-reorder|back-gesture|worst|motion|motion-off>` - History and Tabs are Compose screens (`ui/history/`, `ui/tabs/`); `HistoryActivity` and `TabsActivity` stay as shortcut targets and each host one of them. `legacy` takes reference captures of History and Tabs on the installed build. The check captures both (500 rows; `SEED=direct` writes them straight into the database), deletes all and compares the count with the store, taps a tab and checks its own task comes forward with no new one, and holds a back swipe from History; `worst` seeds the worst addresses (long host, untitled host-only page, IP, untitled `file:` download, a `content:` download) and captures History, Tabs and Tabs at 200% font with no `https://` or `www.` on an address line; `motion` deletes a row, taps Undo and closes a tab at a tenfold animation scale while the Android CLI takes frames and the screen is recorded; `motion-off` does the same with animations off, where the rows snap into place (reinstalls the debug build; restores the font and animation scales)
- `bash maestro/appcompat/window-check.sh <serial> <dir> <tag>` - Captures every screen, dialog and entry point of one debug build (`APK=<path>` picks it) through the capture modes of the browsing, reader, shell, History and Tabs and web head list checks, plus home, History and Tabs in day, night and day again, into `<dir>/<tag>/`
- `python maestro/appcompat/compare-captures.py <before-dir> <after-dir> <report.md>` - Compares two `window-check.sh` passes screen by screen: the app's UI tree and the pixels outside the status bar and clock text (needs Pillow); exit 1 on any difference

### Build System

- Gradle version catalog (`gradle/libs.versions.toml`) for dependency management; no build file names a coordinate directly.
- KSP for annotation processing; no kapt.
- Every module locks its resolved versions in `gradle.lockfile`, and `gradle/verification-metadata.xml` holds a sha256 for every artifact the build downloads; Gradle fails the build on an artifact that is not listed.

### Dependency changes

After a change to the catalog or a module's dependencies, update the locks and the checksums in the same commit:

1. `./gradlew :lynket:dependencies :disk-cache:dependencies :benchmark:dependencies :baselineprofile:dependencies --write-locks`
2. `./gradlew --write-verification-metadata sha256 --continue help :lynket:assembleDebug :lynket:assembleRelease :lynket:assembleBenchmark :lynket:assembleDebugAndroidTest :lynket:testDebugUnitTest :lynket:verifyRoborazziDebug :lynket:lintDebug :disk-cache:testDebugUnitTest :benchmark:assembleBenchmark :baselineprofile:assemble`, then review the `gradle/verification-metadata.xml` diff before committing it.

The checksums cover the artifacts this Windows host resolves. AGP's aapt2 differs per operating system, so run the step 2 command once on a new host OS. Sources and javadoc jars (IDE downloads) are trusted by name.

A new repository in `settings.gradle` gets a `content` or `exclusiveContent` filter that names the groups it serves; `mavenCentral()` stays the only unfiltered repository.

To accept the current lint issues on purpose, run `./gradlew :lynket:updateLintBaseline` and commit `lynket/lint-baseline.xml`.

## Module Structure

### lynket

The application. Every screen is Jetpack Compose with Material 3; the only XML layout is the Custom Tab bottom bar, which Chrome draws as RemoteViews.
- **Dependency Injection**: Hilt only
- **Async**: Kotlin coroutines and Flow (no RxJava, no LiveData). View-model state is one property with an explicit backing field (`val state: StateFlow<T>` with `field = MutableStateFlow(...)`), not a private and public pair (`NoStateFlowPairInViewModelsTest`)
- **Time**: every timestamp comes from the injected `kotlin.time.Clock` (`di/hilt/ClockModule.kt`, a fixed `TestClock` in tests); no other class reads the system clock (`NoDirectClockReadTest`)
- **Image Loading**: Coil 3. `Lynket` is the `SingletonImageLoader.Factory`; `util/image/ApplicationIconFetcher` loads app icons from `application-icon:<package>` addresses, and `util/image/WebsiteIconLoader` gives favicons (or the 56 dp letter placeholder) as bitmaps for bubbles, task descriptions and shortcuts
- **Storage**: settings in one Preferences DataStore (`user_preferences`, every key listed in `data/preferences/SettingsSchema.kt`; read synchronously through the `settings/Preferences` facade); per-app rules in a second DataStore (`per_app_rules`); history in Room 3 (`chromer.db`, schemas in `lynket/schemas/`, opened on first use by `data/database/HistoryDatabase`, which moves a broken file to `files/history-broken/` and starts empty). The 2.1.3 history file (`databases/History`) is read once, merged by URL, and kept in `files/history-migration/`. Both DataStores migrate once from the old stores (the settings SharedPreferences file, release 2.1.3's PaperDB `files/APPS` book), back them up and never delete them. PaperDB 2.6 is a dependency only for that one-time read.

Key packages:
- `browsing/` - Core browsing functionality including custom tabs, webview, article mode, AMP support
- `bubbles/webheads/` - Floating bubble-style browser windows
- `home/` - The home's view model (`ModernHomeViewModel`) and provider info
- `ui/navigation/` - The Navigation 3 shell: keys, the navigator and the one `NavDisplay`
- `ui/home/`, `ui/intro/`, `ui/about/`, `ui/tips/`, `ui/changelog/` - The Compose home (search bar, drawer, feed), first run, About, Tips and the changelog dialog
- `settings/` - App settings and preferences
- `di/` - Hilt modules
- `data/` - Data layer and repositories
- `tabs/` - Tab management
- `history/` - Browsing history

### Dependency Injection

Every activity, service and receiver is injected by Hilt with `@AndroidEntryPoint`; there is no other component.

## Key Application Components

### Themes

Every activity uses a platform Material theme (`res/values/styles.xml`, with night versions in `res/values-night/` for the themes that follow the system); there is no AppCompat or Material Components dependency. `WindowThemeParityTest` pins what each activity window resolves to (API 30 and 36, day and night). The primary colour roles made from the person's colour come from `ui/theme/hct/`, a port of Material Components' HCT code; `ColorRolesParityTest` pins them.

### Main Entry Points

1. **MainActivity** (`MainActivity.kt`) - The launcher activity and the only host of in-app navigation
2. **BrowserInterceptActivity** (`browsing/browserintercept/BrowserInterceptActivity.kt`) - Handles VIEW intents for http/https URLs
3. **Lynket** Application class initializes:
   - Hilt
   - the settings and per-app rule stores (DataStore)
   - Timber logging (debug builds)
   - the Coil image loader

### In-app navigation (Navigation 3)

- Every in-app screen is a `@Serializable` `LynketKey` (`ui/navigation/LynketKeys.kt`) on one back stack, `rememberNavBackStack` in `MainActivity`, shown by `LynketNavDisplay` (`ui/navigation/ChromerNavigation.kt`), the only `NavDisplay`. Screens take a `LynketNavigator` (`navigate`, `back`, `remove`); there is no NavHost or NavController.
- A fresh start (no saved state) builds the first stack once with `LynketNavigator.initialKeys`: home, the changelog when the version changed (`Changelog.shouldShow`), the intro on a first run (`Preferences.isFirstRun`) and a web link handed to the activity. A restored process keeps its saved stack.
- The changelog is a dialog destination (`DialogSceneStrategy`). Back pops one key; at the root the activity finishes. Predictive back previews the previous destination.
- `Browser` and `Article` slide up from the bottom over the screen that opened them and slide back down (`linkScreenSlide` in `ChromerNavigation.kt`, a spring with no bounce; `ArticleActivity` uses the same slide as an activity transition); every other screen fades through.
- Every tap that navigates is wrapped in `dropUnlessResumed` or `dropUnlessResumedWith` (`ui/navigation/NavigationGuard.kt`), so a second tap during a screen transition pushes nothing (`NoUnguardedNavigationTest`).
- Links reach the activity through `WebUrlDeepLinkMatcher` (http and https only); a malformed one shows the link error state.
- Shared states live in `ui/components/`: `EmptyState`, `ErrorState`, `LoadingList`/`LoadingTiles` and `showTransientError` for snackbars. `NetworkMonitor` (`util/network/`) reports connectivity for the offline message.
- `MainActivity` exposes Compose test tags as resource ids for the device checks. Tests swap screens through `LynketEntries`; text with links never goes idle inside a Robolectric dialog window, so back stack tests fake the changelog content and `ShellGoldenTest` covers the real one.
- Settings, Browsing mode, Look and feel, Browsing options, Per app settings and Custom Tab provider selection are Compose screens on the same back stack (`ui/settings/`, `ui/perapp/`, `ui/providerselection/`). `ui/settings/SettingsKeyTable.kt` lists every stored key with its screen, group, order and control (or the code that reads it), and `SettingsRules.kt` holds the dependent rows and dialogs of the old preference screens; `SettingsViewModel` writes each change and its dependent values in one store edit. There is no androidx.preference.
- Another activity or a device check opens a settings screen by name: `adb shell am start -n arun.com.chromer.debug/arun.com.chromer.MainActivity -f 0x24000000 --es arun.com.chromer.extra.DESTINATION BrowsingMode` (`Destination` in `LynketKeys.kt`; allowed: Settings, BrowsingMode, LookAndFeel, BrowsingOptions, PerApp, ProviderSelection; anything else is ignored).
- Debug builds log every wait of the main thread on a settings or website store read or write (`util/BlockingCalls.kt`, tag `MainThreadWait`, with the caller's stack). StrictMode disk checks turn on at the next start with `adb shell run-as arun.com.chromer.debug sh -c 'mkdir -p files/debug-faults && touch files/debug-faults/strict-mode'` (see `FileDebugHooks` in `src/debug`); remove the file to turn them off.
- Debug builds can read and silently post the bubble notifications from the shell: `adb shell am broadcast -n arun.com.chromer.debug/arun.com.chromer.debug.BubbleProbeReceiver --es action <state|repost|clear>`, with `--es url <url> --es variant <same|text|fresh>` for `repost`; it logs under the tag `BubbleProbe`.
- Debug builds can slow the per-app list to show its loading state: `adb shell "run-as arun.com.chromer.debug sh -c 'mkdir -p files/debug-faults && echo 4000 > files/debug-faults/per-app-slow-load'"` (see `FileDebugHooks`).

### Browsing Modes

The app supports multiple browsing modes:
- **Custom Tabs** (`browsing/customtabs/`) - Chrome Custom Tabs integration
- **Web View** (`browsing/webview/`) - Built-in WebView in a Compose screen (`ui/webview/WebViewScreen.kt`)
  - `browsing/webview/PageLoadTracker.kt` turns the WebView's callbacks into one page state (`ui/webview/PageLoad.kt`): loading, loaded, or failed with a cause (offline, cannot reach, certificate, general). Only the page itself fails the page: a frame, an image or a script that does not load, or has an untrusted certificate, leaves it as it is. `ui/webview/WebPageError.kt` shows the cause with Retry (and a pull on the page) under the top bar, which keeps Close and the count; `ui/components/ErrorState` takes `showBlob` and `retryEnabled` for it.
  - `browsing/webview/WebViewWarmUp.kt` starts the page engine once per process through the stable androidx.webkit start-up call, after an incoming link that shows in a web view has opened. No link is fetched ahead: androidx.webkit has no stable prefetch call, and its stable prerender call renders the whole page (scripts, cookies) before the person opens it.
- **Article Mode** (`browsing/article/`) - Reader-friendly article view in Compose (`ui/reader/`); a page with no article shows the error state with Retry and Open in browser
- **AMP Mode** (`browsing/amp/`) - Accelerated Mobile Pages
- **Web Heads** (`bubbles/webheads/`) - Floating bubble browser windows
  - Each head and the trash is its own `TYPE_APPLICATION_OVERLAY` window holding a `ComposeView` (`overlay/OverlayWindow.kt`); the service owns their lifecycle, saved state and view model store (`overlay/OverlayLifecycleOwner.kt`).
  - `motion/WebHeadsController.kt` moves the windows: drag, fling, edge snap, trash lock, the follower chain, the queue beyond five heads and coasting; it keeps the stack's place as an edge and a share of the height, so a new head spawns there after a rotation, a fold or a resize; after a rotation, a fold or a resize it moves the open heads there with a spring that does not bounce (at once with animations off), and waits for the finger to lift when a head is held. A fling's speed floor stops growing past a 600 dp window, and on a wider window a fling that would stop short is carried to the edge it points to with a spring that does not bounce. Each head tells screen readers its title, its place in the stack counted from the front, and the number of heads ("Web head: <title>, 1 of 3"), then "loading", "loaded" or "page did not load" when its page state is known; the head is a polite live region for 2 s after its page finishes, so a screen reader says the finish once without moving its focus. The trash tells screen readers "Close target", and says "Release to close" once each time a head locks onto it; its window takes touches only while it shows, so screen readers can reach it. A head that locks onto the trash gives one tick (CONFIRM on Android 11+, VIRTUAL_KEY before) and a lighter tick (CLOCK_TICK) when it leaves it, once per change; a locked head lets go only a little past the radius that caught it, so a finger resting at the edge does not repeat the ticks; a release on the trash adds none, and the phone's touch-feedback setting applies. The controller names the moment (`TrashTick`) and the service picks the platform haptic (`TrashTickHaptics.kt`). `motion/WebHeadMotion.kt` holds the springs, converted from the earlier Rebound values with Rebound's own formulas so the heads feel the same; `WebHeadMotionTest` pins the numbers.
  - `motion/HeadPageTracker.kt` gives each head a page state: loading from the open, loaded or failed at the end of the site details fetch of its page or of a Custom Tab navigation of the head opened last, and unknown after 30 s with no change. `ui/WebHeadRing.kt` draws it: a turning arc and a faded fill while loading (only the front head turns), the ring of today when loaded or unknown, and a warning mark when the page did not load.
  - The service starts as a special-use foreground service (`PROPERTY_SPECIAL_USE_FGS_SUBTYPE` in the manifest). When the system refuses the start, the link opens in a browsing tab with a message. A start that leaves no head, as when Android restarts the service with no link after its process was killed, stops the service and removes its notification. Debug builds can force the refusal: `adb shell run-as arun.com.chromer.debug touch files/debug-faults/webhead-start-fail` (see `FileDebugHooks`).
  - With the "Display over other apps" permission off, a web heads link is never lost: `DefaultTabsManager.openWebHeads` and every start of an overlay service (`OverlayService.onStartCommand`, before the subclass's `onStartOverlay`) hand it to `TabsManager.openOverlayRefused`, which opens it in a tab with the `OVERLAY_OFF` message ("Web heads need Display over other apps, so the page opened in a tab."). The overlay settings page opens only when the person taps Open Settings; from Android 11 it is the list of apps, where the person picks Lynket.
  - The service, the web head list and settings exchange in-app events through `util/events/EventBus` (`Event.WebHeadEvent`: `CloseRequested`, `ColourChanged`, `Closed`, `WebsiteUpdated`); the notification actions stay package-scoped system broadcasts.
  - Native bubbles (`bubbles/system/`) need a long-lived conversation shortcut per site and a person that is not a bot. `BubbleGate` names why Android would refuse a bubble (notifications off, bubbles off for the app or the device, a conversation not selected) before it posts; the same message also carries the web heads cause `OVERLAY_OFF`, whose Open Settings opens "Display over other apps", and the bubble flag is checked after it posts; a refused bubble opens the link in a tab with a message (`BubbleRefusedActivity`) whose Open Settings action opens the matching Android page. A page opened by its bubble shows its place and the total in the top bar, overflow included ("3 of 7", and nothing with one bubble open): the bubble intent names the bubble, so a tab and a page from the shortcut show none, and the count reaches no system surface.

### Services

- No job service: the colour of the app a link came from is looked for once per process on the app's coroutine scope (`data/apps/AppColorExtractor`, started by `DefaultAppRepository`)
- `WebHeadService` - Manages floating web head bubbles
- `KeepAliveService` - Keeps custom tabs connection alive

### Quick Settings Tiles

- `WebHeadTile` - Toggle web heads from quick settings
- `IncognitoTile` - Launch incognito browsing
- `AmpTile` - Toggle AMP mode
- `ArticleTile` - Toggle article reading mode

## Version Configuration

`settings.gradle` includes `:lynket`, `:disk-cache`, `:benchmark` and `:baselineprofile`.

## Dependencies of Note

- **AndroidX**: Core KTX, Browser (Custom Tabs), Lifecycle, Paging, Navigation 3, DataStore, Room 3, SwipeRefreshLayout (pull to refresh around the web view), Palette (website and app colours), ProfileInstaller
- **Compose**: BOM 2026.09.00, Material 3
- **Network**: OkHttp, through Coil's network fetcher (no direct use)
- **Images**: Coil 3 (`coil`, `coil-compose`, `coil-network-okhttp`)
- **Storage migration**: PaperDB 2.6, only for the one-time read of release 2.1.3's per-app rules
- **HTML parsing**: jsoup from the version catalog. The reader and the website details use the app's own extractor (`util/parser/extraction/`, adapted from Crux 2.0.1, Apache License 2.0; each file keeps the notice). `ExtractionParityTest` compares it with values recorded from the earlier Crux library for the saved pages in `lynket/src/test/resources/extraction/` (`SOURCES.md` lists their licences; `scripts/fetch-extraction-fixtures.sh` fetched them, and a replaced page needs its golden recorded again on jsoup 1.9.2); `DeepNestingParseTest` parses a 1 MB deeply nested page

## Permissions

Required permissions include:
- Internet and network access
- System alert window (for web heads)
- Package usage stats (read when a link opens, to find the app it came from; no background service)
- Foreground service
- Query all packages

## Further Reading

- `docs/architecture.md` - How the app fits together: the back stack and the entry activities, the stores and their migrations, history, Hilt, the web head overlay service, image loading and the Baseline Profile
- `docs/native-bubble-overflow.md` - What Android does with native bubbles past the stack limit, measured on Android 11 and Android 14
- `docs/native-bubbles-beta-exit.md` - The criteria native bubbles must meet before the Beta label goes, each with its test or device check
