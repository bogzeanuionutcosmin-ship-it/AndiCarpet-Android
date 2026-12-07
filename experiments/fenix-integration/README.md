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

## Stage 1 Android result and stage 2 lock integration

CI run `47712700809` compiled the signed non-debug emulator browser, exercised
native first-party session persistence, synthetic external-provider redirect
and popup return, 2160p attachment byte verification, and the explicit import
UI (2 eligible background tab records, one bookmark, one sensitive URL omitted).
The independent stock browser runtime `47712700810` also passed. No real Google
account was used. No stable APK was published.

Stage 2 reuses the original Android `AppLock` credential prompt and the
`device_lock/app` flag. The application installs a per-Activity gate before
Fenix initialization on API 29+, keeps its window secure, covers the UI before
resume, uses a noncancelable secure credential gate, and hides underlying
accessibility nodes. The browser's native private-mode screenshot restriction
is retained; its regular-mode update cannot clear the SHIVA secure flag while
legacy app lock is enabled. Authorization is never persisted, is revoked on
pause, and is scoped to the current Activity and single outstanding prompt.
A completed system credential prompt can return to the same Activity within
five seconds. No credentials or biometrics are stored or read by the gate.
The original protected metadata-import restriction is deliberately unchanged.

Local regressions exercise cancellation, stale callbacks, destruction,
foreground/background boundaries and exact pinned-source patch contexts. The
separate signed emulator fixture seeds only the existing lock preference after
all stage 1 regressions. The UI test exercises no-credential refusal, Back,
Android PIN prompt cancellation, successful synthetic PIN entry, background
relock and process restart. It runs only on a disposable emulator. This is a
UI integration gate, not a complete security audit: native dialogs and other
windows, notifications, widgets, secondary activities and external-entry
surfaces still require explicit review before any protected-profile migration
or stable release. Gallery/player lock parity is still outstanding.

Stage 3 direct-file quality selection is documented in `../fenix-media/README.md`.
