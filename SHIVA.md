# SHIVA Video Downloader

HTTPS browser with a separate Downloads tab, persistent AdBlock switch, direct download button and selector of detected video sources with measured resolution where available. Highest known resolution is selected initially. Downloads go to Android Downloads.

## Browser and downloads
- Bare domains (e.g. `example.com/path`) automatically receive HTTPS; `www` is never required or added. Explicit HTTP links are upgraded to HTTPS, and HTTP-only sites remain unsupported.
- The Downloads tab reads Android DownloadManager status and shows active/waiting/paused/completed/failed items, known bytes and progress, and opens completed videos. Android may remove entries from its history when files are deleted. Existing files in shared Downloads are not deleted by this feature.
- AdBlock is enabled by default and persisted across launches. The user can disable it and the current page is refreshed. It blocks a curated list of known advertising/tracking domains on subresource requests; not all ads (especially first-party or embedded video ads) are blocked.

## Play Protect report and remediation
The personal test APK (shiva-personal-1009) was blocked by Play Protect. Do not install it or disable Play Protect. The exact detection reason is unknown. The publicly exposed test signing identity has been withdrawn; no builds use it. The app no longer requests REQUEST_INSTALL_PACKAGES or contains an internal APK installer/provider. The Update button checks the official GitHub release feed and opens its exact download link in the user's browser. Android handles all installation and signature verification. Do not attempt to circumvent a Play Protect classification; if an appropriately signed revised APK is still incorrectly blocked, use Google's official developer appeal process.

## One-time signing setup — no CLI
In repository Settings > Secrets and variables > Actions, select New repository secret. Name it SHIVA_SIGNING_MASTER and use a strong single-line randomly generated password of at least 32 characters (use a password manager). Save the password securely outside GitHub too. Never send it in chat or commit it. The workflow uses the password to create a dedicated private APK signing key once, with the key backed up only as AES-256 encrypted ciphertext (PBKDF2) in the repo. It decrypts that same key for each build. Do not rotate or lose the password after this setup. No signed APK is published without the secret. The earlier experimental APKs and their test key are not suitable for use.

A new private-key version may require one clean installation because earlier previews were signed with other keys. Old shared Downloads files are separate from app data. Updates require Android confirmation. Neither device testing nor a guarantee against Play Protect flags is implied by a successful CI build.

## Limitations
Real dimensions where available. Sources can represent different videos. HLS, DASH, fragmented audio/video merging, conversion and frame-by-frame playback remain unimplemented. DRM is not supported. Download only authorized content.

