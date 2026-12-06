#!/usr/bin/env bash
set -euo pipefail

reports="$PWD/android-smoke-report"
mkdir -p "$reports" "$reports/apks"
sdk="${ANDROID_HOME:?ANDROID_HOME must point to the Android SDK}"
adb="$sdk/platform-tools/adb"
target="system-images;android-35;google_apis;x86_64"
export PATH="$sdk/platform-tools:$PATH"
export ANDROID_SERIAL=emulator-5554
emulator_pid=""

diagnostics() {
    local result=$?
    trap - EXIT
    if [[ -n "$emulator_pid" ]] && timeout 10 "$adb" get-state >/dev/null 2>&1; then
        timeout 15 "$adb" logcat -d -v threadtime > "$reports/logcat.txt" 2>&1 || true
        if (( result != 0 )); then
            [[ -s "$reports/failure.png" ]] || timeout 10 "$adb" exec-out screencap -p > "$reports/failure.png" || true
            timeout 10 "$adb" shell uiautomator dump /sdcard/smoke-failure.xml >/dev/null 2>&1 || true
            timeout 10 "$adb" pull /sdcard/smoke-failure.xml "$reports/failure.xml" >/dev/null 2>&1 || true
        fi
        timeout 10 "$adb" emu kill >/dev/null 2>&1 || true
    fi
    if [[ -n "$emulator_pid" ]]; then kill "$emulator_pid" 2>/dev/null || true; fi
    if (( result != 0 )) && [[ -f "$reports/emulator.log" ]]; then tail -50 "$reports/emulator.log"; fi
    exit "$result"
}
trap diagnostics EXIT

if [[ ! -r /dev/kvm || ! -w /dev/kvm ]]; then
    echo "::error::Hardware acceleration is required: /dev/kvm is missing or inaccessible."
    exit 1
fi

# Both Gradle builds use the same freshly generated local debug key on this runner.
# No keystore is uploaded. Smoke's application ID is distinct from the release ID.
for build in previous candidate; do
    candidate=false
    [[ "$build" != candidate ]] || candidate=true
    gradle --no-daemon :app:assembleSmoke "-PsmokeCandidate=$candidate"
    mapfile -t files < <(find app/build/outputs/apk/smoke -maxdepth 1 -type f -name '*.apk')
    if (( ${#files[@]} != 1 )); then echo "Expected one smoke APK for $build"; exit 1; fi
    cp "${files[0]}" "$reports/apks/$build.apk"
done
gradle --no-daemon :app:testDebugUnitTest

release_args=()
if [[ -n "${FS_SMOKE_RELEASE_PREVIOUS_TAG:-}${FS_SMOKE_RELEASE_PREVIOUS_ASSET:-}${FS_SMOKE_RELEASE_CANDIDATE_TAG:-}${FS_SMOKE_RELEASE_CANDIDATE_ASSET:-}" ]]; then
    : "${FS_SMOKE_RELEASE_PREVIOUS_TAG:?missing previous tag}"
    : "${FS_SMOKE_RELEASE_PREVIOUS_ASSET:?missing previous asset}"
    : "${FS_SMOKE_RELEASE_CANDIDATE_TAG:?missing candidate tag}"
    : "${FS_SMOKE_RELEASE_CANDIDATE_ASSET:?missing candidate asset}"
    gh release download --repo "$GITHUB_REPOSITORY" --pattern "$FS_SMOKE_RELEASE_PREVIOUS_ASSET" --output "$reports/apks/release-previous.apk" -- "$FS_SMOKE_RELEASE_PREVIOUS_TAG"
    gh release download --repo "$GITHUB_REPOSITORY" --pattern "$FS_SMOKE_RELEASE_CANDIDATE_ASSET" --output "$reports/apks/release-candidate.apk" -- "$FS_SMOKE_RELEASE_CANDIDATE_TAG"
    release_args=(--release-previous "$reports/apks/release-previous.apk" --release-candidate "$reports/apks/release-candidate.apk")
fi

export ANDROID_USER_HOME
ANDROID_USER_HOME=$(mktemp -d "${RUNNER_TEMP:-/tmp}/forge-android.XXXXXXXX")
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
printf 'no\n' | "$sdk/cmdline-tools/latest/bin/avdmanager" create avd --force --name forge-smoke \
    --path "$ANDROID_AVD_HOME/forge-smoke.avd" --package "$target"
# Some SDK revisions register the AVD under a different settings home.
# Keep the launcher index and the AVD config in the same explicit directory.
if [[ ! -f "$ANDROID_AVD_HOME/forge-smoke.ini" ]]; then
    printf 'avd.ini.encoding=UTF-8\npath=%s\ntarget=android-35\n' \
        "$ANDROID_AVD_HOME/forge-smoke.avd" > "$ANDROID_AVD_HOME/forge-smoke.ini"
fi
test -f "$ANDROID_AVD_HOME/forge-smoke.avd/config.ini"
"$sdk/emulator/emulator" -list-avds | grep -Fx forge-smoke
"$adb" start-server
if "$adb" devices | grep -q "^$ANDROID_SERIAL[[:space:]]"; then
    echo "::error::Emulator port 5554 is already in use."
    exit 1
fi
"$sdk/emulator/emulator" -avd forge-smoke -port 5554 -no-window -no-audio \
    -gpu swiftshader_indirect -no-snapshot -no-boot-anim -accel on \
    > "$reports/emulator.log" 2>&1 &
emulator_pid=$!
deadline=$((SECONDS + 180))
until [[ "$(timeout 5 "$adb" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" == 1 ]]; do
    if ! kill -0 "$emulator_pid" 2>/dev/null || (( SECONDS >= deadline )); then
        echo "::error::Android emulator exited or did not boot within 180 seconds."
        exit 1
    fi
    sleep 2
done
echo "Android emulator booted."
"$adb" shell input keyevent 82
"$adb" shell wm size 1080x2280
"$adb" shell wm density 360
"$adb" shell settings put secure show_ime_with_hard_keyboard 1
for scale in window_animation_scale transition_animation_scale animator_duration_scale; do
    "$adb" shell settings put global "$scale" 0
done
python3 ci/android/update_smoke.py --previous "$reports/apks/previous.apk"     --candidate "$reports/apks/candidate.apk" --build-tools "$sdk/build-tools/35.0.0"     --report "$reports/results.json" "${release_args[@]}"
