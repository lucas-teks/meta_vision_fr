#!/usr/bin/env bash
# Run from the repository root. Bundle the model so voice commands work with no network access.
set -euo pipefail
model=vosk-model-small-fr-0.22.zip
sha=cabf6180e177eb9b3a9a9d43a437bd5e549f3a7d09525e5d69a3fed787be12ad
assets=app/build/generated/wakeAssets
mkdir -p "$assets"
download=$(mktemp)
trap 'rm -f "$download"' EXIT
for url in "https://alphacephei.com/vosk/models/$model" \
           "https://huggingface.co/rhasspy/vosk-models/resolve/main/fr/$model" ; do
  if curl --proto '=https' --proto-redir '=https' -fsSL --retry 2 --connect-timeout 15 --max-time 120 "$url" -o "$download" &&
     echo "$sha  $download" | sha256sum --check --status; then
    break
  fi
done
echo "$sha  $download" | sha256sum --check
unzip -tq "$download"
cp "$download" "$assets/wake-model.zip"
cat > "$assets/voice-notices.txt" <<'END'
Vosk Android and vosk-model-small-fr-0.22 by Alpha Cephei (https://alphacephei.com/vosk/).
Java Native Access, copyright Timothy Wall and JNA contributors (https://github.com/java-native-access/jna).
Used under the Apache License, Version 2.0.
END
if test -f /usr/share/common-licenses/Apache-2.0; then
  cat /usr/share/common-licenses/Apache-2.0 >> "$assets/voice-notices.txt"
else
  curl -fsSL https://www.apache.org/licenses/LICENSE-2.0.txt >> "$assets/voice-notices.txt"
fi
