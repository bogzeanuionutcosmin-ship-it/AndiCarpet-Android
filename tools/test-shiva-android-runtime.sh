#!/usr/bin/env bash
# Disposable Android emulator. A signed APK is installed only for explicit upgrade validation.
set -euo pipefail
if [[ "${SHIVA_FENIX_SIGNED_UPGRADE:-false}" == true ]]; then
  test -f "${SHIVA_BASELINE_APK:?signed stable baseline required}"
  test -f SHIVA-Video-Downloader.apk
fi
test -e /dev/kvm
sudo chmod a+rw /dev/kvm
emulator_bin="$ANDROID_HOME/emulator/emulator"
test -x "$emulator_bin"
"$emulator_bin" -version
export ANDROID_USER_HOME="$RUNNER_TEMP/shiva-runtime-android"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
echo no | timeout --kill-after=5s 60s avdmanager create avd --force --name shiva-runtime --path "$ANDROID_AVD_HOME/shiva-runtime.avd" --package 'system-images;android-35;google_apis;x86_64'
test -f "$ANDROID_AVD_HOME/shiva-runtime.ini"
test -f "$ANDROID_AVD_HOME/shiva-runtime.avd/config.ini"
timeout --kill-after=3s 15s "$emulator_bin" -list-avds | grep -Fx shiva-runtime
timeout --kill-after=5s 15s adb start-server
"$emulator_bin" -avd shiva-runtime -port 5554 -accel on -no-window -no-snapshot -no-audio -gpu swiftshader_indirect -no-boot-anim > "$RUNNER_TEMP/shiva-runtime-emulator.log" 2>&1 &
emulator_pid=$!
fixture_pid=""
cleanup() {
  local rc=$?
  if [[ "$rc" != 0 ]]; then
    timeout --kill-after=3s 10s adb devices -l || true
    if [[ "$(timeout --kill-after=2s 5s adb -s emulator-5554 get-state 2>/dev/null || true)" == device ]]; then
      timeout --kill-after=3s 10s adb -s emulator-5554 logcat -d -s AndroidRuntime chromium TestRunner || true
      timeout --kill-after=3s 10s adb -s emulator-5554 logcat -d -t 300 || true
    fi
    tail -100 "$RUNNER_TEMP/shiva-runtime-emulator.log" || true
  fi
  if [[ -n "$fixture_pid" ]]; then kill "$fixture_pid" 2>/dev/null || true; fi
  timeout --kill-after=3s 10s adb -s emulator-5554 emu kill || true
  kill "$emulator_pid" 2>/dev/null || true
}
trap cleanup EXIT
deadline=$((SECONDS+300))
booted=false
while ((SECONDS<deadline)); do
  kill -0 "$emulator_pid" || { echo "Emulator exited before boot"; exit 1; }
  if [[ "$(timeout --kill-after=2s 5s adb -s emulator-5554 shell getprop sys.boot_completed 2>/dev/null | tr -d "\r" || true)" == 1 ]]; then
    booted=true; break
  fi
  sleep 3
done
if [[ "$booted" != true ]]; then echo "Emulator did not boot in 300 seconds"; exit 1; fi
timeout --kill-after=5s 20s adb -s emulator-5554 shell input keyevent 82
if [[ "${SHIVA_FENIX_SIGNED_UPGRADE:-false}" != true ]]; then
timeout --kill-after=5s 180s adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
timeout --kill-after=5s 120s adb -s emulator-5554 install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
timeout --kill-after=5s 30s adb -s emulator-5554 shell pm clear org.shiva.video.debug
run_test() {
  local method="$1"
  echo "Running SHIVA Android runtime test: $method"
  timeout --kill-after=5s 240s adb -s emulator-5554 shell am instrument -w -r -e class "org.shiva.video.BrowserRuntimeTest#$method" org.shiva.video.debug.test/androidx.test.runner.AndroidJUnitRunner | tee "$RUNNER_TEMP/$method.log"
  grep -F 'OK (1 test)' "$RUNNER_TEMP/$method.log"
}
run_test testTabLifecycleAndCookiePersistence
timeout --kill-after=5s 30s adb -s emulator-5554 shell am force-stop org.shiva.video.debug
run_test testRestoredAfterProcessRestart
timeout --kill-after=5s 30s adb -s emulator-5554 shell am force-stop org.shiva.video.debug
timeout --kill-after=5s 30s adb -s emulator-5554 shell pm clear org.shiva.video.debug
run_test testRotationKeepsVideoAndPage

timeout --kill-after=5s 30s adb -s emulator-5554 shell am force-stop org.shiva.video.debug
timeout --kill-after=5s 30s adb -s emulator-5554 shell pm clear org.shiva.video.debug
run_test testRecordFailedDownloadSource
timeout --kill-after=5s 30s adb -s emulator-5554 shell am force-stop org.shiva.video.debug
run_test testRetryAfterProcessRestart

timeout --kill-after=5s 30s adb -s emulator-5554 shell am force-stop org.shiva.video.debug
timeout --kill-after=5s 30s adb -s emulator-5554 shell pm clear org.shiva.video.debug
run_test testSmartLinkShowsPageChallenge
run_test testReverseSearchCropMakesOriginalAndMirroredCopies

# Direct MP4 and clear HLS VOD over a locally authorized HTTPS connection.
fixture="$RUNNER_TEMP/shiva-android-media"
bash tools/prepare-shiva-media-fixture.sh "$fixture"
node tools/shiva-media-fixture.cjs "$fixture" "$fixture/events" > "$fixture/server.log" 2>&1 &
fixture_pid=$!
for _ in {1..20}; do
  if grep -Fq 'SHIVA media TLS fixture ready' "$fixture/server.log"; then break; fi
  sleep .5
done
grep -Fq 'SHIVA media TLS fixture ready' "$fixture/server.log"
adb -s emulator-5554 reverse tcp:18082 tcp:18082
certificate="$(openssl x509 -in "$fixture/leaf.pem" -outform DER | base64 -w0)"
mp4_sha="$(sha256sum "$fixture/fixture.mp4" | awk '{print $1}')"
hls_sha="$(sha256sum "$fixture/expected-hls.mp4" | awk '{print $1}')"
timeout --kill-after=5s 240s adb -s emulator-5554 shell am instrument -w -r \
  -e shivaTlsCertificate "$certificate" -e shivaMp4Sha "$mp4_sha" -e shivaHlsSha "$hls_sha" \
  -e class "org.shiva.video.BrowserRuntimeTest#testAuthorizedMp4RangeAndHlsDownload" \
  org.shiva.video.debug.test/androidx.test.runner.AndroidJUnitRunner | tee "$fixture/test.log"
grep -F 'OK (1 test)' "$fixture/test.log"
for request in 'mp4-cut' 'mp4-resumed' '/fixture.m3u8' '/init.mp4' '/segment0.m4s' '/segment1.m4s'; do
  grep -Fx "$request" "$fixture/events"
done

restart_sha="$(sha256sum "$fixture/restart.mp4" | awk '{print $1}')"
for method in testSeedPartialForProcessRestart testResumePartialAfterProcessRestart; do
  timeout --kill-after=5s 240s adb -s emulator-5554 shell am force-stop org.shiva.video.debug
  timeout --kill-after=5s 240s adb -s emulator-5554 shell am instrument -w -r \
    -e shivaTlsCertificate "$certificate" -e shivaRestartSha "$restart_sha" \
    -e class "org.shiva.video.BrowserRuntimeTest#$method" \
    org.shiva.video.debug.test/androidx.test.runner.AndroidJUnitRunner | tee "$fixture/$method.log"
  grep -F 'OK (1 test)' "$fixture/$method.log"
done
test "$(grep -Fxc 'restart-partial' "$fixture/events")" = 1
test "$(grep -Fxc 'restart-resumed' "$fixture/events")" = 1
test "$(grep -Fxc 'pause-partial' "$fixture/events")" = 1
if grep -Fxq 'pause-resumed' "$fixture/events"; then
  echo 'A user-paused transfer resumed unexpectedly after restart'
  exit 1
fi
fi

# Opt-in stable publication: exercise the exact release APK with the installed stable app.
if [[ -n "${SHIVA_BASELINE_APK:-}" ]]; then
  package=org.shiva.video
  stable_adb() { timeout --kill-after=5s 180s adb -s emulator-5554 "$@"; }
  launch_stable() {
    local result
    result="$(stable_adb shell am start -W -n "$package/.MainActivity")"
    grep -Eq '^Status: ok[[:space:]]*$' <<< "$result"
    stable_adb shell pidof "$package" >/dev/null
  }
  install_time() {
    stable_adb shell dumpsys package "$package" | awk -F= '/firstInstallTime=/ && !seen++ { print $2 }'
  }
  stable_adb install "$SHIVA_BASELINE_APK"
  launch_stable
  first_installed="$(install_time)"
  test -n "$first_installed"
  python3 tools/check-shiva-upgrade-state.py seed
  sha256sum --strict -c SHA256SUMS
  stable_adb install -r SHIVA-Video-Downloader.apk
  test "$(install_time)" = "$first_installed"
  if [[ "${SHIVA_FENIX_SIGNED_UPGRADE:-false}" == true ]]; then
    export ANDROID_SERIAL=emulator-5554
    python3 tools/check-shiva-upgrade-state.py verify-fenix
  else
    launch_stable
    python3 tools/check-shiva-upgrade-state.py verify
  fi
  echo 'PASS: signed release installed over the previous stable APK and launched'
fi
