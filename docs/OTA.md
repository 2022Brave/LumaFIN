# LumaFIN signed in-app updates (0.3.1)

## One-time preparation (repository owner)

Android requires the same signing identity for an in-place update. The development APKs from CI are debug-signed and may not share a certificate across runners. **Do not uninstall an existing app containing important data.** A different signing identity cannot recover its encrypted Android Keystore data by reinstalling. The current 0.2.0 test APK has no portable export feature; the first stable install may require starting fresh, so do not remove it until you have decided what to do with the data.

Rename the GitHub repository to `2022Brave/LumaFIN` before running setup. The display name, namespace, APK asset and updater URL are now LumaFIN; the legacy Android application ID and encrypted ledger identifiers stay unchanged for compatible upgrades.

Set up a dedicated, permanent LumaFIN release key. On a trusted device with OpenSSL (or a JDK with keytool) and GitHub CLI, sign into your own GitHub account using `gh auth login`, then run from this repository:

    bash scripts/setup-release-signing.sh

The script supports Termux even when Java packages are unavailable: it can use OpenSSL to generate the same PKCS12 format. Install `git`, `gh` and the OpenSSL command-line tool (often `openssl-tool`); no JDK is required for setup. It creates a PKCS12 keystore locally with alias `lumafin`, prompts for a strong password twice (hidden input), and sends the following two credentials directly to GitHub's encrypted Actions secrets for this repository:
- `LUMAFIN_KEYSTORE_BASE64`: base64-encoded bytes of your permanent PKCS12 keystore
- `LUMAFIN_SIGNING_PASSWORD`: its password (same for keystore and key)

Keep an offline protected backup of the keystore and password; a lost signing key prevents future in-place upgrades. Never commit it, upload it as a public artifact, reuse a debug key, or paste credentials in ChatGPT. The script refuses to replace an existing key or secret configuration. If the earlier LumaSTATS signing setup was started, stop and migrate the existing signing key instead of creating a new identity. If setup stops after the first secret, finish setting the missing secret with the same key/password in GitHub Settings → Secrets and variables → Actions. To configure manually, create a PKCS12 key with alias `lumafin` and store those two secrets; the certificate itself is not secret.

Go to Actions → Android CI → Run workflow on `main` (or push the next version). After tests succeed, the `signed-release` job builds, zipaligns, signs, verifies and publishes a Release with `LumaFIN.apk` and `update.json`. If credentials are not configured, CI still provides a debug test artifact, but clearly skips signed publication.

## In-app usage

1. Install the permanent signed APK from GitHub Releases once. If Android rejects it as a signature mismatch, do **not** uninstall a meaningful ledger.
2. In LumaFIN, tap **Updates** in the header. The app checks for a published release when opened.
3. Tap Download. Android DownloadManager continues downloading in the background, with a system progress/completion notification when supported. Downloads are not allowed on roaming networks; mobile data may be used otherwise.
4. Tap Install update after verification. The first time, enable Android's "Allow from this source" for LumaFIN if prompted, return and tap Install again.
5. Confirm Android's installer. A same-signature, higher-version install preserves the app's private files and Keystore. No silent install, root, accessibility permission or bypass is used.

The app checks only fixed public GitHub release metadata; it does **not** send expenses, receipts, SMS, device identifiers, or account details. HTTPS only. A release manifest carries package name, version code/name, minimum Android version, size, SHA-256 and signer certificate SHA-256. It must agree with the installed app's certificate before download. The APK is hashed and inspected after download and rechecked in a private staging file before Android's own package installer verifies the signature. The updater rejects equal/older builds, mismatched identities, wrong package, unsupported Android versions, bad hashes and unexpected file sizes. No arbitrary URL or path from release metadata is accepted. The OS-owned download continues after app closure; a saved download ID reconnects the UI on reopening. Installation always requires your action.

Release publication is restricted to main after tests pass. Existing release assets are never overwritten, and the latest release must have the same signing certificate and a strictly lower version code (a same-version rerun is a no-op). Increment both versionCode and versionName for every signed OTA. Enable GitHub immutable releases in repository settings if available.

## Validation gates

- JVM tests cover policy, version, minimum Android, signer, URL and file integrity rejection.
- CI assembles unsigned release APK and signs an ephemeral smoke-test copy, verifies it and generates metadata without publishing that temporary identity.
- Permanent release publishing still needs both repository secrets.
- Physical test on Samsung and OPPO: first signed APK, next signed build, download while app closed, failed/cancelled download, install permission, user cancellation and successful upgrade without data loss. Existing debug APK migration remains a separate issue; never promise recovery after uninstall.
