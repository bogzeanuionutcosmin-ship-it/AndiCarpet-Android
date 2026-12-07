#!/usr/bin/env bash
# Test the production helper with a disposable local repository and cache-only restore.
set -euo pipefail
source "$(dirname "$0")/prepare-source.sh"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
git init -q "$work/upstream"
git -C "$work/upstream" config user.name "SHIVA fixture"
git -C "$work/upstream" config user.email "fixture@example.invalid"
printf 'pinned source\n' > "$work/upstream/source.txt"
git -C "$work/upstream" add .
git -C "$work/upstream" commit -qm fixture
git -C "$work/upstream" tag fixture-release
revision="$(git -C "$work/upstream" rev-parse HEAD)"
repository="file://$work/upstream"
materialize_source "$work/first" "$repository" "$revision" fixture-release
mkdir "$work/restored"
cp -a "$work/first/.git" "$work/restored/.git"
test ! -e "$work/restored/source.txt"
materialize_source "$work/restored" "$repository" "$revision" fixture-release
cmp "$work/first/source.txt" "$work/restored/source.txt"
# A cached, modified worktree must not replace the pinned upstream contents.
printf 'modified\n' > "$work/restored/source.txt"
materialize_source "$work/restored" "$repository" "$revision" fixture-release
cmp "$work/first/source.txt" "$work/restored/source.txt"
# Reject unexpected cache origin and wrong revision in an independent shell.
git -C "$work/restored" remote set-url origin file:///wrong-origin
if bash -e -c 'source "$1"; materialize_source "$2" "$3" "$4" fixture-release' _ "$(dirname "$0")/prepare-source.sh" "$work/restored" "$repository" "$revision"; then
  echo 'Unexpected cache origin accepted' >&2; exit 1
fi
git -C "$work/restored" remote set-url origin "$repository"
if bash -e -c 'source "$1"; materialize_source "$2" "$3" "$4" fixture-release' _ "$(dirname "$0")/prepare-source.sh" "$work/restored" "$repository" 0000000000000000000000000000000000000000; then
  echo 'Wrong revision accepted' >&2; exit 1
fi
echo 'PASS: fresh clone, cache-only checkout, pinned source restoration, invalid origin/revision rejected.'
