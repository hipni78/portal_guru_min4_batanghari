#!/usr/bin/env python3
"""Generate the release manifest only from the actual built DEV APK."""
import argparse
import hashlib
import json
import pathlib
import re
import subprocess

PACKAGE = "com.min4batanghari.portal.dev"
REPO = "hipni78/portal_guru_min4_batanghari"
APK_NAME = "Portal-Guru-MIN4-Batang-Hari.apk"

def metadata(apk, badging, mandatory, notes):
    match = re.search(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'", badging, re.M)
    if not match or match[1] != PACKAGE or not match[3].endswith("-DEV"):
        raise ValueError("Not the DEV package")
    code = int(match[2])
    size = apk.stat().st_size
    if not 0 < size <= 150 * 1024 * 1024:
        raise ValueError("Unexpected APK size")
    with apk.open("rb") as stream:
        checksum = hashlib.file_digest(stream, "sha256").hexdigest()
    return {"channel": "dev", "packageName": PACKAGE, "versionCode": code,
            "versionName": match[3], "apkUrl": f"https://github.com/{REPO}/releases/download/portal-min4-dev-{code}/{APK_NAME}",
            "sha256": checksum, "sizeBytes": size, "mandatory": mandatory, "notes": notes}

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("apk", type=pathlib.Path)
    parser.add_argument("output", type=pathlib.Path)
    parser.add_argument("--aapt", required=True)
    parser.add_argument("--apksigner", required=True)
    parser.add_argument("--mandatory", choices=["true", "false"], default="false")
    parser.add_argument("--notes", default="Pembaruan Portal Guru MIN4 DEV.")
    args = parser.parse_args()
    subprocess.run([args.apksigner, "verify", "--print-certs", str(args.apk)], check=True)
    badging = subprocess.check_output([args.aapt, "dump", "badging", str(args.apk)], text=True)
    data = metadata(args.apk, badging, args.mandatory == "true", args.notes)
    args.output.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

if __name__ == "__main__":
    main()
