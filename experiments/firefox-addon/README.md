# Firefox Android companion — isolated feasibility experiment

This is **not** a production SHIVA APK or an installable published add-on.
It deliberately works only on the synthetic local fixture. No changed SHIVA
release, no external account or site and no Google sign-in are tested.

## Approach

Use the real Firefox browser for authentication. The browser owns its
session. The add-on asks only for activeTab and scripting, runs only after a
user click, checks the exact fixture origin and path twice, and never reads,
copies, or exports cookies, credentials, headers, OAuth codes or media URLs
to a native app. The probe lists the fixture's explicitly declared 480p and
2160p file links in descending order before play. The user clicks an ordinary
same-origin download link in the page; the server independently verifies the
fixture session and serves an attachment. This is not a stream downloader.

Firefox Android no longer implements the WebExtensions downloads API
(removed in Firefox Android 79) and does not support native messaging.
A browser extension therefore cannot rely on those APIs to automatically
download into SHIVA's private gallery or transfer authentication state. It
does not guarantee Google sign-in on arbitrary websites, discovery of
undeclared resolutions, HLS/DASH downloads, cross-origin attachments or
DRM-protected media. Browser-native downloads depend on the site and server
permitting them. No protection or access restrictions are bypassed.

References:
- https://developer.mozilla.org/en-US/docs/Mozilla/Add-ons/WebExtensions/Developing_WebExtensions_for_Firefox_for_Android
- https://github.com/mdn/browser-compat-data/blob/main/webextensions/api/downloads.json
- https://developer.mozilla.org/en-US/docs/Mozilla/Add-ons/WebExtensions/API/runtime/connectNative
- https://developer.mozilla.org/en-US/docs/Mozilla/Add-ons/WebExtensions/API/runtime/sendNativeMessage
- https://developer.mozilla.org/en-US/docs/Web/HTML/Reference/Elements/a#download
- https://developers.google.com/identity/protocols/oauth2/policies

## Local tests

Requires current Node, ffmpeg and (for the browser test) Playwright Firefox.

    bash experiments/firefox-addon/generate-fixture.sh
    node --test experiments/firefox-addon/test-fixture.cjs
    npm exec --yes --package=web-ext@10.9.0 -- web-ext lint --source-dir experiments/firefox-addon/extension --warnings-as-errors

The desktop browser test executes the exact injected script directly in a
controlled page (not via an installed extension). It checks signed-out refusal,
first-party login, authorized binary download byte-for-byte, maximum declared
height before playback, selection in the originating tab, repeated scan,
session sharing across tabs, and rejection of other URLs. This is a desktop
DOM/native-download test, not a Firefox Android extension/API runtime test.

    npm install --prefix /tmp/shiva-test --no-save playwright@1.62.1
    /tmp/shiva-test/node_modules/.bin/playwright install firefox
    NODE_PATH=/tmp/shiva-test/node_modules SHIVA_BROWSER_ENGINE=firefox node experiments/firefox-addon/browser-test.cjs

## Android runtime gate (not yet run)

Use Firefox Android 142 or newer and a development device with remote
debugging enabled. On the host, generate videos, start the fixture, and
map the device's loopback port to the test server:

    bash experiments/firefox-addon/generate-fixture.sh
    node experiments/firefox-addon/fixture.cjs
    # In a second terminal:
    adb reverse tcp:18080 tcp:18080
    npm exec --yes --package=web-ext@10.9.0 -- web-ext run --target=firefox-android --android-package=org.mozilla.firefox --source-dir experiments/firefox-addon/extension

Follow Mozilla's Android extension debugging instructions and open
http://127.0.0.1:18080/watch on the test device. Confirm that the signed-out
page refuses probing, start the demonstration session, invoke SHIVA Media,
tap Caută rezoluții and return to the page. Verify 2160p first before playback,
then explicitly tap it to download. Check the real Firefox download manager
and file bytes. Repeat in a second tab without signing in again. Remove the
temporary add-on and adb reverse afterwards. Temporary developer install is
not regular user distribution; a release installation requires Mozilla
signing. No signing or distribution is performed by CI.
