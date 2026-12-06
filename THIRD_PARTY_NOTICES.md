# SHIVA video downloader — open-source notices

SHIVA's application source is licensed under GNU General Public License version 3 (see LICENSE), as approved by its owner. No warranty. Source for this APK and build instructions are available in this public repository; each released APK points to the exact source commit.

## Bundled engine and runtime

- youtubedl-android / common **0.18.1** — GPL-3.0, yausername and contributors. Complete upstream source, license and native build recipes: https://github.com/yausername/youtubedl-android/tree/0.18.1 . Maven coordinate: io.github.junkfood02.youtubedl-android:library:0.18.1.
- yt-dlp **2026.12.06**, copyright yt-dlp contributors and upstream contributors, Unlicense and bundled notices: https://github.com/yt-dlp/yt-dlp/tree/2026.12.06 . Official executable zip: https://github.com/yt-dlp/yt-dlp/releases/tag/2026.12.06 . Exact digest and retrieval recipe in tools/fetch-youtube-engine.sh.
- yt-dlp-ejs **0.9.0**, bundled by upstream yt-dlp, ISC/MIT: https://github.com/yt-dlp/ejs .
- QuickJS, MIT (Fabrice Bellard, Charlie Gordon and contributors); included by the Android wrapper. Source: https://github.com/bellard/quickjs and build information in the Android wrapper source.
- Python 3.11 runtime and bundled standard library, Python Software Foundation license and third-party notices: https://github.com/python/cpython/tree/v3.11.10 ; distribution and native runtime build recipes are available from the wrapper's tagged source and referenced Termux packages. 
- Kotlin standard library (Apache-2.0): https://github.com/JetBrains/kotlin .
- AndroidX Media3 1.5.1 (Apache-2.0), player/streaming preview: https://github.com/androidx/media/tree/1.5.1 .
- OkHttp 4.12.0 and Okio (Apache-2.0), HTTPS preview transport: https://github.com/square/okhttp/tree/parent-4.12.0 and https://github.com/square/okio .
- AndroidX WebKit 1.12.1 and AndroidX (Apache-2.0): https://github.com/androidx/androidx .
- Jackson (Apache-2.0): https://github.com/FasterXML/jackson .
- Apache Commons IO (Apache-2.0): https://github.com/apache/commons-io .

All third-party software retains its applicable copyright and license; see each linked upstream version for full notices and corresponding source. This app does not bundle FFmpeg.

## Browser filter lists

The EasyList authors (https://easylist.to/) — EasyList, GPL-3.0-or-later.
The packaged hostname and popup lists are derived from EasyList revision
`e8e8c447a97bc5e4f4669baa1e4054bbebfb3b83`. Original corresponding source:
https://github.com/easylist/easylist/tree/e8e8c447a97bc5e4f4669baa1e4054bbebfb3b83/easylist .
Licence: https://easylist.to/pages/licence.html . The extraction script,
`tools/fetch-ad-filters.py`, preserves only unconditional hostname rules and
hostname-only popup rules, excluding hosts with recognized exceptions and
major content delivery domains. It is not a full EasyList engine.

## Local media tools

- Shine fixed-point MP3 encoder (LGPL-2.0): https://github.com/toots/shine/tree/1fbbe00843feece1166cc06b6599b91c5401edfa . Built as a separate shared library using the pinned, unmodified corresponding source; full upstream license in app assets `SHINE_LICENSE.txt`. The app's JNI source and reproducible build recipe are in `app/src/main/cpp` and `tools/fetch-shine.sh`.
- AndroidX Media3 Transformer and Effects 1.5.1 (Apache-2.0): https://github.com/androidx/media/tree/1.5.1 .
- Google ML Kit on-device translation 17.0.3 and language identification 17.0.6: https://developers.google.com/ml-kit/terms .
