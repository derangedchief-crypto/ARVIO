#!/usr/bin/env bash
# Shared by private verification and customer publication. Never publishes.
set -euo pipefail
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:?}}"
mapfile -t apks < <(find app/build/outputs/apk/sideload/staging -maxdepth 1 -name '*.apk')
test "${#apks[@]}" -eq 1
test -s build/tivimate/production/ExtremeTV.apk
bash integration/tivimate/build.sh "${apks[0]}"
"$SDK/build-tools/35.0.0/apksigner" sign \
  --ks app/release.keystore --ks-key-alias "$RELEASE_KEY_ALIAS" \
  --ks-pass env:RELEASE_KEYSTORE_PASSWORD --key-pass env:RELEASE_KEY_PASSWORD \
  --out build/tivimate/Extreme-Hub-TiviMate.apk build/tivimate/combined-aligned.apk
python3 integration/tivimate/verify.py \
  build/tivimate/Extreme-Hub-TiviMate.apk build/tivimate/production/ExtremeTV.apk
python3 branding/verify_customer_apk.py build/tivimate/Extreme-Hub-TiviMate.apk
