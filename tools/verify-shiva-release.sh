#!/usr/bin/env bash
# Verify the candidate against the actual APK offered by the stable update feed.
set -euo pipefail

candidate="${1:?candidate APK required}"
version="${2:?candidate Android version code required}"
previous="${3:?output path for previous stable APK required}"
mode="${4:-release}"
case "$mode" in
    release) test_abi='' ;;
    x86_64-upgrade-test) test_abi=x86_64 ;;
    arm64-upgrade-test) test_abi=arm64-v8a ;;
    *) exit 1 ;;
esac
owner_repo='bogzeanuionutcosmin-ship-it/AndiCarpet-Android'
package='org.shiva.video'
apk_name='SHIVA-Video-Downloader.apk'
# Verified from the original APK published as shiva-stable-1043 with Android apksig.
stable_certificate='101d9a3407f7a1e089b0f4d3edfdd01e934fb8e681b75f152edc4966614fe8b8'
asset_base="https://github.com/$owner_repo/releases/download/"
build_tools="${ANDROID_HOME:?Android SDK required}/build-tools/35.0.0"

[[ "$version" =~ ^[1-9][0-9]{0,8}$ ]]
releases="$(gh api --paginate "repos/$owner_repo/releases?per_page=100")"
baseline="$(jq -esc --arg asset "$apk_name" --arg base "$asset_base" '
    [ .[][] | select(.draft == false and .prerelease == false)
      | .tag_name as $tag | select($tag | test("^shiva-stable-[1-9][0-9]{0,8}$"))
      | .assets[] | select(.name == $asset and .browser_download_url == ($base + $tag + "/" + $asset))
      | {tag: $tag, version: ($tag | ltrimstr("shiva-stable-") | tonumber), url: .browser_download_url, digest}
    ] | max_by(.version) // error("No previous stable APK in update feed")
' <<< "$releases")"
prev_version="$(jq -er '.version' <<< "$baseline")"
tag="$(jq -er '.tag' <<< "$baseline")"
url="$(jq -er '.url' <<< "$baseline")"
digest="$(jq -er '.digest | select(test("^sha256:[0-9a-f]{64}$")) | ltrimstr("sha256:")' <<< "$baseline")"
((version > prev_version)) || { echo "Android version code must increase beyond $prev_version"; exit 1; }

curl --fail --silent --show-error --location --retry 2 --max-time 240 \
    --proto '=https' --proto-redir '=https' "$url" -o "$previous"
printf '%s  %s\n' "$digest" "$previous" | sha256sum --strict -c -

signer() {
    local report
    report="$("$build_tools/apksigner" verify --verbose --print-certs "$1")" || return
    sed -nE 's/^Signer #[[:digit:]]+ certificate SHA-256 digest: ([[:xdigit:]]{64})$/\1/p' <<< "$report"
}

assert_identity() {
    local report
    report="$("$build_tools/aapt" dump badging "$1")" || return
    grep -F "package: name='$package' versionCode='$2' " <<< "$report" >/dev/null
}

assert_identity "$previous" "$prev_version"
assert_identity "$candidate" "$version"
previous_signer="$(signer "$previous")"
candidate_signer="$(signer "$candidate")"
[[ "$previous_signer" == "$stable_certificate" && "$candidate_signer" == "$stable_certificate" ]] || {
    echo 'Stable signing certificate differs from the installed update baseline.'
    exit 1
}
badging="$("$build_tools/aapt" dump badging "$candidate")"
if grep -Fx 'application-debuggable' <<< "$badging"; then
    echo 'Stable APK is debuggable.'
    exit 1
fi
native_abis() {
    unzip -Z1 "$1" | awk -F / '$1 == "lib" && NF == 3 && $3 ~ /\.so$/ { print $2 }' | LC_ALL=C sort -u
}
previous_abis="$(native_abis "$previous")"
candidate_abis="$(native_abis "$candidate")"
[[ -n "$previous_abis" && -n "$candidate_abis" ]] || {
    echo 'Could not verify native ABI support in both APKs.'
    exit 1
}
missing_abis="$(LC_ALL=C comm -23 <(printf '%s\n' "$previous_abis") <(printf '%s\n' "$candidate_abis"))"
if [[ -n "$test_abi" ]]; then
    test "$candidate_abis" = "$test_abi"
    libraries="$(unzip -Z1 "$candidate")"
    grep -Fx "lib/$test_abi/libxul.so" <<< "$libraries" >/dev/null
    grep -Fx "lib/$test_abi/libshiva_mp3.so" <<< "$libraries" >/dev/null
elif [[ -n "$missing_abis" ]]; then
    printf 'Candidate drops native architectures used by existing installations:\n%s\n' "$missing_abis"
    exit 1
fi
if [[ "$mode" == release ]]; then
    unzip -Z1 "$candidate" | grep -Fx 'lib/arm64-v8a/libshiva_mp3.so' >/dev/null
fi
sha256sum "$candidate" > SHA256SUMS
printf 'tag=%s\napk=%s\n' "$tag" "$previous" >> "${GITHUB_OUTPUT:?GitHub Actions output required}"
