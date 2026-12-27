#!/usr/bin/env bash
# Run on a trusted device (including Termux) with JDK keytool and authenticated GitHub CLI.
# The keystore stays under your control. Keep a protected backup and password.
set -euo pipefail
umask 077
repo="2022Brave/LumaFIN"
file="${1:-$HOME/.lumafin-signing/lumafin.p12}"
command -v keytool >/dev/null
command -v gh >/dev/null
gh auth status >/dev/null
existing_secrets="$(gh secret list --repo "$repo")"
if printf '%s\n' "$existing_secrets" | grep -Eq '^(LUMAFIN|LUMASTATS)_(KEYSTORE_BASE64|SIGNING_PASSWORD)[[:space:]]'; then
  echo "Existing signing configuration detected. Refusing to replace it."
  echo "If setup was only partially completed, follow docs/OTA.md to finish with the SAME key."
  exit 1
fi
if [[ -e "$HOME/.lumastats-signing/lumastats.p12" ]]; then
  echo "Previous signing key detected. Refusing to generate a second signing identity."
  echo "Keep the existing key and consult docs/OTA.md before proceeding."
  exit 1
fi
mkdir -p "$(dirname "$file")"
if [[ -e "$file" ]]; then
  echo "Keystore already exists at $file. Refusing to overwrite it."
  exit 1
fi
keytool -genkeypair -storetype PKCS12 -keystore "$file" -alias lumafin \
  -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=LumaFIN Release"
echo "Back up $file and its password securely before continuing."
echo "The private key will be sent only to GitHub Actions' encrypted secrets."
base64 < "$file" | tr -d '\r\n' | gh secret set LUMAFIN_KEYSTORE_BASE64 --repo "$repo"
echo "Enter the SAME keystore password when GitHub CLI prompts below."
gh secret set LUMAFIN_SIGNING_PASSWORD --repo "$repo"
echo "Configured. Run Android CI from main to publish the signed release."
