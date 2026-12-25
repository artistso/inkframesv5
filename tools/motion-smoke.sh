#!/bin/bash
# Disposable emulator with no user files or accounts. Capture what a fresh install actually displays.
set -euo pipefail
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH"
image="system-images;android-34;google_apis;x86_64"
sdkmanager --install "emulator" "platform-tools" "$image" > "$RUNNER_TEMP/sdk-install.log" || {
  tail -c 1500 "$RUNNER_TEMP/sdk-install.log"
  exit 1
}
if [[ ! -w /dev/kvm ]]; then
  if ! command -v setfacl >/dev/null; then sudo apt-get install -y acl; fi
  sudo setfacl -m "u:$(whoami):rw" /dev/kvm
fi
# Recent avdmanager and emulator builds default to different AVD roots on Linux.
export ANDROID_USER_HOME="$HOME/.android"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
avdmanager create avd --name orbit --package "$image" --device pixel_5 --force --path "$ANDROID_AVD_HOME/orbit.avd" <<< no
if [[ ! -s "$ANDROID_AVD_HOME/orbit.ini" ]]; then
  printf 'avd.ini.encoding=UTF-8\npath=%s/orbit.avd\ntarget=android-34\n' "$ANDROID_AVD_HOME" > "$ANDROID_AVD_HOME/orbit.ini"
fi
test -s "$ANDROID_AVD_HOME/orbit.avd/config.ini"
emulator -list-avds | grep -Fx orbit
adb start-server
emulator -avd orbit -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader_indirect -cores 2 -memory 3072 > "$RUNNER_TEMP/emulator.log" 2>&1 &
pid=$!
trap 'kill "$pid" || true' EXIT
sleep 5
kill -0 "$pid" || { tail -80 "$RUNNER_TEMP/emulator.log"; exit 1; }
timeout 120 adb wait-for-device || { tail -80 "$RUNNER_TEMP/emulator.log"; exit 1; }
for i in {1..90}; do
  if [[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]; then break; fi
  sleep 2
done
adb shell wm size 1200x1920
adb shell wm density 240
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb install -r preview/app-debug.apk
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
sleep 3
pkg=com.inkframe.studio.motion
adb shell am start -W -n "$pkg/com.inkframe.studio.SplashActivity"
mkdir -p proof
sleep 14
adb exec-out screencap -p > proof/workspace.png
sleep 1
adb exec-out screencap -p > proof/playback.png
# Rig is the center shortcut on the tablet layout.
adb shell input tap 947 48
sleep 5
adb exec-out screencap -p > proof/rig.png
adb logcat -d -b crash | tail -80
adb shell pidof "$pkg" || { adb logcat -d | tail -140; exit 1; }
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell input tap 840 48
sleep 4
adb exec-out screencap -p > proof/exposure.png
