#!/usr/bin/env bash
# Run on a trusted computer with JDK keytool and authenticated GitHub CLI.
# The keystore stays under your control. Keep a protected backup and password.
set -euo pipefail
umask 077
repo="2022Brave/LumaSTATS"
file="${1:-$HOME/.lumastats-signing/lumastats.p12}"
command -v keytool >/dev/null
command -v gh >/dev/null
gh auth status >/dev/null
existing_secrets="$(gh secret list --repo "$repo")"
if printf '%s\n' "$existing_secrets" | grep -Eq '^LUMASTATS_(KEYSTORE_BASE64|SIGNING_PASSWORD)[[:space:]]'; then
  echo "Existing signing configuration detected. Refusing to replace it."
  echo "If setup was only partially completed, follow docs/OTA.md to finish with the SAME key."
  exit 1
fi
mkdir -p "$(dirname "$file")"
if [[ -e "$file" ]]; then
  echo "Keystore already exists at $file. Refusing to overwrite it."
  exit 1
fi
keytool -genkeypair -storetype PKCS12 -keystore "$file" -alias lumastats \
  -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=LumaSTATS Release"
echo "Back up $file and its password securely before continuing."
echo "The private key will be sent only to GitHub Actions' encrypted secrets."
base64 < "$file" | tr -d '\r\n' | gh secret set LUMASTATS_KEYSTORE_BASE64 --repo "$repo"
echo "Enter the SAME keystore password when GitHub CLI prompts below."
gh secret set LUMASTATS_SIGNING_PASSWORD --repo "$repo"
echo "Configured. Run Android CI from main to publish the signed release."
