#!/usr/bin/env bash
# Materialize the exact Maven Central release in the runner's local repository.
set -euo pipefail
repo="${1:?local Maven directory required}"
group=io/github/junkfood02/youtubedl-android
version=0.18.1
download() {
  local module="$1" ext="$2" expected="$3" base file
  local relative="$group/$module/$version/$module-$version.$ext"
  file="$repo/$relative"
  mkdir -p "$(dirname "$file")"
  if [[ -f "$file" ]] && printf '%s  %s\n' "$expected" "$file" | sha256sum --status -c -; then
    return
  fi
  for base in https://maven-central.storage-download.googleapis.com/maven2 https://repo.maven.apache.org/maven2 https://repo1.maven.org/maven2; do
    if curl --fail --silent --show-error --location --proto '=https' --proto-redir '=https' \
      --connect-timeout 15 --max-time 120 "$base/$relative" -o "$file.part"; then
      if printf '%s  %s\n' "$expected" "$file.part" | sha256sum -c -; then
        mv "$file.part" "$file"
        return
      fi
      rm -f "$file.part"
      return 1
    fi
  done
  rm -f "$file.part"
  return 1
}
download library pom 98f5eb540b7ec22ddd73373a7e87149d0c490e0790cfeeb0343285a643d64690
download library module 3e8ad9aa05cd197bc7ad038c235055b11b2dad74cbb1b4ecc99fbc82a0ff0c9f
download library aar 579b5fb480892b1abc2b218c2089699d52759cc8d7ba256bf876453f0365faef
download common pom de96f5a108c493e464d0e3fe7a73ae21a10d71f98f49024e043650bf22381b78
download common module 6e1cd6c75a8f416cbcf1ee36443fc4a7df542a09a56ab51d2220d0a639aa28fe
download common aar e0c0530bdbdf203e1598e900085d3582e27360731872872f3a67f23a9b24c0b5
