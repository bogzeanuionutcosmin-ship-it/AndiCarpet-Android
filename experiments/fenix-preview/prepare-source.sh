#!/usr/bin/env bash
# Cache only the public pinned upstream Git objects; never a patched checkout or signing data.
set -euo pipefail

materialize_source() {
  local destination="$1" repository="$2" revision="$3" tag="$4"
  if [[ -d "$destination/.git" ]]; then
    # The cache contains .git only. Recreate tracked files from the exact pinned
    # revision, rather than trusting a cached worktree, and check its origin.
    [[ "$(git -C "$destination" remote get-url origin)" == "$repository" ]]
    [[ "$(git -C "$destination" rev-parse HEAD)" == "$revision" ]]
    git -C "$destination" reset --hard "$revision"
    echo "Restored pinned public Firefox source from Git object cache."
  else
    git clone --depth 30 --filter=blob:none --single-branch --branch "$tag" "$repository" "$destination"
  fi
  [[ "$(git -C "$destination" rev-parse HEAD)" == "$revision" ]]
  [[ "$(git -C "$destination" rev-parse "$tag^{commit}")" == "$revision" ]]
  git -C "$destination" diff --quiet HEAD --
  git -C "$destination" diff --cached --quiet HEAD --
}

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
  materialize_source "${RUNNER_TEMP:?runner temp required}/shiva-fenix-preview" \
    https://github.com/mozilla-firefox/firefox.git \
    33d569888c777e03a147c8318550602589eca55d \
    FIREFOX_161_0_1_RELEASE
fi
