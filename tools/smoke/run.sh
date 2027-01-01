#!/usr/bin/env bash
# Run by CI from the repository root, on a runner that has the Android SDK and KVM.
set -euo pipefail
image="system-images;android-34;google_apis;x86_64"
tools="$ANDROID_HOME/cmdline-tools/latest/bin"
export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p smoke-out "$ANDROID_AVD_HOME"

sudo chmod 666 /dev/kvm
pip install --quiet websockets==13.1
gh run download "$GITHUB_RUN_ID" --name PRINCIPALE --dir got &
(yes || true) | "$tools/sdkmanager" --install "$image" emulator platform-tools > smoke-out/sdk.txt 2>&1
wait
echo no | "$tools/avdmanager" create avd --force --name smoke --package "$image" --device pixel_6

"$ANDROID_HOME/emulator/emulator" -avd smoke -no-window -no-audio -no-boot-anim -no-snapshot \
  -gpu swiftshader_indirect -camera-back emulated -memory 4096 > smoke-out/emulator.txt 2>&1 &
export PATH="$ANDROID_HOME/platform-tools:$PATH"
timeout 300 adb wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 1; done'

python3 tools/smoke/fake_live.py 8765 > smoke-out/server.txt 2>&1 &
status=0
timeout 900 python3 tools/smoke/smoke.py got/MVFR-SIMULATION-*.apk smoke-out | tee smoke-out/result.txt || status=$?
echo "--- local server"; cat smoke-out/server.txt
exit "$status"
