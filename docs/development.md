# Development

Back to the [README](../README.md)

## Building

Requirements: Android Studio (latest stable), which brings its own JDK and Android SDK.

1. Clone `https://github.com/kopecmi8/hass-tiles`, open the folder in Android Studio and let Gradle sync.
2. Connect a phone with USB debugging on (or start an emulator) and press **Run**.

The build needs no network beyond Gradle dependencies: the Material Design Icons font and its codepoints are committed in `app/src/main/assets/mdi`. To move to a newer MDI version, change `mdiFont` in `gradle/libs.versions.toml` and run `./gradlew :app:updateMdi`.

From the command line: `./gradlew :app:assembleDebug` (uses Android Studio's JDK if you set `JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"` on macOS).

To try the app without a Home Assistant of your own, start its demo (**Try it without Home Assistant**), or run it on an emulator against the fake one in [tools/fake-ha](../tools/fake-ha/README.md), which logs the service calls and can fail them. Both have the same made-up home behind them, [`fake-home/`](../fake-home), each with its own rooms and devices.

## Releases

Pushing a tag like `v0.1.1` builds a signed APK with a build provenance attestation and publishes a GitHub release; the same tag builds the Google Play bundle and can upload it to a testing track. Secrets and setup: [Releasing](releasing.md).

## Where things are

Paths are in `app/src/main/java/io/github/kopecmi8/hasstiles/`, those starting with `res/` in `app/src/main/`.

| Part | File |
| --- | --- |
| Widget layout (Jetpack Glance) | `widget/HassTilesWidget.kt` |
| Preview in the launcher's widget picker, a copy of that look | `res/layout/widget_preview.xml`, `res/drawable-nodpi/widget_preview.png` |
| Icons, colors and state texts per domain | `widget/EntityPresenter.kt` |
| Control sheet (thermostat dial, light, cover, ... controls) | `ui/EntityControlActivity.kt`, `ui/Controls.kt` |
| The sheet both panels open in | `ui/TileSheet.kt` |
| Alarm modes and code | `ui/AlarmControl.kt` |
| Sensor history graph (history and long-term statistics) | `ui/SensorHistory.kt`, `ha/HaHistory.kt` |
| On/off sensor's timeline and changes | `ui/BinaryHistory.kt` |
| Live connection (`subscribe_entities`) | `ha/HaLiveConnection.kt`, `ha/LiveUpdateService.kt` |
| Signing in to the WebSocket, and single commands over it | `ha/HaSocket.kt` |
| Home or away address, finding Home Assistant via mDNS | `ha/HaEndpoint.kt`, `ha/HaDiscovery.kt` |
| REST calls and 15-minute fallback refresh | `ha/HaRestClient.kt`, `ha/RefreshWorker.kt` |
| Group tile and its panel | `widget/GroupPresenter.kt`, `ui/GroupControlActivity.kt` |
| Entity picker and its ordering (entity registry for config / diagnostic entities) | `ui/ConfigureActivity.kt`, `ui/ConfigureViewModel.kt`, `ha/HaRegistry.kt` |
| Icon picker | `ui/IconPicker.kt`, `ui/IconCatalog.kt` |
| Asking before triggering | `ui/ConfirmTrigger.kt` |
| Tap actions (run another entity, do nothing) | `data/WidgetConfig.kt` (`ItemAction`), `widget/HassTilesWidget.kt`, `ui/EditItemDialog.kt` |
| Attribute shown instead of the state (values, units, names) | `widget/AttributeText.kt`, `ui/ContentField.kt` |
| Backup file of the widgets' settings; files from older versions that must stay readable | `data/WidgetBackup.kt`, `ui/Backup.kt`, `app/src/test/resources/backups/` |
| Skill for AI agents that writes a backup file; keep it in step with the saved settings (`WidgetSkillTest`) | [`skills/hass-tiles-widget/SKILL.md`](../skills/hass-tiles-widget/SKILL.md) |
| Show only when (visibility conditions) | `data/Visibility.kt`, `ui/VisibilityEditor.kt`, `ha/ConnectionPlace.kt` |
| Signing in on Home Assistant's login page | `ha/HaSignIn.kt`, `ui/SignInActivity.kt`; [`android/index.html`](android/index.html), which GitHub Pages serve as <https://hasstiles.app/android/> |
| Reporting a problem (a link that fills in the form on GitHub) | `ui/ProblemReport.kt`, [`bug_report.yml`](../.github/ISSUE_TEMPLATE/bug_report.yml) |
| The demo: starting and ending it, its home in place of a server, what is in that home | `ha/Demo.kt`, `ha/DemoHome.kt`, `res/raw/demo_home.json` (names in Czech: `res/raw-cs/demo_names.json`) |
| Token encryption (Android Keystore) | `data/TokenCipher.kt`, `data/Settings.kt` |

## Website

<https://hasstiles.app/> is built from [`website/`](../website/README.md) (Astro, React, TypeScript) and goes online when a change is merged. [`android/index.html`](android/index.html) is the page Home Assistant reads at sign-in, copied to the site as it is: keep its address and its `redirect_uri` links, or signing in stops working in the released app.
