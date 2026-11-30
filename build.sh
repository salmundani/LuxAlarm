#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

./gradlew clean assembleRelease

set -a
source .env
set +a

apksigner sign --ks "$KEYSTORE" --ks-key-alias "$ALIAS" --ks-pass env:KEYSTORE_PASS --key-pass env:KEY_PASS \
  --out luxalarm.apk app/build/outputs/apk/release/app-release-unsigned.apk
apksigner verify --verbose --print-certs luxalarm.apk
