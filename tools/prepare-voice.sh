#!/usr/bin/env bash
# Run from the repository root. Bundle the model so standby works with no network access.
set -euo pipefail
model=vosk-model-small-en-us-0.15.zip
sha=30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498
assets=app/build/generated/wakeAssets
mkdir -p "$assets"
download=$(mktemp)
trap 'rm -f "$download"' EXIT
for url in "https://alphacephei.com/vosk/models/$model" \
           "https://huggingface.co/rhasspy/vosk-models/resolve/main/en/$model" ; do
  if curl --proto '=https' --proto-redir '=https' -fsSL --retry 2 --connect-timeout 15 --max-time 120 "$url" -o "$download" &&
     echo "$sha  $download" | sha256sum --check --status; then
    break
  fi
done
echo "$sha  $download" | sha256sum --check
unzip -tq "$download"
cp "$download" "$assets/wake-model.zip"
cat > "$assets/voice-notices.txt" <<'END'
Vosk Android and vosk-model-small-en-us-0.15 by Alpha Cephei (https://alphacephei.com/vosk/).
Java Native Access, copyright Timothy Wall and JNA contributors (https://github.com/java-native-access/jna).
Used under the Apache License, Version 2.0.
END
if test -f /usr/share/common-licenses/Apache-2.0; then
  cat /usr/share/common-licenses/Apache-2.0 >> "$assets/voice-notices.txt"
else
  curl -fsSL https://www.apache.org/licenses/LICENSE-2.0.txt >> "$assets/voice-notices.txt"
fi
