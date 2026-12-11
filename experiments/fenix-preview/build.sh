#!/usr/bin/env bash
# Disposable hosted Linux runner only. Compiles from pinned source, not a repacked APK.
set -euo pipefail
repo="$(cd "$(dirname "$0")/../.." && pwd)"
abi="${1:?expected ABI}"
mode="${2:-full}"
upgrade_version="${SHIVA_FENIX_UPGRADE_VERSION:-}"
case "$mode" in
  full|apk|lint) ;;
  *) echo 'Expected build mode: full, apk, or lint' >&2; exit 1 ;;
esac
case "$abi" in
  x86_64) target=x86_64 ;;
  arm64-v8a) target=aarch64 ;;
  armeabi-v7a) target=arm-linux-androideabi ;;
  *) echo 'Unsupported ABI'; exit 1 ;;
esac
identity_args=()
media_args=()
if [[ -n "$upgrade_version" ]]; then
  [[ "$upgrade_version" =~ ^[1-9][0-9]{0,8}$ && "$abi" == x86_64 && "$mode" == apk ]]
  identity_args=(--upgrade-version "$upgrade_version")
  media_args=(--production)
fi
source_dir="$RUNNER_TEMP/shiva-fenix-preview"
revision=33d569888c777e03a147c8318550602589eca55d
tag=FIREFOX_161_0_1_RELEASE
free_kb="$(df -Pk "$RUNNER_TEMP" | awk 'NR==2 {print $4}')"
((free_kb >= 30*1024*1024)) || { echo 'Need >=30 GiB free disk space'; exit 1; }
bash "$repo/experiments/fenix-preview/prepare-source.sh"
test "$(git -C "$source_dir" rev-parse HEAD)" = "$revision"
cd "$source_dir"
python3 "$repo/experiments/fenix-preview/patch-preview.py" "$source_dir" "$repo/app/src/main/res/drawable/shiva_mark.xml" "${identity_args[@]}"
python3 "$repo/experiments/fenix-integration/patch-integration.py" "$source_dir"
python3 "$repo/experiments/fenix-media/patch-media.py" "$source_dir" "${media_args[@]}"
python3 "$repo/tools/fetch-ad-filters.py" "$source_dir/mobile/android/fenix/app/src/main/assets/shiva-filters"
python3 "$repo/experiments/fenix-local-media/patch-local-media.py" "$source_dir"
python3 "$repo/experiments/fenix-image-search/patch-image-search.py" "$source_dir"
python3 "$repo/experiments/fenix-download-retry/patch-retry.py" "$source_dir"
python3 "$repo/experiments/fenix-local-export/patch-export.py" "$source_dir"
bash "$repo/tools/fetch-youtube-engine.sh"
export SHIVA_VIDEO_MAVEN="$RUNNER_TEMP/shiva-video-maven"
bash "$repo/experiments/fenix-streams/fetch-engine-deps.sh" "$SHIVA_VIDEO_MAVEN"
python3 "$repo/experiments/fenix-streams/patch-streams.py" "$source_dir"
git diff --check
./mach --no-interactive bootstrap --application-choice=mobile_android_artifact_mode --no-agentic-tools
# Mozilla's artifact-mode target switches the native engine ABI.
test -f mozconfig
if [[ "$target" != x86_64 ]]; then printf '\nac_add_options --target=%s\n' "$target" >> mozconfig; fi
export ANDROID_HOME="$HOME/.mozbuild/android-sdk-linux"
java_bin="$(find "$HOME/.mozbuild/jdk" -type f -path '*/bin/javac' -print -quit)"
test -n "$java_bin"
export JAVA_HOME="$(dirname "$(dirname "$java_bin")")"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
bash "$repo/experiments/fenix-local-export/build-mp3.sh" "$source_dir" "$abi"
run_mozilla() {
  local log status delay central_mirror=0
  log="$(mktemp "$RUNNER_TEMP/fenix-gradle.XXXXXX")"
  for delay in 60 120 0; do
    if SHIVA_USE_CENTRAL_MIRROR="$central_mirror" ./mach "$@" 2>&1 | tee "$log"; then
      rm -f "$log"
      return 0
    else
      status=$?
    fi
    if ((delay == 0)) ||
       ! grep -Fq 'Received status code 429 from server: Too Many Requests' "$log" ||
       ! grep -Eq 'https://(repo\.maven\.apache\.org|repo1\.maven\.org|maven-central\.storage-download\.googleapis\.com)/maven2/' "$log"; then
      break
    fi
    central_mirror=1
    echo "Maven Central rate-limited a dependency request. Retrying through its Google mirror after $delay seconds."
    sleep "$delay"
  done
  rm -f "$log"
  return "$status"
}

# The upstream build generates GeckoView Java sources as well as native
# packages. Lint and release assembly both consume that generated source.
run_mozilla build
# Use the release variant. The non-debug optimization switch is preview-only.
gradle_flags=(-PdisableDebugSigning)
if [[ -z "$upgrade_version" ]]; then gradle_flags+=(-PdisableOptimization); fi
case "$mode" in
  lint)
    run_mozilla gradle fenix:lintVitalRelease --max-workers=2 "${gradle_flags[@]}"
    exit 0
    ;;
  apk)
    # The x86_64 workflow requires a separate lint job on the same commit.
    gradle_flags+=(-x :fenix:lintVitalRelease)
    ;;
esac
run_mozilla gradle fenix:assembleRelease "${gradle_flags[@]}"
outputs="$source_dir/objdir-frontend/gradle/build/mobile/android/fenix/app/outputs/apk/release"
find "$outputs" -type f -name '*.apk' -print
mapfile -t apks < <(find "$outputs" -type f -name "*$abi*.apk")
[[ "${#apks[@]}" == 1 ]] || { echo 'Expected one matching release APK'; exit 1; }
apksigner="$(find "$ANDROID_HOME/build-tools" -type f -name apksigner | sort -V | tail -1)"
test -x "$apksigner"
tools_dir="$(dirname "$apksigner")"
if [[ -n "$upgrade_version" ]]; then
  work="$RUNNER_TEMP/shiva-fenix-upgrade"
  mkdir -p "$work"
  apk="$work/unsigned-aligned.apk"
  "$tools_dir/zipalign" -P 16 -f 4 "${apks[0]}" "$apk"
  "$tools_dir/aapt" dump badging "$apk" > "$work/badging.txt"
  "$tools_dir/aapt" dump xmltree "$apk" AndroidManifest.xml > "$work/manifest.txt"
  python3 "$repo/experiments/fenix-preview/verify-apk.py" "$apk" "$work/badging.txt" "$work/manifest.txt" "$abi" "$upgrade_version"
  exit 0
fi
# A one-time preview signing identity. No production key or user secret is used.
# The private key is destroyed; future previews are separate clean installations.
work="$RUNNER_TEMP/shiva-preview-output"
mkdir -p "$work"
secret_dir="$(mktemp -d "$RUNNER_TEMP/shiva-preview-key.XXXXXX")"
trap 'rm -rf "$secret_dir"' EXIT
umask 077
export SHIVA_PREVIEW_PASSWORD="$(openssl rand -hex 32)"
echo "::add-mask::$SHIVA_PREVIEW_PASSWORD"
keytool -genkeypair -alias shiva-preview -keystore "$secret_dir/preview.p12" -storetype PKCS12 -storepass:env SHIVA_PREVIEW_PASSWORD -keypass:env SHIVA_PREVIEW_PASSWORD -dname 'CN=SHIVA Browser Preview' -keyalg RSA -keysize 3072 -validity 365 -noprompt
"$tools_dir/zipalign" -P 16 -f 4 "${apks[0]}" "$secret_dir/aligned.apk"
apk="$work/SHIVA-Browser-Preview-$abi.apk"
"$apksigner" sign --ks "$secret_dir/preview.p12" --ks-key-alias shiva-preview --ks-pass env:SHIVA_PREVIEW_PASSWORD --key-pass env:SHIVA_PREVIEW_PASSWORD --out "$apk" "$secret_dir/aligned.apk"
"$apksigner" verify --verbose --print-certs "$apk" | tee "$work/signature.txt"
grep -F 'CN=SHIVA Browser Preview' "$work/signature.txt"
"$tools_dir/zipalign" -c -P 16 4 "$apk"
"$tools_dir/aapt" dump badging "$apk" > "$work/badging.txt"
"$tools_dir/aapt" dump xmltree "$apk" AndroidManifest.xml > "$work/manifest.txt"
python3 "$repo/experiments/fenix-preview/verify-apk.py" "$apk" "$work/badging.txt" "$work/manifest.txt" "$abi"
if [[ "$abi" == x86_64 ]]; then
  bash "$repo/experiments/fenix-integration/build-fixture.sh" "$tools_dir" "$secret_dir" "$work"
  (cd "$work" && sha256sum "$(basename "$apk")" SHIVA-Migration-Emulator-Fixture.apk > SHA256SUMS)
else
  (cd "$work" && sha256sum "$(basename "$apk")" > SHA256SUMS)
fi
cat > "$work/SOURCE-NOTICE.txt" <<NOTICE
SHIVA Browser Preview — authentication validation only; not a production release.
Upstream Mozilla Fenix/Firefox source (MPL-2.0 and upstream component licenses):
https://github.com/mozilla-firefox/firefox/tree/$revision
Tag: $tag
SHIVA source modifications and reproducible build instructions:
https://github.com/bogzeanuionutcosmin-ship-it/AndiCarpet-Android/tree/${GITHUB_SHA:-$(git -C "$repo" rev-parse HEAD)}/experiments/fenix-preview
The preview is independently named and is not an official Mozilla product.
Standard upstream browser service and license notices remain in the source/application.
Includes regular-tab/bookmark metadata import, guarded updater and UI lock, direct-source resolution menu, and local catalog/player.
The local gallery imports app-owned completed downloads and includes the existing Media3 video edits and pinned Shine MP3 encoder. No production browsing data, cookie transfer, or protected gallery migration is included.
Shine (pinned source 1fbbe00843feece1166cc06b6599b91c5401edfa): https://github.com/toots/shine ; license included in assets/SHINE_LICENSE.txt. SHIVA JNI source and reproducible build instructions are in app/src/main/cpp and experiments/fenix-local-export.
The source for the native SHIVA integration is at experiments/fenix-integration in the same commit.
NOTICE
cat "$work/SHA256SUMS"
