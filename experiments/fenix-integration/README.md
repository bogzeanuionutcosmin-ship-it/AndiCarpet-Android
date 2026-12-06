# SHIVA same-application migration, stage 1 — internal integration

Owner requirement: one final application and the existing stable Update flow;
no separate applications installed on the owner's phone. The existing stable
package, signing key, and version numbering must remain the upgrade contract.
This source port is compiled only with the isolated emulator identity for now.

The pinned Fenix SettingsFragment receives a SHIVA section. The importer reuses
the existing BrowserStorage/BrowserSession parser, reads only the normal browser
snapshot, preserves tab order, titles and distinct duplicate tabs, filters
known authentication pages and potentially credential-bearing URL parameters,
and uses deterministic UUIDs for retry. Source data is left untouched. If
the old app-level lock is enabled, migration fails closed until that lock has
been ported. No private tabs, passwords, cookies or external browser sessions
are moved. The user must confirm the count before import; native tab additions
are lazy and preserve the current selection (a blank initial tab when needed).
Native bookmarks storage deduplicates by URL. The native session is saved
before marking migration complete. Bookmark sync behavior is disclosed in
the confirmation. Source snapshot remains available if a retry is necessary.

The Update entry uses the original Updater and ReleasePolicy, which accept only
the repository's stable tags, exact filename and official download URL. It is
not exposed in an emulator build. Future production must preserve increasing
SHIVA versionCode values rather than upstream Fenix version codes.

`test-integration.sh` tests the real Java migration plan, 82 tabs, sensitive
URLs, stable IDs and exact upstream patch-context guards. The source patch is
validated against the pinned upstream SettingsFragment. Android compilation,
native storage and Settings UI still need CI runtime verification. An isolated
instrumentation fixture writes only synthetic metadata into the CI package;
the actual UI reviews and imports it, then the fixture checks completion and
the original snapshot. It is not part of the production APK.

Remaining gates: preserve app/gallery lock, native downloader and media quality
selector, preview, stream and local-media tools, gallery, translation, tab/UI
behavior and rotation, site preferences/ad blocking, upgrade/signature/version
parity, legal and security review, real Google sign-in acceptance. No stable APK
is published merely because synthetic tests pass. The original WebView stable
line and its separately validated rotation fix are not replaced by this step.
