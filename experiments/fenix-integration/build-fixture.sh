#!/usr/bin/env bash
# Build a tiny separate instrumentation APK for a disposable CI emulator only.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
tools_dir="${1:?Android build tools}"
secret_dir="${2:?ephemeral signing work directory}"
output="${3:?output directory}"
platform="$(find "$ANDROID_HOME/platforms" -name android.jar | sort -V | tail -1)"
test -f "$platform"
work="$secret_dir/fixture"
mkdir -p "$work/classes" "$work/dex"
cat > "$work/AndroidManifest.xml" <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.shiva.video.migrationfixture">
  <uses-sdk android:minSdkVersion="29" android:targetSdkVersion="35"/>
  <application android:hasCode="true" android:label="Disposable SHIVA migration fixture" android:allowBackup="false"/>
  <instrumentation android:name="org.shiva.video.migrationfixture.FixtureInstrumentation" android:targetPackage="org.shiva.video.browserpreview"/>
</manifest>
XML
"$JAVA_HOME/bin/javac" -source 8 -target 8 -classpath "$platform" -d "$work/classes" "$here/FixtureInstrumentation.java"
mapfile -t classes < <(find "$work/classes" -name '*.class')
"$tools_dir/d8" --lib "$platform" --min-api 29 --output "$work/dex" "${classes[@]}"
"$tools_dir/aapt" package -f -M "$work/AndroidManifest.xml" -I "$platform" -F "$work/unsigned.apk"
(cd "$work/dex" && zip -q "$work/unsigned.apk" classes.dex)
"$tools_dir/zipalign" -f 4 "$work/unsigned.apk" "$work/aligned.apk"
apk="$output/SHIVA-Migration-Emulator-Fixture.apk"
"$tools_dir/apksigner" sign --ks "$secret_dir/preview.p12" --ks-key-alias shiva-preview --ks-pass env:SHIVA_PREVIEW_PASSWORD --key-pass env:SHIVA_PREVIEW_PASSWORD --out "$apk" "$work/aligned.apk"
"$tools_dir/apksigner" verify --verbose --print-certs "$apk"
