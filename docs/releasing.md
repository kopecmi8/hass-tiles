# Releasing

Pushing a tag like `v0.1.1` runs the release job of [build.yml](../.github/workflows/build.yml):

1. A signed APK, published as a GitHub release with that version's section of [CHANGELOG.md](../CHANGELOG.md) as the notes. It carries a build provenance attestation: `gh attestation verify hass-tiles-v0.1.1.apk -R kopecmi8/hass-tiles`.
2. An App Bundle signed with the upload key, kept as a workflow artifact. Google Play re-signs it with the release key, so Play and GitHub builds share one signature.
3. The bundle uploaded to a Google Play testing track as a draft, with this version's changelogs from `fastlane/metadata/android/<locale>/changelogs/<versionCode>.txt` as the release notes (at most 500 characters each).

Only the release job, in the `release` environment, sees these. Each step is skipped while its settings are missing.

| Setting | Kind | Used for |
| --- | --- | --- |
| `SIGNING_KEYSTORE_BASE64`, `SIGNING_KEYSTORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD` | secrets | release key (APK) |
| `UPLOAD_KEYSTORE_BASE64`, `UPLOAD_KEYSTORE_PASSWORD`, `UPLOAD_KEY_ALIAS`, `UPLOAD_KEY_PASSWORD` | secrets | upload key (bundle) |
| `PLAY_WIF_PROVIDER`, `PLAY_SERVICE_ACCOUNT` | variables | Google sign-in through workload identity federation, no stored key |
| `PLAY_SERVICE_ACCOUNT_JSON` | secret | fallback: a service account key instead of the two above |
| `PLAY_TRACK`, `PLAY_RELEASE_STATUS` | variables | optional: track (`alpha`, closed testing) and status (`draft`) |

The Google service account may only release Hass Tiles to testing tracks, so this workflow can't publish to production; that stays a manual step in Play Console.
