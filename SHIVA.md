# SHIVA Video Downloader

One-screen Android HTTPS browser with persistent download button, detected direct-source selector, measured dimensions where available, highest known resolution selected by default, downloads in the Android Downloads folder, and GitHub-based in-app update checks.

## Signing and updates (one-time setup)
The old APKs were signed with ephemeral debug keys. A fresh installation of the first stable APK is necessary if Android rejects the old signature. Existing downloads in shared Downloads are not deleted by uninstalling the app, but app-specific data and browsing sessions may be lost.

Run `tools/setup-signing.ps1` on a trusted Windows PC after authenticating GitHub CLI (`gh auth login`) and ensuring a JDK (or Android Studio) is installed. It generates a permanent PKCS12 key (alias shiva) and random password, saves a local backup outside the repository, sets encrypted repository secrets `SHIVA_SIGNING_KEY` and `SHIVA_SIGNING_PASSWORD`, and starts the workflow. Do not overwrite or rotate a working key. Protect the backup. If the secrets are partially configured, finish setup with the same key and password rather than generating a new key.

Without both secrets, CI tests and produces only a debug test artifact; it intentionally publishes no new stable release. With both secrets, it verifies the signed release APK and publishes a unique `shiva-stable-<versionCode>` release. Old AndiCarpet and SHIVA preview releases are preserved. Version code is 1000 + GitHub Actions run number.

The app checks releases on startup and via Update. It only accepts a newer stable SHIVA tag and exact APK name/URL. When download completes, press Instalează; package name, version and signing certificate are checked before opening the Android installer. Allow installation from SHIVA if prompted. Android also enforces signing compatibility. No silent installation is attempted.

## Current limitations
The selector only describes actual dimensions it obtained from HTML video metadata or a bounded media metadata probe. Unknown dimensions are shown as unknown. Sources need not be alternate versions of the same video. HLS, DASH, fragmented audio/video merging, conversion and frame-by-frame playback are not yet implemented. DRM is not supported. Download only content you may download. Signed update flow still requires a real device test after signing configuration.

## QA
CI runs the release policy unit test and Android debug assembly on each relevant main push. A signed release is built and its APK signatures verified only with persistent signing secrets.
