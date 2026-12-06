#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
dest=app/src/main/res/raw/shiva_ytdlp
mkdir -p "$(dirname "$dest")"
tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT
curl --fail --location --retry 3 --connect-timeout 20 --max-time 120 \
  https://github.com/yt-dlp/yt-dlp/releases/download/2026.12.06/yt-dlp -o "$tmp"
printf '%s  %s\n' '72dc239eb5d7706361f166198753981d5353ef2d44672d0a5034a57ce595b26d' "$tmp" | sha256sum --check
test "$(python3 "$tmp" --version)" = "2026.12.06"
mv "$tmp" "$dest"
