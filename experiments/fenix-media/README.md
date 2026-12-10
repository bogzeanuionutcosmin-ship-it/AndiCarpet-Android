# Native SHIVA direct-file resolution menu — internal integration

The pinned standalone browser now has a **Rezoluții video SHIVA** menu action
for an eligible regular browser tab. It explicitly invokes packaged extension
code in the selected page's top frame; the active tab and exact location are
rechecked before and during injection. No extension scan runs automatically.
The script groups each HTML video separately, considers only explicitly
exposed same-origin direct file sources, removes duplicates, sorts known
resolutions descending (including not-yet-played `<source>` metadata), and
labels unknown resolutions honestly. The selector opens a muted browser
preview of the chosen source. The download link appears after Gecko decodes
the first frame. The browser handles the transfer using its own session,
server authorization and file response. Scanning itself leaves media unloaded
and never interacts with the underlying player's controls. No cookies, passwords, authorization headers,
media URLs or other candidate data leave the browser through the bridge; only
a count and opaque request ID return to native code. Current-page URL is used
in memory to bind the request, never logged or stored by the bridge.

This bundled extension has HTTPS host permission to execute its packaged
script when explicitly requested. It has no cookie, webRequest or download
permission, no automatic content scripts and is disabled for private pages,
known authentication pages, password inputs and profiles with legacy app lock
until the protected-window audit is complete. HTTP is limited to the exact
synthetic loopback fixture routes. Cross-origin, blob, HLS/DASH and DRM-marked
sources are excluded. Data from a web page is only declared metadata, not a
verified maximum across any undeclared server-side options. These restrictions
are intentional; there is no generic site-specific URL reconstruction or
access-control bypass. Further review, support for original download/gallery
features and other release gates remain outstanding.

Local regressions verify declaration sorting, duplicate removal, grouping,
unknown resolution, source exclusions, stale tab and private rejection, and
exact source patch guards. The Android workflow uses protected synthetic 480p
and 2160p attachment paths, the 480p source declared first and playback not
started; the two labels must appear in descending order, scanning must not
fetch the video, and tapping 2160p must produce the exact SHA-256 file in the
native browser's Downloads via its existing synthetic login. No real accounts
or third-party media content are used. No APK is released to the owner.

CI run `47721295949` reached Kotlin compilation and rejected three callback
parameter-name warnings under upstream `-Werror`. Those overrides now match
`MessageHandler` exactly and the connection field is separately named. Strict
compilation remains enabled; local regressions pass again.
