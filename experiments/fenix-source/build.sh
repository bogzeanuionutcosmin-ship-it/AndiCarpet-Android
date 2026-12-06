#!/usr/bin/env bash
# Independent source build on a disposable standard Linux GitHub Actions runner.
# Intentionally produces only an unsigned-for-release, debug-signed lab APK.
set -euo pipefail
repo="$(cd "$(dirname "$0")/../.." && pwd)"
source_dir="$RUNNER_TEMP/shiva-fenix-source"
revision=9c70d5d48c866afc2e581d6b7ff6de98a1371d99
tag=FIREFOX_161_0_RELEASE
# Mozilla's documented Linux build prerequisite is >=30 GB. Do not attempt on a
# smaller disk and do not silently substitute a downloaded/repacked Firefox APK.
free_kb="$(df -Pk "$RUNNER_TEMP" | awk 'NR==2 {print $4}')"
if ((free_kb < 30*1024*1024)); then
  echo "Insufficient disk space for upstream source build: ${free_kb} KiB; need 30 GiB."
  exit 1
fi
git clone --depth 30 --filter=blob:none --single-branch --branch "$tag" https://github.com/mozilla-firefox/firefox.git "$source_dir"
test "$(git -C "$source_dir" rev-parse HEAD)" = "$revision"
cd "$source_dir"
python3 "$repo/experiments/fenix-source/patch-source.py" "$source_dir" "$repo/app/src/main/res/drawable/shiva_mark.xml"
git diff --check
# Bootstrap the official Android artifact build toolchain. Do not install any
# agentic coding tools. Configure only this disposable runner, no user device.
./mach --no-interactive bootstrap --application-choice=mobile_android_artifact_mode --no-agentic-tools
# Bootstrap may generate an untracked mozconfig, which is not an upstream source change.
# mach's documented artifact mode downloads prebuilt native code; do not change it.
export ANDROID_HOME="$HOME/.mozbuild/android-sdk-linux"
java_bin="$(find "$HOME/.mozbuild/jdk" -type f -path '*/bin/javac' -print -quit)"
test -n "$java_bin"
export JAVA_HOME="$(dirname "$(dirname "$java_bin")")"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
./mach build
./mach gradle fenix:assembleDebug
outputs="$source_dir/objdir-frontend/gradle/build/mobile/android/fenix/app/outputs/apk/debug"
find "$outputs" -type f -name '*.apk' -print
mapfile -t apks < <(find "$outputs" -type f -name '*x86_64*.apk')
if [[ "${#apks[@]}" != 1 ]]; then echo "Expected a single x86_64 debug APK"; exit 1; fi
cp "${apks[0]}" "$RUNNER_TEMP/shiva-browser-lab.apk"
sha256sum "$RUNNER_TEMP/shiva-browser-lab.apk"
