#!/usr/bin/env bash
# Usage: sign_release.sh KEYSTORE OUTPUT_DIR [UNSIGNED_APK]
# Password is supplied via environment, never command arguments or logs.
set -euo pipefail
umask 077
: "${LUMAFIN_SIGNING_PASSWORD:?Missing signing password}"
keystore="$1"
out="$2"
unsigned="${3:-app/build/outputs/apk/release/app-release-unsigned.apk}"
tools="${ANDROID_HOME:?Android SDK required}/build-tools/35.0.0"
mkdir -p "$out"
"$tools/zipalign" -P 16 -f 4 "$unsigned" "$out/aligned.apk"
"$tools/apksigner" sign --ks "$keystore" --ks-type PKCS12 --ks-key-alias lumafin \
  --ks-pass env:LUMAFIN_SIGNING_PASSWORD --key-pass env:LUMAFIN_SIGNING_PASSWORD \
  --out "$out/LumaFIN.apk" "$out/aligned.apk"
"$tools/apksigner" verify --verbose "$out/LumaFIN.apk"
python3 scripts/release_manifest.py "$out/LumaFIN.apk" "$tools/aapt2" "$tools/apksigner"
rm -f "$out/aligned.apk"
