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
adb shell settings put secure immersive_mode_confirmations confirmed
adb install -r preview/app-debug.apk
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
sleep 3
pkg=com.inkframe.studio.motion
adb shell am start -W -n "$pkg/com.inkframe.studio.SplashActivity"
mkdir -p proof
sleep 20
# Some SystemUI versions only read the secure preference at startup.
# Dismiss the system tip on the disposable emulator if it still covers the app.
if adb shell dumpsys window windows | grep -i 'ImmersiveModeConfirmation' > /dev/null; then
  adb shell input tap 1118 304
  sleep 14
fi
capture() {
  adb exec-out screencap -p > "proof/$1.png"
  adb shell pidof "$pkg" || { adb logcat -d -b crash | tail -100; exit 1; }
}
capture workspace
sleep 1
capture playback
if cmp -s proof/workspace.png proof/playback.png; then sleep 0.55; capture playback; fi
if cmp -s proof/workspace.png proof/playback.png; then
  echo 'No visible change during first-launch playback'
  exit 1
fi
# Check the actual dialog text. A live process alone can be backgrounded.
panel_visible() {
  adb shell rm -f /sdcard/motion-screen.xml
  timeout 25 adb shell uiautomator dump /sdcard/motion-screen.xml >/dev/null || return 1
  adb exec-out cat /sdcard/motion-screen.xml > "$RUNNER_TEMP/motion-screen.xml" || return 1
  grep -E "$1" "$RUNNER_TEMP/motion-screen.xml" >/dev/null
}
# Coordinates are for the fixed tablet layout configured above.
check_panel() {
  for attempt in 1 2; do
    adb shell input tap "$1" 48
    sleep 6
    if panel_visible "$3"; then
      echo "Verified $2"
      capture "$2"
      adb shell input keyevent KEYCODE_BACK
      sleep 3
      return 0
    fi
    if [[ "$2" == rig && "$attempt" == 1 ]]; then
      # Older SystemUI builds may use a different window title for the tip.
      adb shell input tap 1118 304
      sleep 12
    fi
    sleep 4
  done
  capture "$2-error"
  echo "Did not find $2"
  grep -oE 'text="[^"]+"' "$RUNNER_TEMP/motion-screen.xml" | head -c 1200 || true
  return 1
}
check_panel 948 rig 'Wave[^"]*IK|IK tip and target pad'
check_panel 810 exposure 'X-SHEET'
check_panel 1096 weights 'Wave[^"]*Weights|Paint layer weights'
check_panel 1236 mouth 'LIP SYNC'
check_panel 656 camera 'Camera motion'
check_panel 1355 new 'NEW PROJECT'
adb logcat -d -b crash | tail -80
