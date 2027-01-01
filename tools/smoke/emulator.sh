# Sourced by the emulator jobs: installs and boots one, then leaves adb on the path.
# Needs a runner that has the Android SDK and KVM. Writes its own output to smoke-out.
image="system-images;android-34;google_apis;x86_64"
tools="$ANDROID_HOME/cmdline-tools/latest/bin"
export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p smoke-out "$ANDROID_AVD_HOME"

sudo chmod 666 /dev/kvm
(yes || true) | "$tools/sdkmanager" --install "$image" emulator platform-tools > smoke-out/sdk.txt 2>&1
echo no | "$tools/avdmanager" create avd --force --name smoke --package "$image" --device pixel_6

"$ANDROID_HOME/emulator/emulator" -avd smoke -no-window -no-audio -no-boot-anim -no-snapshot \
  -gpu swiftshader_indirect -camera-back emulated -memory 4096 > smoke-out/emulator.txt 2>&1 &
export PATH="$ANDROID_HOME/platform-tools:$PATH"
timeout 300 adb wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 1; done'
