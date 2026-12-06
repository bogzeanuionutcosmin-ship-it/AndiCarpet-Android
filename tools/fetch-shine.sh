#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
SHA=1fbbe00843feece1166cc06b6599b91c5401edfa
DEST=app/src/main/cpp/shine
if [ ! -d "$DEST/.git" ]; then
  mkdir -p "$DEST"
  git -C "$DEST" init -q
  git -C "$DEST" remote add origin https://github.com/toots/shine.git
fi
git -C "$DEST" fetch --depth 1 origin "$SHA"
git -C "$DEST" checkout --detach "$SHA"
test "$(git -C "$DEST" rev-parse HEAD)" = "$SHA"
cp "$DEST/COPYING" app/src/main/assets/SHINE_LICENSE.txt
