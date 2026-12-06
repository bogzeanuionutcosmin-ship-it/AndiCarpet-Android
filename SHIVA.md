# SHIVA Video Downloader

HTTPS browser with a separate Downloads tab, persistent AdBlock switch, direct download button and selector of detected video sources with measured resolution where available. Highest known resolution is selected initially. Downloads go to Android Downloads.

## Browser and downloads
- Bare domains (e.g. `example.com/path`) automatically receive HTTPS; `www` is never required or added. Explicit HTTP links are upgraded to HTTPS, and HTTP-only sites remain unsupported.
- The Downloads tab reads Android DownloadManager status and shows active/waiting/paused/completed/failed items, known bytes and progress, and opens completed videos. Android may remove entries from its history when files are deleted. Existing files in shared Downloads are not deleted by this feature.
- AdBlock is enabled by default and persisted across launches. The user can disable it and the current page is refreshed. It blocks a curated list of known advertising/tracking domains on subresource requests; not all ads (especially first-party or embedded video ads) are blocked.

## Error log and image downloads
- In Downloads, Error log and per-failure details give the exact DownloadManager reason/status code, transferred bytes, timestamp, source domain and suggested checks. Reports are stored locally (last 100 events) and can be copied. Full URLs, query strings, cookies and credentials are intentionally excluded. Failed records are collected when the Downloads tab is opened/refreshed. Diagnostic on the browser screen reports missing direct sources and observed HLS/DASH/blob/segmented formats; supported HLS and DASH manifests are parsed for the quality selector, and other structures are diagnosed.
- Hold an image for two seconds without moving. SHIVA selects an explicitly exposed original URL, direct full-image link, or highest declared srcset variant; otherwise it uses the visible image source and states original resolution is unconfirmed. Image bytes are downloaded without resizing, to Downloads. If a site exposes only a thumbnail, hides the source in a cross-origin frame, uses a blob or restricts access, the original cannot be guaranteed. The Downloads tab opens image files as images.
- Error reasons are diagnostic evidence, not proof of a server's internal cause. No diagnostic data is sent automatically.

## Play Protect report and remediation
The personal test APK (shiva-personal-1009) was blocked by Play Protect. Do not install it or disable Play Protect. The exact detection reason is unknown. The publicly exposed test signing identity has been withdrawn; no builds use it. The app no longer requests REQUEST_INSTALL_PACKAGES or contains an internal APK installer/provider. The Update button checks the official GitHub release feed and opens its exact download link in the user's browser. Android handles all installation and signature verification. Do not attempt to circumvent a Play Protect classification; if an appropriately signed revised APK is still incorrectly blocked, use Google's official developer appeal process.

## One-time signing setup — no CLI
In repository Settings > Secrets and variables > Actions, select New repository secret. Name it SHIVA_SIGNING_MASTER and use a strong single-line randomly generated password of at least 32 characters (use a password manager). Save the password securely outside GitHub too. Never send it in chat or commit it. The workflow uses the password to create a dedicated private APK signing key once, with the key backed up only as AES-256 encrypted ciphertext (PBKDF2) in the repo. It decrypts that same key for each build. Do not rotate or lose the password after this setup. No signed APK is published without the secret. The earlier experimental APKs and their test key are not suitable for use.

A new private-key version may require one clean installation because earlier previews were signed with other keys. Old shared Downloads files are separate from app data. Updates require Android confirmation. Neither device testing nor a guarantee against Play Protect flags is implied by a successful CI build.

## Limitations
Real dimensions where available. Sources can represent different videos. General conversion and frame-by-frame playback remain unimplemented. DRM is not supported. Download only authorized content.



## Streaming and sign-in sessions
- Normal first-party WebView cookies and DOM storage stay app-local; persistent cookies are flushed when a page finishes loading and on pause. Sites can still expire session-only cookies or require a new login. No password collection or authentication bypass.
- Identifies HLS and DASH manifests requested by the embedded browser. Shows declared resolution and bitrate, highest known resolution first. HLS VOD master/media playlists can be downloaded if clear, finite and without byte-range/discontinuities. MPEG-TS stays .ts; fMP4 stays .mp4. Alternate audio is combined with video using Android MediaExtractor/MediaMuxer when compatible. DASH supports static single-Period MP4 SegmentList or SegmentTemplate (finite positive timeline repeats or duration); compatible separate audio/video are muxed to MP4.
- Two concurrent stream jobs plus eight waiting; progress by segments, bytes and assembly phase in Downloads. Completed files publish through MediaStore Downloads only after validation/assembly. Failed jobs produce an Error log; stream history is local. Keep SHIVA running during transfers: interrupted jobs are marked failed on the next launch, no background service/resume yet.
- Unsupported: encrypted/DRM streams, live, byte-range, DASH multi-period, negative timeline repeats, some codec/container combinations, blob-only streams, and sites that require other request headers. HTTP 401/403 is reported and never retried with guessed credentials. No private-content bypass. Android device playback/muxing needs real-device validation.
