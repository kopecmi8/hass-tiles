# Security

Hass Tiles holds a long-lived access token to your Home Assistant, so security problems matter. How the app handles the token is described in the README under [Your access token](README.md#your-access-token).

## Reporting a vulnerability

Please report it privately through [GitHub's vulnerability reporting](https://github.com/kopecmi8/hass-tiles/security/advisories/new), not in a public issue. Useful to include: the app version, what an attacker needs (same Wi-Fi, an app on the phone, access to the unlocked phone, ...) and the steps to reproduce.

This is a hobby project maintained by one person: expect a first reply within a week. Fixes go into the next release, and the advisory is published once the fix is out. Only the latest release is supported.

In scope: the app (token storage, which addresses the token is sent to, network handling, exported components) and the build and release pipeline in this repository. Home Assistant itself, Nabu Casa and Android are out of scope: report those to their projects.

## Verifying a download

Every APK on [Releases](https://github.com/kopecmi8/hass-tiles/releases) is built by the workflow in `.github/workflows/build.yml` from the tagged commit. The signing keys are available only to its release job.

**Signing certificate.** Releases on GitHub and Google Play are signed with the same key. Its certificate SHA-256 digest is:

```
613e87d0543d72936e6a0d3cb3e3fd638a91dad4fd5b562178be833e955952a8
```

Compare it with the `certificate SHA-256 digest` line that `apksigner` from the Android SDK build tools prints:

```bash
apksigner verify --print-certs hass-tiles-vX.Y.Z.apk
```

Android itself refuses an update signed with a different key, so this matters most for the first install.

**Build provenance.** Each APK released after v0.2.4 has a signed attestation that ties it to this repository, the workflow and the commit it was built from. Check it with the [GitHub CLI](https://cli.github.com/):

```bash
gh attestation verify hass-tiles-vX.Y.Z.apk -R kopecmi8/hass-tiles
```

Those releases are also immutable: once published, a release's tag and files can't be changed. `gh release verify-asset vX.Y.Z hass-tiles-vX.Y.Z.apk -R kopecmi8/hass-tiles` checks that a file is the one attached to that release.
