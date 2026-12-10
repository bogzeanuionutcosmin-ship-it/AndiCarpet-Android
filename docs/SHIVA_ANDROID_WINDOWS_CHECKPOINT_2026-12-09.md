# SHIVA Browser & Video Downloader — checkpoint 2026-12-09

Repository: `bogzeanuionutcosmin-ship-it/AndiCarpet-Android`, branch `main`.
Baseline before this documentation commit: `974e83d9bb6f2ab0880974ff660d10143677b399`.
Read this checkpoint and the existing [SHIVA.md](../SHIVA.md) before further work. Preserve Codex's work and all approved behavior. Recheck current HEAD, workflows and stable release feed; newer verified work takes precedence.

## Owner decisions

- Complete Android development, validation and stable publication FIRST. Only then start the Windows implementation.
- Continue autonomously, without unnecessary confirmations or intermediate reports. Commit incremental verified work directly to main; do not overwrite concurrent changes or weaken tests.
- One Android application: the owner wants an in-place update of existing SHIVA, not a second preview installed on the phone.
- Windows: a desktop Firefox-based application, not Android emulation, with the same SHIVA functionality, Romanian UI, efficient resource use on modest PCs. Optional cross-device bookmarks/settings sync is a future possibility, not a prerequisite or approved cloud implementation.
- No stable release merely because an experimental packaging job is green. No access-control, CAPTCHA, countdown, DRM or platform security bypass. Respect user consent, authorized media and existing signing protections.

## Confirmed Android evidence

The newest validated Fenix preview source is `61c0e7d5021f2a7cb540bed5b70e53b990fe46ba` (2026-12-10). The earlier runs below preserve the history of the individual regression fixes.

| Gate | Result |
| --- | --- |
| Current Fenix x86_64 preview | [48252677097](https://github.com/bogzeanuionutcosmin-ship-it/AndiCarpet-Android/actions/runs/48252677097) passed local checks, signed non-debug assembly, Release Lint and all emulator assertions. [Artifact 16259164335](https://github.com/bogzeanuionutcosmin-ship-it/AndiCarpet-Android/actions/runs/48252677097/artifacts/16259164335), archive SHA-256 `550f497c4bd70b4804483c6cfe09f51741310697db1b4a4e48b1d003a015c292`. |
| Current Fenix ARM64 preview | [48257422586](https://github.com/bogzeanuionutcosmin-ship-it/AndiCarpet-Android/actions/runs/48257422586) passed signed non-debug assembly, APK checksum/signature and AArch64 Gecko and MP3 library verification. [Artifact 16261583489](https://github.com/bogzeanuionutcosmin-ship-it/AndiCarpet-Android/actions/runs/48257422586/artifacts/16261583489), archive SHA-256 `b9562fd03838e4be16e54acea5f84d681c3c1312cf12de198a16845982dcac9e`. |
| Legacy WebView full runtime suite | [47967267143](https://github.com/bogzeanuionutcosmin-ship-it/AndiCarpet-Android/actions/runs/47967267143) passed; authenticated MP4/HLS, restart/range and pause recovery among its checks. |
| Legacy signed upgrade | Runs 47793839757, 47796439749 and 47799345966 passed upgrade from shiva-stable-1043 without publication; see SHIVA.md for exact candidate details. |
| Native Fenix x86_64 signed preview and release lint | [48038036072](https://github.com/bogzeanuionutcosmin-ship-it/AndiCarpet-Android/actions/runs/48038036072): both build and lint succeeded at c41c73e007d4f80bb1fd5854899c1c6eb3efeda2. Original emulator failure was superseded by the exact-APK retest below. |
| Native complete Android emulator retest | [48046467457](https://github.com/bogzeanuionutcosmin-ship-it/AndiCarpet-Android/actions/runs/48046467457): success, non-skipped full assertions, source-compatible test revision 236ebecd4c2f0c716c46231e059f1d302e6050b6. Artifact 16159060287, archive SHA-256 7652e822ca447dc5ffa906edf4ff3ebbc48ff2dd5a062720482f2375227f3593. |
| ARM64 package verification | [48247845115](https://github.com/bogzeanuionutcosmin-ship-it/AndiCarpet-Android/actions/runs/48247845115): job 148110649063 completed successfully, including retained evidence validation, verified signed non-debug ARM64 build, APK checksums and ELF64/AArch64 Gecko and MP3 libraries, retained packaging evidence. No physical ARM64 runtime test or production signing implied. |

Native emulator validated synthetic first-party session creation/persistence, synthetic external-provider redirect/popup, fixed SHIVA menu scrolling both directions, declared pre-play 2160p selection and exact file SHA-256, Smart Link opt-in and verification-status UI, explicit failed HTTP download retry after process restart and missing partial, native gallery/import/favorites, image-search panel return, real trim/compressed MP4 and MP3 exports with unchanged original hash, regular bookmark/tab import consent and credential lock lifecycle. Actual Google OAuth and live search-provider transport are not established by synthetic tests.

Last CI-only fix 974e83d: GitHub CLI ANSI log retrieval for ARM64 evidence; strict exact selection, ancestry, lint, artifact and runtime checks retained. No app-source change.

## Android next work (not yet complete)

The last public SHIVA release is still `shiva-stable-1043`. Its APK contains arm64-v8a, armeabi-v7a, x86_64 and x86 libraries. The pinned Fenix packaging includes the first three architectures. Compatibility with existing 32-bit x86 installations and a production-signed upgrade remain open. The current mission is Android only.

The Fenix gallery, local player, export list and reverse-image search now use the same Activity-scoped device credential gate, including profiles with the gallery lock only. Media access starts after unlock and protected player playback pauses when the Activity loses foreground access. PiP remains available for unprotected media. The local integration and source patch suites passed. Preview CI must still compile the change and run the real Android PIN cancellation, gallery/player unlock and relock assertions.

The Fenix importer now permits protected metadata after the current browser Activity is unlocked and the user confirms the reviewed snapshot. It offers opening the previously selected eligible tab and cancels an active import when Settings pauses. The direct-source selector now requires a decoded preview before offering download, reads current and lazy declarations on each player, and excludes identifiable ad elements. Smart Link now uses the approved regular Gecko session to follow bounded HTTPS redirects and shares the legacy local history format. Local source, migration and HTTP fixture tests passed. The new Android assertions and production upgrade checks still require CI. The signed release verifier compares the APK native architectures against the previous release before an upgrade can be offered.

The Fenix build now includes a separate on-device hostname filter with the existing global and exact-host preferences. The regular browser remembers desktop mode by host, and the automatic English switch uses Fenix's on-device translation state. The browser image context menu stages a selected image in app-private cache for crop and reverse search with the existing provider consent and quota checks. The `SHIVA APK` workflow has an independent `validate_fenix_upgrade` run for a signed x86_64 install over the public stable APK, using the existing package and certificate. The signed test APK stays on the disposable runner. These source integrations have local patch coverage. Android runtime, production signing and public release evidence are recorded only after the respective jobs succeed.

1. Audit actual feature parity between the current production WebView app and integrated Fenix 161.0.1 preview. Use existing source and tests, do not redo verified stages unless changes affect them.
2. Close gaps in supported clear HLS/DASH downloads, authorized public video engine, preview/source association, AdBlock and navigation preferences, translation, gallery protection, media tools, Smart Link user-driven status/redirect support, download management and other previously documented features. Determine actual gaps from code rather than assume all are absent. Keep existing data private and originals unchanged.
3. Build a safe production migration path: existing production app ID and signing identity, monotonically increasing version code, non-destructive storage/preferences migration, upgrade over stable baseline, preserve supported bookmarks/tabs/gallery/settings. Do not copy passwords or cookies between engines or claim legacy sessions transfer. Validate app-lock and private-data isolation, failed upgrade handling, and actual installed update path. Real provider sign-in may require ordinary user sign-in; do not bypass restrictions.
4. Require source checks, full affected emulator regression, ARM64 packaging, production-signed upgrade regression, and honest disclosure of device/provider tests still unverified. Only publish a stable release via the authorized existing workflow after applicable release gates pass. Existing stable SHIVA release last documented as shiva-stable-1043; verify actual feed (repository also hosts unrelated AndiCarpet releases). No new stable SHIVA release was published in this checkpoint.

## Windows scope approved for AFTER Android

Use desktop Firefox as the proposed native browser base, not an Android emulator. Audit licensing, source-build feasibility, Windows architecture/toolchain, existing reusable code and packaging before selecting details. Preserve browser-owned sign-in and secure local storage. Planned functionality: pre-play declared video detection with highest available resolution selected, multiple downloads with progress/pause/resume/retry, AdBlock, user-driven Smart Link, local gallery, player with slow playback and frame stepping, trim/compress/MP3 exports, reverse-image search, Romanian UI, signed/update verification and low-resource operation. Keep file operations bounded and originals untouched. Sync of bookmarks/settings is optional future work. No Windows implementation or build has been started or validated at this checkpoint.

## Resume instruction

Continue from current main, starting with the Android feature-parity and production-migration audit. Use GitHub Actions for builds; report actual results, not assumed completion. If source changes invalidate previous evidence, rerun affected gates. Keep this checkpoint and SHIVA.md current. Only after Android stable publication, proceed with Windows.


### Native migration consent and sensitive URL hardening (2026-12-09)

The current main baseline is `96391a3`; the GitHub release feed still lists `shiva-stable-1043` as the newest stable SHIVA release. Native metadata import previously re-read the legacy snapshot but then imported the original reviewed plan even if the snapshot had changed. The import now compares the complete ordered eligible metadata (IDs, URLs, titles, bookmarks, selection, skipped count and gate flags), rejects stale consent before modifying native storage, and uses the revalidated plan. The migration-only URL filter also rejects nested percent-encoded sensitive parameter keys and explicit authentication/reset/callback paths; ordinary eligible URLs are not rewritten. Added Java regression cases for stale metadata with unchanged counts, selection changes, nested encoding, ordinary search and anchors. Source changes require a fresh native CI build, lint and affected Android regression; these new results have not yet been established. Protected legacy metadata and gallery remain gated; clear HLS/DASH, source preview and other parity gaps and production-signing upgrade remain outstanding. No stable release or Windows source change.
