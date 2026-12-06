# Standalone browser source prototype (emulator only)

SHIVA's WebView cannot assume a Google OAuth session from Chrome. A real
standalone browser source build is the next development environment. The
experiment uses the official upstream Fenix release tag `FIREFOX_161_0_RELEASE`
(commit `9c70d5d48c866afc2e581d6b7ff6de98a1371d99`), validates its revision and
patches only the debug application's package, launch label, icon and development
deep-link identity. The browser remains upstream. No authentication behavior,
user-agent, cookie store, TLS or authorization checks are modified. No Google
or any other account credentials are used.

The `fenix-source-probe` CI compiles directly from source in Mozilla's Android
artifact mode (prebuilt native Gecko components with the Fenix frontend built
from source) and checks the isolated `org.shiva.video.browserprobe` package.
The debug APK is **not** uploaded, signed for release, or published. It is not
a production SHIVA update, not safe as a real-account login test, not a feature
parity migration, and does not carry browser profiles from production SHIVA.
Upstream Mozilla source/branding and license distribution review is required
before any distributable product; this minimal lab identity is not that review.

Gates:
1. Build the actual standalone browser and verify its own first-party session
   and native download on the disposable emulator (the same `fenix-runtime`
   fixture as for stock Firefox). Fail closed on build or runtime errors.
2. Implement a non-debug, reviewed release candidate, with appropriate
   privacy settings, original branding and independent identity, then test
   normal Google OAuth at an authorized site with the owner's explicit login.
   Success on the upstream stock browser does not guarantee success on a fork.
3. Migrate existing SHIVA functionality and test it end to end before signed
   publication. The 0.5.43 production browser stays unchanged until then.

The local environment lacks SDK/emulator and the >=30 GB free space specified
by Mozilla's Linux instructions. Standard GitHub Actions runner is used for
this separate source-build experiment; it may be constrained by disk, time,
upstream artifact availability or dependency compatibility. No production
secrets are passed to it. Record actual CI outcome; do not claim a build pass
or OAuth pass in advance.

References: https://firefox-source-docs.mozilla.org/mobile/android/ ;
https://firefox-source-docs.mozilla.org/mobile/android/fenix.html ;
https://firefox-source-docs.mozilla.org/contributing/build/artifact_builds.html ;
https://github.com/mozilla-firefox/firefox/tree/FIREFOX_161_0_RELEASE ;
https://www.mozilla.org/en-US/foundation/trademarks/distribution-policy/ ;
https://developers.google.com/identity/protocols/oauth2/policies
