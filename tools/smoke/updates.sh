#!/usr/bin/env bash
# Run by CI from the repository root. Installs the four APKs of the visit over each other.
set -euo pipefail
for name in PRINCIPALE ALTERNATIVE-SDK ORIGINE RETOUR-PRINCIPALE; do
  gh run download "$GITHUB_RUN_ID" --name "$name" --dir got
done
rm -f got/MVFR-SIMULATION-*.apk

# Without the permanent key every APK has its own throwaway key, and Android would refuse the
# updates. Signing copies with one test key keeps the question to the code and its data.
signer=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)/apksigner
keytool -genkeypair -keystore test.p12 -storetype PKCS12 -storepass test-only -alias test \
  -keyalg RSA -keysize 2048 -validity 2 -dname CN=test
for apk in got/*.apk; do
  "$signer" sign --ks test.p12 --ks-pass pass:test-only --out "signed-$(basename "$apk")" "$apk"
done

source tools/smoke/emulator.sh
timeout 600 python3 tools/smoke/updates.py signed-*.apk | tee smoke-out/result.txt
