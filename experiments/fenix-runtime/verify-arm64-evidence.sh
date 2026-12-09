#!/usr/bin/env bash
# The ARM64 build may use an existing, exactly matching signed x86_64 APK
# only after both source lint and a real complete emulator retest succeeded.
set -euo pipefail
proof=experiments/fenix-runtime/arm64-evidence.json
build_run="$(jq -er '.build_run | numbers' "$proof")"
runtime_run="$(jq -er '.runtime_run | numbers' "$proof")"
artifact_id="$(jq -er '.artifact_id | numbers' "$proof")"
archive_digest="$(jq -er '.archive_digest | select(test("^sha256:[0-9a-f]{64}$"))' "$proof")"
for id in "$build_run" "$runtime_run" "$artifact_id"; do
  [[ "$id" =~ ^[1-9][0-9]+$ ]]
done
api() { gh api "repos/$GITHUB_REPOSITORY/$1"; }
build="$(api "actions/runs/$build_run")"
runtime="$(api "actions/runs/$runtime_run")"
# Reject wrong workflow, branch, repository, status, or non-ancestor commits.
run_matches() {
  jq -e --arg repo "$GITHUB_REPOSITORY" --argjson workflow "$2" --argjson run_id "$3" '
    .id == $run_id and .workflow_id == $workflow and
    .head_branch == "main" and .head_repository.full_name == $repo and
    .status == "completed" and (.head_sha | test("^[0-9a-f]{40}$"))
  ' <<< "$1" >/dev/null
}
run_matches "$build" 443211324 "$build_run"
run_matches "$runtime" 443829085 "$runtime_run"
test "$(jq -r '.conclusion' <<< "$runtime")" = success
build_sha="$(jq -r '.head_sha' <<< "$build")"
runtime_sha="$(jq -r '.head_sha' <<< "$runtime")"
git merge-base --is-ancestor "$build_sha" "$runtime_sha"
git merge-base --is-ancestor "$runtime_sha" "$GITHUB_SHA"
# Only the already-permitted runtime helper/test/doc changes may differ from
# the signed build. The evidence kickoff itself may not alter app/test code.
changed="$(mktemp)"
trap 'rm -f "$changed"' EXIT
git diff --name-only -z "$build_sha" "$runtime_sha" > "$changed"
while IFS= read -r -d '' path; do
  case "$path" in
    .github/workflows/fenix-runtime-retest.yml|SHIVA.md|experiments/fenix-runtime/android-test.py|experiments/fenix-runtime/test-android-test.py) ;;
    *) echo "Refusing incompatible retained APK: $path"; exit 1 ;;
  esac
done < "$changed"
git diff --name-only -z "$runtime_sha" "$GITHUB_SHA" > "$changed"
while IFS= read -r -d '' path; do
  case "$path" in
    .github/workflows/fenix-arm64.yml|SHIVA.md|experiments/fenix-runtime/arm64-evidence.json|experiments/fenix-runtime/verify-arm64-evidence.sh) ;;
    *) echo "Refusing stale runtime evidence after change: $path"; exit 1 ;;
  esac
done < "$changed"

build_jobs="$(api "actions/runs/$build_run/jobs?per_page=100")"
for name in prepare-public-source build-emulator-apk lint-release; do
  jq -e --arg name "$name" '
    [.jobs[] | select(.name == $name)] |
    length == 1 and .[0].status == "completed" and .[0].conclusion == "success"
  ' <<< "$build_jobs" >/dev/null
done
runtime_jobs="$(api "actions/runs/$runtime_run/jobs?per_page=100")"
job="$(jq -ec '
  [.jobs[] | select(.name == "emulator")] |
  select(length == 1) | .[0] |
  select(.status == "completed" and .conclusion == "success")
' <<< "$runtime_jobs")"
# A deferred or skipped retest must never count as a real emulator pass.
for step in 'Require exact retained build and test-only changes' 'Check exact transferred APK digest' 'Run all native Android assertions on the exact retained APK'; do
  jq -e --arg step "$step" '
    [.steps[] | select(.name == $step)] |
    length == 1 and .[0].status == "completed" and .[0].conclusion == "success"
  ' <<< "$job" >/dev/null
done
job_id="$(jq -er '.id | numbers' <<< "$job")"
# GitHub CLI rejects ANSI-formatted job logs by default. Capture only the
# exact plain ASCII evidence line; never print or execute raw log content.
logs="$(gh api --allow-escape-sequences "repos/$GITHUB_REPOSITORY/actions/jobs/$job_id/logs")"
# Trust only the actual emitted selection line, not the echoed shell source.
mapfile -t selections < <(printf '%s\n' "$logs" | grep -E '^([0-9T:.-]+Z )?Eligible retained APK: run [1-9][0-9]+ at [0-9a-f]{40}$' || true)
test "${#selections[@]}" = 1
[[ "${selections[0]}" == *"Eligible retained APK: run $build_run at $build_sha" ]]
artifacts="$(api "actions/runs/$build_run/artifacts?per_page=100")"
artifact="$(jq -ec --argjson aid "$artifact_id" '[.artifacts[] | select(.id == $aid)] | select(length == 1) | .[0]' <<< "$artifacts")"
jq -e --argjson aid "$artifact_id" --argjson bid "$build_run" --arg sha "$build_sha" --arg digest "$archive_digest" '
  .id == $aid and .name == "SHIVA-Preview-x86_64-emulator-only" and
  .digest == $digest and .expired == false and
  .workflow_run.id == $bid and .workflow_run.head_sha == $sha and .workflow_run.head_branch == "main"
' <<< "$artifact" >/dev/null
printf 'validated_sha=%s\n' "$runtime_sha" >> "$GITHUB_OUTPUT"
echo "Verified signed x86_64 run $build_run, release lint, artifact $artifact_id and real emulator retest $runtime_run at $runtime_sha"
