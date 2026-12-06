#!/usr/bin/env bash
set -euo pipefail
out="${1:-$(dirname "$0")/generated}"
mkdir -p "$out"
ffmpeg -hide_banner -loglevel error -y -f lavfi -i color=c=blue:s=854x480:r=2:d=1 -c:v libx264 -preset ultrafast -pix_fmt yuv420p -movflags +faststart "$out/video-480.mp4"
ffmpeg -hide_banner -loglevel error -y -f lavfi -i color=c=blue:s=3840x2160:r=2:d=1 -c:v libx264 -preset ultrafast -pix_fmt yuv420p -movflags +faststart "$out/video-2160.mp4"
