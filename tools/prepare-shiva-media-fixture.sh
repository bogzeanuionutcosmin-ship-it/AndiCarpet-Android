#!/usr/bin/env bash
# Synthetic authorized MP4/HLS fixture. The disposable TLS key stays on the runner.
set -euo pipefail

output="${1:?fixture output directory required}"
mkdir -p "$output"
openssl req -x509 -newkey rsa:2048 -nodes -days 1 -sha256 -subj '/CN=SHIVA Android media fixture' \
    -addext 'subjectAltName=IP:127.0.0.1' -keyout "$output/key.pem" -out "$output/leaf.pem" 2>/dev/null
ffmpeg -v error -y -f lavfi -i testsrc2=size=480x270:rate=24 -f lavfi -i sine=frequency=440:sample_rate=48000 \
    -t 2 -c:v libx264 -pix_fmt yuv420p -g 24 -keyint_min 24 -sc_threshold 0 -threads 2 \
    -c:a aac -movflags +faststart "$output/fixture.mp4"
(
    cd "$output"
    ffmpeg -v error -y -i fixture.mp4 -c copy -metadata title='SHIVA restart fixture' -movflags +faststart restart.mp4
    ffmpeg -v error -y -i fixture.mp4 -c copy -hls_time 1 -hls_segment_type fmp4 \
        -hls_list_size 0 -hls_segment_filename 'segment%d.m4s' fixture.m3u8
    test -s segment0.m4s
    test -s segment1.m4s
    test ! -e segment2.m4s
    cat init.mp4 segment0.m4s segment1.m4s > expected-hls.mp4
    ffprobe -v error -show_entries stream=codec_type -of csv=p=0 expected-hls.mp4 | grep -Fx video
    ffprobe -v error -show_entries stream=codec_type -of csv=p=0 expected-hls.mp4 | grep -Fx audio
)
