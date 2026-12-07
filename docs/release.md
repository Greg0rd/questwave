# Releasing Questwave

The signed release APK is built by GitHub Actions (`.github/workflows/questwave-release.yml`).
The signing key is **not** in the repository; it lives in repository secrets and in the
owner's backup.

## One-time setup

Settings → Secrets and variables → Actions → New repository secret:

| Secret | Value |
| --- | --- |
| `KEYSTORE_BASE64` | the keystore file as one line of base64 (`base64 -w0 questwave-release.jks`) |
| `KEYSTORE_PASSWORD` | password of the keystore (the key uses the same one) |
| `KEY_ALIAS` | `questwave` |

Keep a copy of the keystore and its password somewhere safe. Android updates an installed
app only if the new APK is signed with the same key; a lost key means users must uninstall
the app before installing a build signed with a new one.

## Making a release

1. Raise `versionName` / `versionCode` in `app/build.gradle` and add a section to
   `CHANGELOG.md`.
2. Either push a tag (`git tag v1.0.0 && git push origin v1.0.0`): the workflow builds,
   signs, verifies and publishes a GitHub Release with `Questwave-1.0.0.apk`, its SHA-256 and
   the changelog section as notes; or run the workflow by hand (Actions → Questwave
   release → Run workflow) to get the signed APK as a build artifact only.
3. The R8 mapping file is uploaded as a separate artifact; keep it to decode crash traces.

## Installing over a debug build

The debug and release builds share the application ID but not the signature, so Android
refuses to install one over the other. Uninstall the debug build first. Uninstalling removes
the app's preferences; games and saves kept in your own folders are not touched.
