#!/usr/bin/env python3
"""Generate an OTA manifest from the actual signed APK, not Gradle source guesses."""
import hashlib
import json
import re
import subprocess
import sys
from pathlib import Path

def output(*args):
    return subprocess.check_output(args, text=True)

def main():
    if len(sys.argv) != 4:
        raise SystemExit("Usage: release_manifest.py SIGNED_APK AAPT2 APKSIGNER")
    apk, aapt, apksigner = sys.argv[1:]
    apk = Path(apk)
    badging = output(aapt, "dump", "badging", str(apk))
    package = re.search(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'", badging, re.M)
    sdk = re.search(r"^(?:minSdkVersion|sdkVersion):'([0-9]+)'", badging, re.M)
    if not package or not sdk:
        raise SystemExit("Cannot read actual APK version")
    name, code, version = package.groups()
    code, sdk = int(code), int(sdk.group(1))
    if name != "com.lumastats.app" or not 0 < code <= 2_100_000_000 or not 26 <= sdk <= 100:
        raise SystemExit("Unexpected package metadata")
    if not re.fullmatch(r"[0-9]{1,8}\.[0-9]{1,8}\.[0-9]{1,8}", version):
        raise SystemExit("Version must be numeric X.Y.Z")
    verification = output(apksigner, "verify", "--print-certs", str(apk))
    certs = re.findall(r"^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-fA-F]{64})$", verification, re.M)
    if len(certs) != 1:
        raise SystemExit("Expected exactly one verified signing certificate")
    size = apk.stat().st_size
    if not 0 < size <= 200 * 1024 * 1024:
        raise SystemExit("APK size outside update protocol limit")
    with apk.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    manifest = {
        "schema": 1, "packageName": name, "versionCode": code, "versionName": version,
        "minSdk": sdk, "sizeBytes": size, "sha256": digest, "signerSha256": certs[0].lower(),
        "notes": f"LumaSTATS {version}. Verified release; see GitHub Releases for the changelog."
    }
    (apk.parent / "update.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")

if __name__ == "__main__":
    main()
