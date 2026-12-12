#!/usr/bin/env bash
# Test-only signing and installation. Never uses the production signing identity.
set -euo pipefail
test "${GITHUB_ACTIONS:-}" = true
test -e /dev/kvm
sudo chmod a+rw /dev/kvm
export ANDROID_SERIAL=emulator-5554 SHIVA_FENIX_SIGNED_UPGRADE=true
export ANDROID_USER_HOME="$RUNNER_TEMP/native-reupgrade-android"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
work="$RUNNER_TEMP/native-reupgrade"
tools="$ANDROID_HOME/build-tools/35.0.0"
umask 077
keydir="$(mktemp -d "$RUNNER_TEMP/native-reupgrade-key.XXXXXX")"
emulator_pid=''
server_pid=''
cleanup() {
  local rc=$?
  if [[ "$rc" != 0 && -n "$emulator_pid" ]]; then
    timeout 15s adb shell dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity' || true
    timeout 10s adb logcat -d -s AndroidRuntime || true
    tail -60 "$work/emulator.log" || true
  fi
  if [[ -n "$server_pid" ]]; then kill "$server_pid" 2>/dev/null || true; fi
  if [[ -n "$emulator_pid" ]]; then timeout 10s adb emu kill || true; kill "$emulator_pid" 2>/dev/null || true; fi
  rm -rf "$keydir"
}
trap cleanup EXIT
export SHIVA_REHEARSAL_PASSWORD="$(openssl rand -hex 32)"
echo "::add-mask::$SHIVA_REHEARSAL_PASSWORD"
keytool -genkeypair -alias rehearsal -keystore "$keydir/ephemeral.p12" -storetype PKCS12 \
  -storepass:env SHIVA_REHEARSAL_PASSWORD -keypass:env SHIVA_REHEARSAL_PASSWORD \
  -dname 'CN=SHIVA Disposable Upgrade Rehearsal' -keyalg RSA -keysize 3072 -validity 1 -noprompt
for role in baseline candidate; do
  version=1078
  if [[ "$role" == candidate ]]; then version=1079; fi
  (cd "$work/$role" && sha256sum --strict -c SHA256SUMS)
  "$tools/apksigner" sign --ks "$keydir/ephemeral.p12" --ks-key-alias rehearsal \
    --ks-pass env:SHIVA_REHEARSAL_PASSWORD --key-pass env:SHIVA_REHEARSAL_PASSWORD \
    --out "$keydir/$role.apk" "$work/$role/unsigned-aligned.apk"
  "$tools/apksigner" verify --verbose --print-certs "$keydir/$role.apk" > "$work/$role/cert.txt"
  "$tools/zipalign" -c -P 16 4 "$keydir/$role.apk"
  "$tools/aapt" dump badging "$keydir/$role.apk" > "$work/$role/badging.txt"
  "$tools/aapt" dump xmltree "$keydir/$role.apk" AndroidManifest.xml > "$work/$role/manifest.txt"
  python3 experiments/fenix-preview/verify-apk.py "$keydir/$role.apk" "$work/$role/badging.txt" "$work/$role/manifest.txt" x86_64 "$version"
done
baseline_cert="$(grep -F 'Signer #1 certificate SHA-256 digest:' "$work/baseline/cert.txt")"
test -n "$baseline_cert"
test "$baseline_cert" = "$(grep -F 'Signer #1 certificate SHA-256 digest:' "$work/candidate/cert.txt")"
unset SHIVA_REHEARSAL_PASSWORD
rm "$keydir/ephemeral.p12"
echo no | timeout --kill-after=5s 60s avdmanager create avd --force --name shiva-reupgrade --path "$ANDROID_AVD_HOME/shiva-reupgrade.avd" --package 'system-images;android-35;google_apis;x86_64'
adb start-server
"$ANDROID_HOME/emulator/emulator" -avd shiva-reupgrade -port 5554 -accel on -no-window -no-snapshot -no-audio -gpu swiftshader_indirect -no-boot-anim > "$work/emulator.log" 2>&1 &
emulator_pid=$!
deadline=$((SECONDS+300))
while [[ "$(timeout 5s adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" != 1 ]]; do
  kill -0 "$emulator_pid"
  ((SECONDS<deadline)) || { echo 'Disposable emulator boot timed out'; exit 1; }
  sleep 3
done
test "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1
adb shell input keyevent 82
python3 experiments/fenix-integration/native-reupgrade-fixture.py > "$work/http.log" 2>&1 &
server_pid=$!
for _ in {1..20}; do
  if curl --fail --silent http://127.0.0.1:18080/alpha.html >/dev/null; then break; fi
  sleep .5
done
curl --fail --silent http://127.0.0.1:18080/beta.html >/dev/null
adb reverse tcp:18080 tcp:18080
package=org.shiva.video
install_time() { adb shell dumpsys package "$package" | awk -F= '/firstInstallTime=/ && !seen++ { print $2 }'; }
version_code() { adb shell dumpsys package "$package" | sed -nE 's/^[[:space:]]*versionCode=([0-9]+).*$/\1/p' | head -1; }
timeout --kill-after=5s 180s adb install "$keydir/baseline.apk"
test "$(version_code)" = 1078
installed="$(install_time)"
test -n "$installed"
python3 experiments/fenix-integration/native-reupgrade-ui.py seed "$work/profile-count"
seed_checks="$(grep -c '^SESSION CHECK PASS ' "$work/http.log" || true)"
test "$seed_checks" -ge 1
test "$(grep -c '^SESSION SEEDED$' "$work/http.log" || true)" = 1
timeout --kill-after=5s 180s adb install -r "$keydir/candidate.apk"
test "$(install_time)" = "$installed"
test "$(version_code)" = 1079
python3 experiments/fenix-integration/native-reupgrade-ui.py verify "$work/profile-count"
checks="$(grep -c '^SESSION CHECK PASS ' "$work/http.log" || true)"
test "$checks" -ge "$((seed_checks+2))"
test "$(grep -c '^SESSION SEEDED$' "$work/http.log" || true)" = 1
echo 'PASS: same Android installation, 1078-source to 1079 test build; persistent synthetic session; no profile clearing'
