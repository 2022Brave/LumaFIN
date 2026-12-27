#!/usr/bin/env python3
"""Publish an immutable-by-policy release, refusing downgrade or signer changes."""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import urllib.error
import urllib.request

def run(*args):
    subprocess.run(args, check=True)

def latest_release():
    url = f"https://api.github.com/repos/{os.environ['GITHUB_REPOSITORY']}/releases/latest"
    request = urllib.request.Request(url, headers={
        "Authorization": f"Bearer {os.environ['GH_TOKEN']}",
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "LumaSTATS-release-ci",
    })
    try:
        with urllib.request.urlopen(request, timeout=20) as response:
            return json.load(response)
    except urllib.error.HTTPError as error:
        if error.code == 404:
            return None
        raise

def main():
    folder = Path(sys.argv[1])
    apk = folder / "LumaSTATS.apk"
    metadata = folder / "update.json"
    current = json.loads(metadata.read_text())
    tag = "v" + current["versionName"]
    prev = latest_release()
    if prev is not None:
        # A published release must carry the trusted metadata; fail closed otherwise.
        with tempfile.TemporaryDirectory() as tmp:
            run("gh", "release", "download", prev["tag_name"], "--pattern", "update.json", "--dir", tmp)
            old = json.loads((Path(tmp) / "update.json").read_text())
        if old["packageName"] != current["packageName"] or old["signerSha256"] != current["signerSha256"]:
            raise SystemExit("Release signing identity changed. Refusing to publish.")
        if current["versionCode"] <= old["versionCode"]:
            if tag == prev["tag_name"] and current["versionCode"] == old["versionCode"]:
                print("This version is already published. No release assets were replaced.")
                return
            raise SystemExit("Version code must strictly increase on published releases.")
    run("gh", "release", "create", tag, str(apk), str(metadata),
        "--target", os.environ["GITHUB_SHA"], "--title", f"LumaSTATS {current['versionName']}",
        "--generate-notes", "--latest")

if __name__ == "__main__":
    main()
