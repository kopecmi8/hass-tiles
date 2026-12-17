# Releasing

Pushing a tag like `v0.1.1` builds a signed APK and publishes a GitHub release, with that version's section of [CHANGELOG.md](../CHANGELOG.md) as the notes. The APK comes with a signed build provenance attestation, so anyone can check that it was built by this repository's workflow from the tagged commit: `gh attestation verify hass-tiles-v0.1.1.apk -R kopecmi8/hass-tiles`. Only the release job, in the `release` environment, sees the signing secrets. Add these repository secrets first:

| Secret | Value |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | your release keystore, `base64 -i release.jks` |
| `SIGNING_KEYSTORE_PASSWORD` | keystore password |
| `SIGNING_KEY_ALIAS` | key alias |
| `SIGNING_KEY_PASSWORD` | key password |

Keep the keystore safe: every future update must be signed with the same key.

For Google Play, the same tag also builds an App Bundle, signed with a separate **upload key**, and keeps it as a workflow artifact (`hass-tiles-vX.Y.Z-play-bundle`). Play re-signs it with the app signing key, which is the release key above, so Play and GitHub builds share one signature. The step is skipped until these secrets exist:

| Secret | Value |
| --- | --- |
| `UPLOAD_KEYSTORE_BASE64` | the upload keystore, `base64 -i upload.jks` |
| `UPLOAD_KEYSTORE_PASSWORD` | its password |
| `UPLOAD_KEY_ALIAS` | its key alias |
| `UPLOAD_KEY_PASSWORD` | its key password |

The release job then uploads the bundle to a Play testing track, with this version's changelogs as the release notes. By default it goes to the closed testing track (`alpha`) as a **draft**, which you send for review in Play Console. It needs a Google Cloud service account that Play Console allows to release Hass Tiles to testing tracks only, so the workflow can never publish to production. Sign-in without a stored key (workload identity federation), with `PROJECT` your Google Cloud project and `NUMBER` its project number:

```sh
gcloud services enable androidpublisher.googleapis.com iamcredentials.googleapis.com sts.googleapis.com --project PROJECT
gcloud iam service-accounts create hass-tiles-play --project PROJECT
gcloud iam workload-identity-pools create github --location global --project PROJECT
gcloud iam workload-identity-pools providers create-oidc hass-tiles --location global \
  --workload-identity-pool github --issuer-uri https://token.actions.githubusercontent.com \
  --attribute-mapping "google.subject=assertion.sub,attribute.repository=assertion.repository,attribute.environment=assertion.environment" \
  --attribute-condition "assertion.repository == 'kopecmi8/hass-tiles' && assertion.environment == 'release'" \
  --project PROJECT
gcloud iam service-accounts add-iam-policy-binding hass-tiles-play@PROJECT.iam.gserviceaccount.com \
  --role roles/iam.workloadIdentityUser \
  --member "principalSet://iam.googleapis.com/projects/NUMBER/locations/global/workloadIdentityPools/github/attribute.repository/kopecmi8/hass-tiles" \
  --project PROJECT
```

In Play Console, open **Users and permissions**, invite `hass-tiles-play@PROJECT.iam.gserviceaccount.com`, give it no account permissions, and for Hass Tiles only **Release apps to testing tracks**. Then add these variables to the `release` environment:

| Variable | Value |
| --- | --- |
| `PLAY_WIF_PROVIDER` | `projects/NUMBER/locations/global/workloadIdentityPools/github/providers/hass-tiles` |
| `PLAY_SERVICE_ACCOUNT` | `hass-tiles-play@PROJECT.iam.gserviceaccount.com` |
| `PLAY_TRACK` | optional, the track name; `alpha` when unset |
| `PLAY_RELEASE_STATUS` | optional, `completed` to send the release for review at once; `draft` when unset |

Instead of the first two variables, a JSON key of the service account in the `PLAY_SERVICE_ACCOUNT_JSON` secret works too, but it is a long-lived key. Without either, the upload is skipped and the bundle stays a workflow artifact.

Store listing texts, changelogs (`changelogs/<versionCode>.txt`) and graphics live in `fastlane/metadata/android`, where F-Droid reads them. Add a changelog for the new versionCode before tagging, at most 500 characters, the most Google Play takes.
