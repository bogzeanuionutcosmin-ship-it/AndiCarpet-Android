# Stage 4: local media tools (internal emulator source)

Ports the existing SHIVA gallery, media metadata, theme, local player, capture
destination and content-URI library into the same native Fenix application.
There is no second launcher, exported activity, broad media permission, external
browser, independent credential store or cookie migration. Regular-tab menu
**Galerie SHIVA** uses the existing Android SAF import picker. The catalog keeps
its legacy preference name, URI records, categories and favorites; successful
old stream records are read without starting or mutating the old transfer
runtime. Existing DownloadManager results are still imported. The player retains
local video, audio and image display, position, speed, zoom, frame stepping,
captures and PiP. It compiles against the same Media3 version as legacy SHIVA.

This is not a production release. The internal package and signature cannot
replace stable SHIVA. Gallery and player are inaccessible for private tabs,
unsupported Android versions and profiles with the legacy app/gallery lock
enabled until window/lifecycle protection is validated. The previous app
continues to have its original gallery and full export functionality. Native
download history, local trim/compression and MP3 export queue are **not yet
ported**; don't advertise them or enable a stable upgrade. The internal player
has no nonfunctional export action. The existing stable APK, signing and updater
feed are not modified.

Run the local regressions:

```sh
python3 experiments/fenix-local-media/test-local-media.py
```

The source adapter is applied only after the stage 3 media integration for
the pinned upstream revision. Local tests check exact patch guards, retained
library data, no second app or broad permission, lock/SDK restrictions and local
player parity boundaries. Exact upstream source anchors were also applied in a
temporary copy. A disposable Android UI test is now wired to seed a synthetic 64×48 image and old completed download record, open the gallery from the browser, decode the actual image in the player, favorite it, and verify persisted catalog state without modifying old history. Full Android compilation and runtime validation remain required.
Before a stable upgrade, exercise import, gallery filtering, playback, capture,
PiP, rotation, app restart and protected/profile isolation on Android;
integrate native download history and all existing export actions; complete the
remaining browser/media feature parity and authentication/release gates.
