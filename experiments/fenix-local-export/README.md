# SHIVA stage 5 — local exports (internal native browser only)

Reuses SHIVA's existing Media3 video transformer and pinned Shine JNI MP3 encoder.
The regular local player exposes trim/compress and MP3. A compact gallery menu
opens a bounded background conversion queue or the existing SAF destination
picker. Local input must be an accessible content URI; no web extraction, new
account or standalone app is involved. Output names are unique, copies are
validated before publishing, and originals are not modified. Completed exports
are listed in the same gallery; interrupted exports are marked failed on
restart. Private and protected profile access remains gated as in stage 4.

Gallery import asks the native browser store for regular COMPLETED downloads,
resolves their existing file URI with the upstream download utility and
registers only accessible media content URIs. It does not import in-progress
files, private records, or browser source URLs.

The CI build ports pinned source after stage 4, compiles the original JNI encoder
with pinned Android NDK 27.2.12479018 for the requested ABI, includes the upstream
license, and verifies the library is in the signed preview APK. The internal
Android test downloads a synthetic 2-second H.264/AAC file, opens it in the
gallery, converts to trimmed 480p MP4 and MP3, validates actual codec and
duration with ffprobe, and verifies that the original file hash is unchanged.

Local tests validate patch anchors and scope, fixture responses and APK
metadata. Android compilation and conversion runtime are still CI gates, not
claims of completed validation. This is not a production release; the stable
update feed and installed package are unchanged.
