# State of the project

Updated 30 December 2026, for Spotless 17.0.0. Update it when something here stops being true.

## What this is

Spotless (`SuvenSeo/spotless`) is a GPL-3.0 fork of Myspoti, a Spotify client for Android that plays through a hidden,
CDP-driven Web Player page. The stable package id is `app.spotless.music`; betas are `app.spotless.music.beta`;
debug builds add `.dev`. The default look is **Immersive**, and new design work goes there only.

## Build and test

See [AGENTS.md](../AGENTS.md). In short, from `base/`: `./gradlew assembleDebug`, `./gradlew unitTests`,
`./gradlew assembleRelease`. The platform package is `android-37.0` (compileSdk 37 is served only by the
minor-versioned package).

## Releases

- Stable Spotless releases are gated by `.github/workflows/publish-spotless-<version>.yml` calling
  `.github/workflows/spotless-android-stable-quality.yml` from `release/spotless-<version>`. It runs every module's
  unit tests, release lint, builds and signs the APKs, checks the certificate, package, ABIs and update transports,
  upgrades from the previous release on an API 30 emulator, and stages a **draft** release from `CHANGELOG.md`.
  Pushing `approve/spotless-<version>` publishes the verified draft.
- versionCode is MAJOR*1000 + MINOR*100 + PATCH. Android refuses an update with a lower code.
- Asset names use the `Spotless-<version>-ARMv8.apk` / `-ARMv7` / `-universal` / `-TV` shape (plus `.apk.xz` and
  `.spdelta.xz` update transports). The in-app updater reads `/releases/latest`, so a release must not stay a draft
  or be a prerelease.
- Every stable release carries signing certificate SHA-256
  `b934b20ce8147214e0652117414b18d4dbfb3c55d54490459071502adba0511d`. A different key can never update an installed
  copy. The key lives only in the repository's release secrets and the owner's offline copies; never in the
  repository, a document or a message.

## In-app updates

`UpdateChecker` polls the repository's releases on foreground (at most hourly), `UpdatePrompt` shows the dialog,
and `AppUpdater` downloads the APK and hands it to the system installer. The repository has to stay public.

## Known limits

- The Spotify path plays inside a web page: crossfade there is a level ramp, and streaming tops out at AAC
  256 kbit/s. Lossless needs a download-source extension or local files.
- Things that change how the app looks should be checked on a phone before a release; say what was and wasn't seen.
