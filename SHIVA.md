# SHIVA Video Downloader — personal test edition

One-screen HTTPS browser, download button, selector of detected direct video sources and real resolution where available. Highest known resolution is selected initially. Downloads go to Android Downloads.

## Install once, update in the app
No GitHub CLI, repository secrets or separate PC setup is necessary. The personal edition is intentionally signed with a fixed **public test key**, used only with package `org.shiva.video.personal`. It is not a secure production signing identity. Anyone can sign APKs with this key; install only the APKs from this repository. A future production edition must have a different signing identity and package name. The old experimental app can coexist with this edition or be uninstalled. No changes were made to existing AndiCarpet releases.

The workflow tests the app, compiles and verifies the APK, then publishes under `shiva-personal-<versionCode>`. Each version code is 1000 + GitHub Actions run number. The app checks for newer personal releases on startup and via Update. It accepts only the expected GitHub release URL and APK name, checks GitHub’s SHA-256 asset digest, package/version/certificate and launches the Android installer. Android requires user confirmation; silent installation is not supported. The first update may require granting SHIVA permission to install apps. A public certificate cannot authenticate the publisher; the HTTPS repository is the trusted distribution source.

## Current limitations
The selector only reports dimensions actually read from HTML video metadata or a bounded media probe. Sources may represent different videos. HLS, DASH, fragmented audio/video merging, conversion and frame-by-frame playback are not yet implemented. DRM is not supported. Download only authorized content. Device installation/update testing is still needed.

The earlier private-key setup script is retained for reference but is no longer used for personal builds. Do not run it for this edition.
