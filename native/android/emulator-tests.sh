#!/usr/bin/env bash
# Runs the on-device tests in an Android emulator (needs hardware virtualisation: /dev/kvm).
# Usage: native/android/emulator-tests.sh <API level> [phone profile]
set -euo pipefail
cd "$(dirname "$0")/.."
api=$1; profile=${2:-pixel_7}; sdk=${ANDROID_HOME:?}; img="system-images;android-$api;google_apis;x86_64"
bin=$sdk/cmdline-tools/latest/bin
# avdmanager follows XDG_CONFIG_HOME, the emulator doesn't: name one place for both
export ANDROID_AVD_HOME=${ANDROID_AVD_HOME:-$HOME/.android/avd}; mkdir -p "$ANDROID_AVD_HOME"
{ yes 2>/dev/null || true; } | "$bin/sdkmanager" --install emulator platform-tools "$img" > /tmp/sdk.log 2>&1 || { tail -5 /tmp/sdk.log; exit 1; }
echo no | "$bin/avdmanager" create avd -f -n lullo -k "$img" -d "$profile" > /dev/null
"$sdk/emulator/emulator" -avd lullo -no-window -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 3072 -cores 3 -camera-back virtualscene -camera-front emulated > /tmp/emulator.log 2>&1 &
trap '"$sdk/platform-tools/adb" emu kill >/dev/null 2>&1 || true' EXIT
sleep 5; kill -0 $! || { tail -20 /tmp/emulator.log; exit 1; }
timeout 400 "$sdk/platform-tools/adb" wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done' || { tail -20 /tmp/emulator.log; exit 1; }
adb() { "$sdk/platform-tools/adb" "$@"; }
adb shell 'settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0; input keyevent 82; getprop ro.build.version.release; getprop ro.product.cpu.abi'
adb logcat -c || true
s=0; ./gradlew :android:connectedDebugAndroidTest --console=plain > /tmp/device-tests.log 2>&1 || s=$?
grep -vE "^$|^> Task|Downloading|Unzipping" /tmp/device-tests.log | tail -60 | cut -c1-600
python3 - <<'P'
import glob, xml.etree.ElementTree as E
for f in glob.glob('android/build/outputs/androidTest-results/connected/**/*.xml', recursive=True):
    for c in E.parse(f).iter('testcase'):
        b = c.find('failure'); print(('FAIL ' if b is not None else 'PASS ') + c.get('classname').split('.')[-1] + '.' + c.get('name'), c.get('time') + ' s', (b.text or '')[:900] if b is not None else '')
P
adb logcat -d -s LULLO:I AndroidRuntime:E | tail -40
exit $s
