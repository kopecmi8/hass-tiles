# Releasing

## Preparing a release

A pull request titled `Release v…` gets everything ready before the tag:

- the version name and code in [app/build.gradle.kts](../app/build.gradle.kts),
- the version's section in [CHANGELOG.md](../CHANGELOG.md) and its Google Play release notes (below),
- the store description in `fastlane/metadata/android/<locale>/full_description.txt`, if something in it changed or is missing. It is pasted into Play Console by hand,
- the website, [hasstiles.app](https://hasstiles.app/): go through [its texts](../website/src/sections) with the version's changes at hand. Is every sentence still true, is a new feature worth a mention, do the pictures and the phone to try at the top ([phone](../website/src/phone)) still look and act like the app, do the links and the ways to install still hold? It goes online when the pull request is merged. Leave [android/index.html](android/index.html) alone, signing in depends on it.

## The tag

Pushing a tag like `v0.1.1` builds and signs the release in [build.yml](../.github/workflows/build.yml), checks it on an emulator (below), and only then publishes it:

1. A signed APK, published as a GitHub release with that version's section of [CHANGELOG.md](../CHANGELOG.md) as the notes. It carries a build provenance attestation: `gh attestation verify hass-tiles-v0.1.1.apk -R kopecmi8/hass-tiles`.
2. An App Bundle signed with the upload key, kept as a workflow artifact. Google Play re-signs it with the release key, so Play and GitHub builds share one signature.
3. The bundle uploaded to a Google Play testing track as a draft, with this version's changelogs from `fastlane/metadata/android/<locale>/changelogs/<versionCode>.txt` as the release notes (at most 500 characters each).

Only the jobs in the `release` environment (sign, Play bundle, upload to Play) see these; the emulator check doesn't. Each step is skipped while its settings are missing.

| Setting | Kind | Used for |
| --- | --- | --- |
| `SIGNING_KEYSTORE_BASE64`, `SIGNING_KEYSTORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD` | secrets | release key (APK) |
| `UPLOAD_KEYSTORE_BASE64`, `UPLOAD_KEYSTORE_PASSWORD`, `UPLOAD_KEY_ALIAS`, `UPLOAD_KEY_PASSWORD` | secrets | upload key (bundle) |
| `PLAY_WIF_PROVIDER`, `PLAY_SERVICE_ACCOUNT` | variables | Google sign-in through workload identity federation, no stored key |
| `PLAY_SERVICE_ACCOUNT_JSON` | secret | fallback: a service account key instead of the two above |
| `PLAY_TRACK`, `PLAY_RELEASE_STATUS` | variables | optional: track (`alpha`, closed testing) and status (`draft`) |

The Google service account may only release Hass Tiles to testing tracks, so this workflow can't publish to production; that stays a manual step in Play Console.

## The release check

[release-check.py](../tools/fake-ha/release-check.py) tries the release build the way a user gets it. On an emulator it installs the last GitHub release, connects it to the [fake Home Assistant](../tools/fake-ha/README.md) and puts a widget on the home screen. Then it updates the app and checks that:

- the update installs over the last release, so it has the same signature and a version code that isn't lower,
- the widget keeps its entities, and live updates start without opening the app,
- a change in Home Assistant shows on the widget, and a tap on an icon sends exactly one service call,
- a tap that fails shows a message, without the app being allowed notifications,
- an entity's controls and the widget's settings open,
- nothing crashed or stopped responding.

If it fails, nothing is published, on GitHub or on Google Play. The logs and the last screen are in the run's `release-check-logs` artifact. When the emulator is to blame, **Re-run failed jobs** tries the same APK again. When the app is, fix it and release under a new version: a pushed tag can't be moved.

The release's pull request, titled `Release v…`, runs the same check with a throwaway signature: look at it there, before the tag. It isn't required for merging. Other pull requests skip it; to try one, run the **Build** workflow by hand on its branch.

It doesn't cover switching between Wi-Fi and mobile data, finding Home Assistant over mDNS, a real Home Assistant, or phones' own launchers. Try those by hand when a release touches them.
