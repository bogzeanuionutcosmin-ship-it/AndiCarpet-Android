# Standalone Firefox / Fenix runtime acceptance — isolated experiment

**No production migration or release. No claim that Google OAuth is fixed.**

The current SHIVA 0.5.43 build uses Android WebView; Custom Tabs and external
Chrome open another browser profile. The reported failure is confirmed by
that design. The GeckoView and desktop Firefox fixture probes do not validate
third-party Google authentication. Changing embedded engines is not enough.

## Gate 1: real standalone Android browser baseline

The new workflow installs Mozilla's unchanged Firefox 161.0 APK for x86_64 on
an isolated disposable emulator from the official release archive. It verifies
the APK signature structure and records the SHA-256 digest and signer; it does
not assert an independently pinned signer. Android UI automation clicks only
fixture controls and known fresh-browser onboarding skip controls. The local
HTTP server uses a synthetic persistent HttpOnly first-party session, with no
credentials, and serves the original synthetic 2160p attachment only while that
session is valid. The script checks:

- actual browser session acquisition, without a native WebView;
- browser-created second tab sharing the first-party session;
- process force-stop/restart retains the persistent session;
- browser-native download to Android Downloads and SHA-256 byte match.

The workflow requires these checks to pass; a server-only fixture result is not
an Android runtime pass. It never uses the production signing key, publishes
an APK, reads a real cookie, or visits an external authentication provider.
This is a stock browser baseline, not a Fenix fork, extension integration,
media-selector feature or Google OAuth result.

## Gate 2: real OAuth and architecture decision

The owner can test ordinary third-party Google sign-in in **Firefox for Android**
itself (from the official store), with a non-sensitive test account/site where
access is allowed. Check sign-in returns to that site in Firefox, a second tab
shows the login, and restarting Firefox preserves the site session. No access
tokens, passwords, cookie export, OAuth URLs or account screenshots are needed.
This distinguishes a browser-native session from the existing Chrome handoff.
It does not establish that a future branded fork will be accepted.

Only after this evidence consider a standalone Fenix-based browser (GeckoView +
Android Components + Fenix), keeping browser-owned OAuth and browser-native
access paths. No user-agent spoofing, script injection into authentication
pages, importing Chrome cookies or capturing a third-party OAuth callback.
A browser fork must validate normal auth again under its own identity, use
upstream security updates and comply with Mozilla licensing/trademark terms.
The current container lacks Android SDK/emulator and has 19 GB free; a full
Chromium build needs at least 100 GB per upstream instructions. Fenix artifact
mode is the first build route to assess on suitable infrastructure; upstream
`./mach gradle fenix:assembleDebug` builds the frontend. No fork was built here.

## Gate 3: feature parity before signed migration

Validate native navigation, persistent/isolated private sessions, redirects,
background tabs and large tab grids, declared media resolution detection with
explicit user approval and permitted content, preview, clear HLS/DASH and
native downloads (where supported), gallery, translation, AdBlock, updates,
package identity and upgrade/import strategy. Do not equate opening an external
browser with signing in to SHIVA. Keep production 0.5.43 intact while the
standalone architecture is unverified. No universal authentication promise.

Upstream references:
- https://developers.google.com/identity/protocols/oauth2/policies
- https://firefox-source-docs.mozilla.org/mobile/android/
- https://firefox-source-docs.mozilla.org/mobile/android/fenix.html
- https://archive.mozilla.org/pub/fenix/releases/161.0/android/fenix-161.0-android-x86_64/
- https://chromium.googlesource.com/chromium/src/+/main/docs/android_build_instructions.md

Local fixture and UI matching only:

    node --test experiments/fenix-runtime/test-fixture.cjs
    python3 experiments/fenix-runtime/test-android-test.py
    bash -n experiments/fenix-runtime/run-android.sh

## Cross-site sign-in return regression (synthetic only)

The runtime fixture now includes an independent **local demonstration provider**
(`localhost:18080`) and site (`127.0.0.1:18080`). The browser follows a normal
cross-site redirect, user-clicks the demo approval, returns to the fixed site
callback, and acquires the site's own persistent session. The fixture rejects
missing/wrong browser state, invalid code, repeated approval/callback and other
hosts; neither credentials nor tokens from an external identity provider exist.
The server records only fixed route names, statuses and whether the synthetic
session was present, never state/code values. Android repeats the second-tab and
force-stop/restart checks after this separate sign-in. These are not real OAuth
provider integration or proof of Google compatibility.

    node --test experiments/fenix-runtime/test-fixture.cjs experiments/fenix-runtime/test-demo-sso.cjs
    SHIVA_BROWSER_ENGINE=firefox node experiments/fenix-runtime/test-demo-sso-browser.cjs

The HTTP regression and real desktop Firefox persistent-profile navigation
passed locally. The initial two stock Android runs failed before visiting the
site: first the first-run terms screen, then the optional default-browser role
chooser. The updated UI driver explicitly declines that dialog only on its
fresh disposable test emulator. Stock Firefox Android run `47675965733`
subsequently passed the native and redirect fixture checks.

## Provider popup return regression (synthetic only)

Some sign-in sites open a provider window rather than redirecting the site's
existing tab. The local fixture now also tests a user-initiated `window.open`,
the provider approval and a server-bound one-time callback, then a same-origin
completion page that sends a fixed, non-secret message to its opener and closes.
The opener validates message origin and source, reloads normally, and must
receive an authenticated first-party response. The Android driver requires the
original site to become visibly authenticated without another VIEW intent or
manual navigation. This distinguishes working popup return from silently
opening a separately authenticated tab. Ordinary background-tab preferences
must not block explicitly initiated provider interaction during a future port.
The HTTP rejection and callback checks pass locally; the added popup UI case
requires its own browser runtime result. The already-running preview workflow
uses the earlier fixture revision, so its successful result would not by itself
validate this new popup case. No production application changes or Google tests.
