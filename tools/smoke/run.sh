#!/usr/bin/env bash
# Run by CI from the repository root.
set -euo pipefail
pip install --quiet websockets==13.1
gh run download "$GITHUB_RUN_ID" --name PRINCIPALE --dir got
source tools/smoke/emulator.sh

python3 tools/smoke/fake_live.py 8765 > smoke-out/server.txt 2>&1 &
status=0
timeout 900 python3 tools/smoke/smoke.py got/MVFR-SIMULATION-*.apk | tee smoke-out/result.txt || status=$?
echo "--- local server"; cat smoke-out/server.txt
exit "$status"
