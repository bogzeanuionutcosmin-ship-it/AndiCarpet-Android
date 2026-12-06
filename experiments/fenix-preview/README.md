# Auth-only non-debug browser preview — not SHIVA production

The independent Fenix source lab built successfully and passed its first-party
session, tab/restart persistence and native 2160p attachment checks on Android.
Stock Firefox also passed the synthetic external-provider redirect checks. Those
results do not prove Google authentication in the new SHIVA package.

This separate build uses official Firefox/Fenix 161.0.1 (upstream tag
`FIREFOX_161_0_1_RELEASE`, exact commit `33d569888c777e03a147c8318550602589eca55d`).
It compiles the upstream **release** frontend with Mozilla native artifact mode.
The application has its own identity (`org.shiva.video.browserpreview`) and a
SHIVA launcher label/icon, with no legacy shared UID. The build is non-debuggable;
remote debugging and crash/telemetry build flags are disabled. Package-management
permissions are removed and merged manifest, ABI, signature, alignment, label,
no-backup and debug/profiling checks are enforced. The telemetry preference is
false by default. These are targeted configuration checks, not a comprehensive
security/privacy audit; normal browser/vendor services remain. No authentication,
user-agent, cookie, credential, Web PKI or access-control behavior is spoofed or
bypassed. It makes no claim to be an official Mozilla product.

## Build and validation

1. Compile and sign an x86_64 non-debug APK with a fresh one-time key created
   inside the disposable runner. Verify metadata and keep the verified x86_64
   build as an expiring emulator-only artifact. A separate fresh job verifies
   the transferred digest and exercises the real app on Android, including
   local external-provider redirect and popup return, second tab, restart and
   native download. No real accounts or user credentials are used by automation.
   A failed emulator job can be retried while the artifact is available without
   rebuilding the browser.
2. Only if step 1 passes, compile the ARM64 release variant using the same
   upstream revision and patch. Verify the signed APK and native ABI. There is
   no ARM64 emulator run; a physical ARM64 device must validate it.
3. Retain the ARM64 APK with digest and source notice as a short-lived GitHub
   Actions test artifact, **not a public GitHub Release or production update**.
   Access is subject to the repository's Actions artifact permissions. Its
   ephemeral key is NOT the SHIVA production key; later preview builds may need
   clean installation. Never disable Play Protect or bypass installer warnings.
4. On explicit user approval, the owner may try Google sign-in in this separate
   preview using a non-sensitive test account/site. Enter credentials only in the
   browser's genuine Google page, never in chat. Check that the actual site
   shows the account, survives a second tab and app restart. Do not equate the
   synthetic test with real OAuth. If Google refuses the preview, do not bypass
   that refusal.

This does not migrate SHIVA's downloader, gallery, player detection, translation,
ad blocking configuration or tab state. Original release package `org.shiva.video`
remains untouched. Complete production feature parity, branding/license review,
security review and real Google OAuth validation must precede stable publication.
Original upstream source is linked in the artifact's source notice, and patch
source and build instructions are in this repository. A test preview is not an
assertion of readiness for normal browsing or general real-account use.

References: https://wiki.mozilla.org/Firefox/Channels/Meetings/2026-12-03 ;
https://github.com/mozilla-firefox/firefox/tree/FIREFOX_161_0_1_RELEASE ;
https://firefox-source-docs.mozilla.org/mobile/android/fenix.html ;
https://firefox-source-docs.mozilla.org/contributing/build/artifact_builds.html ;
https://www.mozilla.org/en-US/foundation/trademarks/distribution-policy/ ;
https://developers.google.com/identity/protocols/oauth2/policies
