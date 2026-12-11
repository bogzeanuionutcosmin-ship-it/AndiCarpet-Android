#!/usr/bin/env bash
# Disposable emulator only. Never run this script against a user's phone.
set -euo pipefail
test -e /dev/kvm
sudo chmod a+rw /dev/kvm
export ANDROID_USER_HOME="$RUNNER_TEMP/fenix-android"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
export ANDROID_SERIAL=emulator-5554
mkdir -p "$ANDROID_AVD_HOME"
work="$RUNNER_TEMP/fenix-runtime"
package="${SHIVA_FENIX_PROBE_PACKAGE:-org.mozilla.firefox}"
case "$package" in
  org.mozilla.firefox|org.shiva.video.browserprobe|org.shiva.video.browserpreview) ;;
  *) echo "Unsupported disposable test browser"; exit 1 ;;
esac
mkdir -p "$work"
emulator_bin="$ANDROID_HOME/emulator/emulator"
echo no | timeout --kill-after=5s 60s avdmanager create avd --force --name shiva-fenix --path "$ANDROID_AVD_HOME/shiva-fenix.avd" --package 'system-images;android-35;google_apis;x86_64'
timeout --kill-after=3s 15s "$emulator_bin" -list-avds | grep -Fx shiva-fenix
adb start-server
"$emulator_bin" -avd shiva-fenix -port 5554 -accel on -no-window -no-snapshot -no-audio -gpu swiftshader_indirect -no-boot-anim > "$work/emulator.log" 2>&1 &
emulator_pid=$!
server_pid=''
cleanup() {
  local rc=$?
  if [[ "$rc" != 0 ]]; then
    cat "$work/events.jsonl" 2>/dev/null || true
    cat "$work/failure-ui.xml" 2>/dev/null || true
    tail -100 "$work/emulator.log" || true
  fi
  if [[ -n "$server_pid" ]]; then kill "$server_pid" 2>/dev/null || true; fi
  timeout --kill-after=3s 10s adb emu kill || true
  kill "$emulator_pid" 2>/dev/null || true
}
trap cleanup EXIT
deadline=$((SECONDS+300))
while [[ "$(timeout 5s adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" != 1 ]]; do
  kill -0 "$emulator_pid" || { echo 'Emulator exited'; exit 1; }
  ((SECONDS<deadline)) || { echo 'Emulator boot timed out'; exit 1; }
  sleep 3
done
adb shell input keyevent 82
# APK downloaded from exact Mozilla release archive URL; verify APK integrity
# and record its digest/certificate. No re-signing or release from this job.
version=161.0
url="https://archive.mozilla.org/pub/fenix/releases/$version/android/fenix-$version-android-x86_64/fenix-$version.multi.android-x86_64.apk"
if [[ -n "${SHIVA_FENIX_PROBE_APK:-}" ]]; then
  [[ "$package" == org.shiva.video.browserprobe || "$package" == org.shiva.video.browserpreview ]]
  cp "$SHIVA_FENIX_PROBE_APK" "$work/firefox.apk"
else
  test "$package" = org.mozilla.firefox
  curl --fail --silent --show-error --retry 3 --max-time 240 --proto '=https' "$url" -o "$work/firefox.apk"
fi
sha256sum "$work/firefox.apk"
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --verbose --print-certs "$work/firefox.apk"
"$ANDROID_HOME/build-tools/35.0.0/aapt" dump badging "$work/firefox.apk" > "$work/badging.txt"
grep -m1 "package: name='$package'" "$work/badging.txt"
timeout --kill-after=5s 180s adb install "$work/firefox.apk"
# Empty fixture-only emulator profile. No actual user accounts or cookies.
adb shell pm clear "$package" | grep -Fx Success
fixture_instrument() {
  local phase="$1"
  timeout --kill-after=5s 120s adb shell am instrument -w -e phase "$phase" org.shiva.video.migrationfixture/org.shiva.video.migrationfixture.FixtureInstrumentation | tee "$work/migration-$phase.log"
  grep -F "PASS: SHIVA migration fixture $phase" "$work/migration-$phase.log"
}
if [[ -n "${SHIVA_FENIX_MIGRATION_TEST_APK:-}" ]]; then
  test "$package" = org.shiva.video.browserpreview
  timeout --kill-after=5s 120s adb install "$SHIVA_FENIX_MIGRATION_TEST_APK"
  fixture_instrument seed
fi
bash experiments/firefox-addon/generate-fixture.sh "$work/media"
if [[ -n "${SHIVA_FENIX_MIGRATION_TEST_APK:-}" ]]; then
  bash tools/prepare-shiva-media-fixture.sh "$work/media/streams"
fi
: > "$work/events.jsonl"
node experiments/fenix-runtime/fixture.cjs "$work/media" "$work/events.jsonl" > "$work/fixture.log" 2>&1 &
server_pid=$!
for _ in {1..20}; do
  if grep -Fq 'Fenix fixture ready' "$work/fixture.log"; then break; fi
  sleep 1
done
grep -Fq 'Fenix fixture ready' "$work/fixture.log"
adb reverse tcp:18080 tcp:18080
SHIVA_FENIX_PROBE_PACKAGE="$package" python3 experiments/fenix-runtime/android-test.py "$work/events.jsonl" "$work/media/video-2160.mp4" "$work"
if [[ -n "${SHIVA_FENIX_MIGRATION_TEST_APK:-}" ]]; then
  SHIVA_FENIX_PROBE_PACKAGE="$package" python3 experiments/fenix-streams/stream-ui-test.py
  SHIVA_FENIX_PROBE_PACKAGE="$package" python3 experiments/fenix-media/media-ui-test.py
  SHIVA_FENIX_PROBE_PACKAGE="$package" python3 experiments/fenix-download-retry/retry-ui-test.py
  fixture_instrument gallery-seed
  SHIVA_FENIX_PROBE_PACKAGE="$package" python3 experiments/fenix-local-media/gallery-ui-test.py
  SHIVA_FENIX_PROBE_PACKAGE="$package" python3 experiments/fenix-image-search/search-ui-test.py
  SHIVA_FENIX_PROBE_PACKAGE="$package" python3 experiments/fenix-local-export/export-ui-test.py
  fixture_instrument gallery-verify
  # Instrumentation restarts the isolated browser. Re-enter the signed-in fixture.
  adb shell am start -W -a android.intent.action.VIEW -d http://127.0.0.1:18080/watch -p "$package"
  SHIVA_FENIX_PROBE_PACKAGE="$package" python3 experiments/fenix-integration/migration-ui-test.py
  fixture_instrument verify
  fixture_instrument lock
  SHIVA_FENIX_PROBE_PACKAGE="$package" python3 experiments/fenix-integration/app-lock-ui-test.py
  fixture_instrument protected-seed
  SHIVA_FENIX_PROBE_PACKAGE="$package" python3 experiments/fenix-integration/app-lock-ui-test.py --protected-import
  fixture_instrument protected-verify
  fixture_instrument gallery-lock
  SHIVA_FENIX_PROBE_PACKAGE="$package" python3 experiments/fenix-integration/app-lock-ui-test.py --gallery-only
fi
