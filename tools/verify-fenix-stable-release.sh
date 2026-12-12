#!/usr/bin/env bash
# Full native stable-release gate. A successful result does not publish an APK.
set -euo pipefail
repo="$(cd "$(dirname "$0")/.." && pwd)"
candidate="$(realpath "$1")"
version="$2"
previous="$(realpath -m "$3")"
[[ "$version" =~ ^[1-9][0-9]{0,8}$ ]] && ((version > 1078))
[[ "$candidate" != "$previous" ]]
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
cd "$work"
# Preserve the existing stable feed, SHA-256, certificate, version and ABI checks.
bash "$repo/tools/verify-shiva-release.sh" "$candidate" "$version" "$previous" release
aapt="${ANDROID_HOME:?Android SDK required}/build-tools/35.0.0/aapt"
"$aapt" dump badging "$candidate" > "$work/badging.txt"
"$aapt" dump xmltree "$candidate" AndroidManifest.xml > "$work/manifest.txt"
python3 "$repo/tools/verify-fenix-universal.py" "$previous" "$candidate" "$work/badging.txt" "$work/manifest.txt" "$version"
