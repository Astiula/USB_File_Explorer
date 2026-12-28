#!/usr/bin/env bash
# Run only on a fresh, disposable Actions emulator.
set -euo pipefail
mkdir -p screenshots
sdkmanager "emulator" "system-images;android-35;google_apis;x86_64"
export ANDROID_AVD_HOME="$RUNNER_TEMP/avd"
mkdir -p "$ANDROID_AVD_HOME"
avd="$ANDROID_AVD_HOME/explorer.avd"
echo no | avdmanager create avd --force --path "$avd" --name explorer --device pixel_6 \
    --package "system-images;android-35;google_apis;x86_64"
test -s "$avd/config.ini"
# Keep the emulator and avdmanager on the same path even with different XDG defaults.
printf 'avd.ini.encoding=UTF-8\npath=%s\ntarget=android-35\n' "$avd" > "$ANDROID_AVD_HOME/explorer.ini"
"$ANDROID_HOME/emulator/emulator" -list-avds
if [[ ! -w /dev/kvm ]]; then sudo setfacl -m "u:$USER:rw" /dev/kvm; fi
export ANDROID_SERIAL=emulator-5554
"$ANDROID_HOME/emulator/emulator" -avd explorer -port 5554 -no-window -no-snapshot \
    -noaudio -no-boot-anim -gpu swiftshader -cores 2 > /tmp/avd.log 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
for i in {1..120}; do
    if ! kill -0 "$pid"; then tail -60 /tmp/avd.log; exit 1; fi
    if [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then break; fi
    sleep 2
done
adb shell input keyevent 82
adb shell cmd uimode night no
adb install app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n pl.usbexplorer/.MainActivity
python3 tests/android-ui.py
