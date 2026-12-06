# GeckoView feasibility — internal experiment

This project is independent from SHIVA's production Gradle project, package,
storage and release workflow. The experiment is x86_64-only for CI and creates
no signed APK, release, or published artifact. Its browser navigation and
built-in WebExtension are limited to a controlled loopback HTTP fixture.

## Why this exists

SHIVA's WebView and the user's external browser do not share their session
stores. Opening an OAuth URL in Chrome can complete authentication there, but
does not authenticate an unrelated WebView. A different embedded engine also
does not automatically inherit external browser cookies.

Google's OAuth policy prohibits embedded user agents under developer control
where the developer can inject scripts or inspect session cookies. GeckoView's
WebExtension/native messaging capability is useful for media metadata, but
does not constitute approval for Google sign-in. This probe does not contact
Google, change user agents, read cookies, intercept OAuth responses, use real
accounts, or claim to fix third-party sign-in. Only an authorized OAuth client
with a supported callback can receive its own authentication result; it cannot
transfer another website's session in general.

References:
- https://developers.google.com/identity/protocols/oauth2/policies
- https://developer.android.com/develop/ui/views/layout/webapps/overview-of-android-custom-tabs
- https://firefox-source-docs.mozilla.org/mobile/android/geckoview/consumer/web-extensions.html
- https://maven.mozilla.org/maven2/org/mozilla/geckoview/geckoview/161.0.20261130185826/

## Tests and interpretation

`test-observe.cjs` exercises the fixture-only metadata script in Node.
The Android instrumentation tests must run in order, against the same app
profile. The CI job starts an Android API 35 x86_64 emulator and:
1. Clears the experiment's storage once before the first test.
2. Verifies a synthetic first-party cookie login, redirect, reuse across regular
   tabs, isolation of a private tab, and regular session after tab switching.
3. Force-stops the target app without deleting its storage, starts the next
   instrumentation process, and checks regular login persisted while a new
   private tab remains signed out.
4. Runs an independent metadata test, verifying a built-in WebExtension reports
   the highest of two **declared** media heights (2160p) before playback, without
   accessing credentials. The extension requires the documented GeckoView
   native messaging permissions (including geckoViewAddons), but is restricted
   to the local fixture. No general browsing privileges are granted.

The extension test is a bridge/metadata proof, not a test of scraping player
manifests, actual HLS playback, downloading, DRM, or site-specific authorization.
Passing the fixture tests does not establish Google OAuth compatibility.

## Production migration gate

| Capability | Status / next validation |
| --- | --- |
| First-party login and normal/private tabs | Android fixture test |
| Persistent session across process restart | Android fixture test |
| Native metadata bridge before playback | Fixture, not real player/HLS |
| Google / external OAuth | Not validated; use allowed browser/client flows |
| Existing SHIVA player, HLS, media detection, downloads, ad blocking, translation, gallery | Not migrated or regression-tested here |
| Release | No production change; no experimental publication |

Do not merge this experiment into the production application until a compliant
authentication design and the existing functionality have been validated.
For general websites that insist on external OAuth, Custom Tabs can display
the external browser's session without pretending to share it with an embedded
engine; they also do not offer SHIVA arbitrary page access. The product needs
to make that limitation explicit.
