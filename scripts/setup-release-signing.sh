#!/usr/bin/env bash
# Run on a trusted device (including Termux) with OpenSSL or JDK keytool and authenticated GitHub CLI.
# The keystore stays under your control. Keep a protected backup and password.
set -euo pipefail
umask 077
repo="2022Brave/LumaFIN"
file="${1:-$HOME/.lumafin-signing/lumafin.p12}"
command -v gh >/dev/null || { echo "Install GitHub CLI (gh) first."; exit 1; }
if ! command -v openssl >/dev/null && ! command -v keytool >/dev/null; then
  echo "Install the OpenSSL command-line tool, or a JDK with keytool."
  exit 1
fi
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
# Generate in a private temporary directory, so interrupted setup never leaves
# an incomplete final keystore or an unencrypted private key.
tmp="$(mktemp -d "$(dirname "$file")/.lumafin-setup.XXXXXXXX")"
cleanup() {
  unset LUMAFIN_SETUP_PASSWORD confirmation
  rm -rf -- "$tmp"
}
trap cleanup EXIT
read -r -s -p "Create a signing password (at least 12 printable ASCII characters): " LUMAFIN_SETUP_PASSWORD
printf '\n'
read -r -s -p "Confirm the signing password: " confirmation
printf '\n'
if [[ "$LUMAFIN_SETUP_PASSWORD" != "$confirmation" ]] ||
   [[ ${#LUMAFIN_SETUP_PASSWORD} -lt 12 ]] ||
   ! LC_ALL=C grep -q '^[ -~]*$' <<< "$LUMAFIN_SETUP_PASSWORD"; then
  echo "Passwords must match and be at least 12 printable ASCII characters."
  exit 1
fi
unset confirmation
export LUMAFIN_SETUP_PASSWORD
# Termux may expose Android's broken system keytool. Prefer OpenSSL whenever available.
if ! command -v openssl >/dev/null; then
  keytool -genkeypair -storetype PKCS12 -keystore "$tmp/key.p12" -alias lumafin \
    -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=LumaFIN Release" \
    -storepass:env LUMAFIN_SETUP_PASSWORD -keypass:env LUMAFIN_SETUP_PASSWORD
else
  # OpenSSL can create the identical PKCS12 key format without installing Java.
  # The temporary PEM key is encrypted from creation and deleted on exit.
  openssl req -x509 -newkey rsa:3072 -sha256 -days 10000 \
    -subj "/CN=LumaFIN Release" -keyout "$tmp/key.pem" -out "$tmp/cert.pem" \
    -passout env:LUMAFIN_SETUP_PASSWORD
  openssl pkcs12 -export -inkey "$tmp/key.pem" -in "$tmp/cert.pem" \
    -name lumafin -out "$tmp/key.p12" \
    -passin env:LUMAFIN_SETUP_PASSWORD -passout env:LUMAFIN_SETUP_PASSWORD
  openssl pkcs12 -in "$tmp/key.p12" -noout -passin env:LUMAFIN_SETUP_PASSWORD
fi
# Android/Termux may prohibit hard links. Move the already-complete encrypted
# keystore within the same filesystem, without overwriting another identity.
mv -n -- "$tmp/key.p12" "$file"
if [[ -e "$tmp/key.p12" ]] || [[ ! -s "$file" ]]; then
  echo "Keystore could not be moved safely. No signing secrets were uploaded."
  exit 1
fi
echo "Back up $file and its password securely."
echo "The private key will be sent only to GitHub Actions' encrypted secrets."
base64 < "$file" | tr -d '\r\n' | gh secret set LUMAFIN_KEYSTORE_BASE64 --repo "$repo"
printf '%s' "$LUMAFIN_SETUP_PASSWORD" | gh secret set LUMAFIN_SIGNING_PASSWORD --repo "$repo"
unset LUMAFIN_SETUP_PASSWORD
echo "Configured. Run Android CI from main to publish the signed release."
