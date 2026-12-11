#!/usr/bin/env bash
# Build the existing pinned Shine JNI source for exactly the requested browser ABI.
set -euo pipefail
repo="$(cd "$(dirname "$0")/../.." && pwd)"
fenix="${1:?expected source root}"
abi="${2:?expected ABI}"
case "$abi" in
  x86_64) triple=x86_64-linux-android ;;
  arm64-v8a) triple=aarch64-linux-android ;;
  armeabi-v7a) triple=armv7a-linux-androideabi ;;
  *) echo 'Unsupported ABI'; exit 1 ;;
esac
ndk_version=27.2.12479018
ndk="$ANDROID_HOME/ndk/$ndk_version"
if [[ ! -x "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/${triple}29-clang" ]]; then
  manager="$(find "$ANDROID_HOME/cmdline-tools" -type f -name sdkmanager | sort -V | tail -1)"
  test -x "$manager"
  "$manager" --sdk_root="$ANDROID_HOME" --install "ndk;$ndk_version"
fi
toolchain="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
clang="$toolchain/${triple}29-clang"
test -x "$clang"
bash "$repo/tools/fetch-shine.sh"
cpp="$repo/app/src/main/cpp"
shine="$cpp/shine/src/lib"
test -f "$shine/shine.h"
main="$fenix/mobile/android/fenix/app/src/main"
dest="$main/jniLibs/$abi"
mkdir -p "$dest" "$main/assets"
"$clang" -std=c11 -O2 -shared -fPIC -fsigned-char -fwrapv -DSHINE_NO_ENVIRONMENT \
  -I "$shine" "$cpp/mp3_jni.c" "$shine"/*.c -lm -Wl,--no-undefined -Wl,-z,max-page-size=16384 \
  -o "$dest/libshiva_mp3.so"
"$toolchain/llvm-readelf" -h -l "$dest/libshiva_mp3.so"
"$toolchain/llvm-nm" -D "$dest/libshiva_mp3.so" | grep -F 'Java_org_shiva_video_Mp3Export_encode'
cp "$repo/app/src/main/assets/SHINE_LICENSE.txt" "$main/assets/SHINE_LICENSE.txt"
